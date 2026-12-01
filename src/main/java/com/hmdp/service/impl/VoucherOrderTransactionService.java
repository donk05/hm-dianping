package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillVoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.mq.SeckillOrderMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

/**
 * 只负责数据库事务，不依赖 HTTP 请求线程，也不依赖 AopContext。
 */
@Service
public class VoucherOrderTransactionService {
    @Resource
    private VoucherOrderMapper voucherOrderMapper;
    @Resource
    private SeckillVoucherMapper seckillVoucherMapper;
    @Resource
    private SeckillOrderOutboxService outboxService;

    public enum ConsumeResult {
        CREATED,
        ALREADY_EXISTS,
        DUPLICATE_USER_VOUCHER,
        STOCK_NOT_ENOUGH,
        TERMINAL
    }

    @Transactional
    public ConsumeResult createOrder(SeckillOrderMessage message) {
        SeckillOrderOutbox outbox = outboxService.getByOrderId(
                message.getOrderId()
        );
        if (outbox != null) {
            if (outbox.getStatus() == SeckillOrderOutbox.STATUS_COMPLETED) {
                // 数据库订单和 Outbox 已经完成，但 Redis 完成标记可能还没写成功；
                // 交给 Consumer 再次执行幂等的 Redis 状态收尾。
                return ConsumeResult.ALREADY_EXISTS;
            }
            if (outbox.getStatus() == SeckillOrderOutbox.STATUS_REJECTED
                    || outbox.getStatus()
                    == SeckillOrderOutbox.STATUS_COMPENSATED
                    || outbox.getStatus() == SeckillOrderOutbox.STATUS_DEAD) {
                return ConsumeResult.TERMINAL;
            }
        }

        // orderId 幂等：同一消息重投时直接视为已完成。
        VoucherOrder existing = voucherOrderMapper.selectById(
                message.getOrderId()
        );
        if (existing != null) {
            markCompletedOrThrow(message, outbox);
            return ConsumeResult.ALREADY_EXISTS;
        }

        // userId + voucherId 是业务上的一人一单约束。
        QueryWrapper<VoucherOrder> duplicateQuery = new QueryWrapper<>();
        duplicateQuery.eq("user_id", message.getUserId())
                .eq("voucher_id", message.getVoucherId());
        Integer count = voucherOrderMapper.selectCount(duplicateQuery);
        if (count != null && count > 0) {
            return ConsumeResult.DUPLICATE_USER_VOUCHER;
        }

        // 条件更新保证数据库库存不会扣成负数。
        int updated = seckillVoucherMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillVoucher>()
                        .eq("voucher_id", message.getVoucherId())
                        .gt("stock", 0)
                        .setSql("stock = stock - 1")
        );
        if (updated != 1) {
            return ConsumeResult.STOCK_NOT_ENOUGH;
        }

        VoucherOrder order = new VoucherOrder();
        order.setId(message.getOrderId());
        order.setUserId(message.getUserId());
        order.setVoucherId(message.getVoucherId());
        voucherOrderMapper.insert(order);

        // 与订单写入处在同一个数据库事务中，消息状态不会先于订单提交。
        markCompletedOrThrow(message, outbox);
        return ConsumeResult.CREATED;
    }

    private void markCompletedOrThrow(SeckillOrderMessage message,
                                      SeckillOrderOutbox outbox) {
        if (outbox != null
                && !outboxService.markCompleted(message.getOrderId())) {
            throw new IllegalStateException(
                    "failed to update seckill outbox to COMPLETED"
            );
        }
    }
}
