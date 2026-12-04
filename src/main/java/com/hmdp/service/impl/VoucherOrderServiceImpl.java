package com.hmdp.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.mq.SeckillOrderDispatchService;
import com.hmdp.mq.SeckillOrderMessage;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Collections;

/**
 * 秒杀入口：持久化 Outbox → Redis Lua 原子预占 → RocketMQ 同步发送。
 *
 * 数据库订单由 RocketMQ Consumer 调用 VoucherOrderTransactionService 创建。
 */
@Slf4j
@Service
public class VoucherOrderServiceImpl
        extends ServiceImpl<VoucherOrderMapper, VoucherOrder>
        implements IVoucherOrderService {

    private static final DefaultRedisScript<Long> SECKILL_SCRIPT;

    static {
        SECKILL_SCRIPT = new DefaultRedisScript<>();
        SECKILL_SCRIPT.setLocation(
                new ClassPathResource("seckill.lua")
        );
        SECKILL_SCRIPT.setResultType(Long.class);
    }

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private RedisIdWorker redisIdWorker;
    @Resource
    private SeckillOrderOutboxService outboxService;
    @Resource
    private SeckillOrderDispatchService dispatchService;

    @Override
    public Result seckillVoucher(Long voucherId) {
        Long userId = UserHolder.getUser().getId();
        long orderId = redisIdWorker.nextId("order");

        SeckillOrderMessage message = new SeckillOrderMessage();
        message.setOrderId(orderId);
        message.setUserId(userId);
        message.setVoucherId(voucherId);
        message.setCreateTime(LocalDateTime.now());

        // 先写 Outbox，再改 Redis，避免应用在 Redis 预占前没有持久化恢复线索。
        if (!outboxService.createPending(message)) {
            return Result.fail("创建秒杀请求失败");
        }

        Long result;
        try {
            result = stringRedisTemplate.execute(
                    SECKILL_SCRIPT,
                    Collections.emptyList(),
                    String.valueOf(voucherId),
                    String.valueOf(userId),
                    String.valueOf(orderId),
                    message.getCreateTime().toString()
            );
        } catch (Exception e) {
            // Redis 调用可能是未知结果，不立即补库存；Outbox 恢复任务会检查预占记录。
            log.error("execute seckill reservation script failed, orderId={}",
                    orderId, e);
            return Result.fail("秒杀服务暂时不可用，请稍后查询结果");
        }

        if (result == null) {
            return Result.fail("秒杀服务没有返回结果，请稍后查询结果");
        }

        int code = result.intValue();
        if (code != 0) {
            outboxService.markRejected(
                    orderId,
                    "redis reservation rejected, code=" + code
            );
            if (code == 1) {
                return Result.fail("库存不足");
            }
            if (code == 2) {
                return Result.fail("请勿重复购买");
            }
            return Result.fail("该秒杀请求已经受理");
        }

        // Lua 成功后，记录进入可发送状态；即使这里短暂失败，恢复任务也能从 Redis Hash 识别它。
        try {
            outboxService.markReserved(orderId);
            dispatchService.dispatchByOrderId(orderId);
        } catch (Exception e) {
            log.error("dispatch seckill order message failed, orderId={}",
                    orderId, e);
            // 不吞掉状态：Outbox 仍然保留，定时恢复会再次尝试。
        }

        // 返回字符串形式订单号防止前端 JS Number 精度丢失，最终订单由 MQ 异步创建。
        return Result.ok(String.valueOf(orderId));
    }
}
