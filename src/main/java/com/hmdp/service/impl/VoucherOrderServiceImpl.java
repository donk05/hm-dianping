package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.config.RocketMQProperties;
import com.hmdp.dto.Result;
import com.hmdp.dto.SeckillResultDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.dto.VoucherOrderDTO;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillVoucherMapper;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.mq.OrderTimeoutProducer;
import com.hmdp.mq.SeckillOrderDispatchService;
import com.hmdp.mq.SeckillOrderMessage;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.OrderVerifyCodeUtils;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.SeckillRateLimiter;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 秒杀与订单全生命周期服务：
 * 1. 秒杀入口：两级限流 → 状态/时间窗前置校验（Redis meta 读穿回源） → Outbox → seckill.lua → RocketMQ 投递；
 * 2. 三级结果查询：tb_voucher_order → tb_seckill_order_outbox → Redis reservation Hash；
 * 3. 普通券（type=0）：每人限购 1 张同步落单（F2 规则）；
 * 4. 订单全生命周期：我的订单分页、详情 + HMAC 8 位核销码、支付赠积分、模拟核销、取消与超时回补（F1 规则）。
 */
@Slf4j
@Service
public class VoucherOrderServiceImpl
        extends ServiceImpl<VoucherOrderMapper, VoucherOrder>
        implements IVoucherOrderService {

    private static final DefaultRedisScript<Long> SECKILL_SCRIPT;

    static {
        SECKILL_SCRIPT = new DefaultRedisScript<>();
        SECKILL_SCRIPT.setLocation(new ClassPathResource("seckill.lua"));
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
    @Resource
    private VoucherOrderTransactionService transactionService;
    @Resource
    private VoucherMapper voucherMapper;
    @Resource
    private SeckillVoucherMapper seckillVoucherMapper;
    @Resource
    private SeckillRateLimiter seckillRateLimiter;
    @Resource
    private OrderVerifyCodeUtils orderVerifyCodeUtils;
    @Resource
    private OrderTimeoutProducer orderTimeoutProducer;
    @Resource
    private RedissonClient redissonClient;
    @Resource
    private RocketMQProperties rocketMQProperties;

    @Override
    public Result seckillVoucher(Long voucherId) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (voucherId == null) {
            return Result.fail("优惠券参数不能为空");
        }
        Long userId = currentUser.getId();

        // 1. 两级限流前置拦截（全局令牌桶 + 用户固定窗口，F8 规则）
        if (seckillRateLimiter != null) {
            SeckillRateLimiter.Decision decision = seckillRateLimiter.tryAcquire(userId);
            if (decision == SeckillRateLimiter.Decision.GLOBAL_LIMITED) {
                return Result.fail("当前抢购人数过多，请稍后再试");
            }
            if (decision == SeckillRateLimiter.Decision.USER_LIMITED) {
                return Result.fail("操作过于频繁，请稍后再试");
            }
        }

        // 2. 写 Outbox 前校验秒杀券上架状态与生效时间窗（优先读 Redis seckill:meta:{id}，缺失回源 DB 补写）
        String validationError = validateSeckillEntryWindow(voucherId);
        if (validationError != null) {
            return Result.fail(validationError);
        }

        // 3. 持久化 Outbox → Redis Lua 原子预占 → RocketMQ 同步发送（严守既有内核）
        long orderId = redisIdWorker.nextId("order");
        SeckillOrderMessage message = new SeckillOrderMessage();
        message.setOrderId(orderId);
        message.setUserId(userId);
        message.setVoucherId(voucherId);
        message.setCreateTime(currentDateTime());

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
            log.error("execute seckill reservation script failed, orderId={}", orderId, e);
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

        try {
            outboxService.markReserved(orderId);
            dispatchService.dispatchByOrderId(orderId);
        } catch (Exception e) {
            log.error("dispatch seckill order message failed, orderId={}", orderId, e);
        }

        return Result.ok(String.valueOf(orderId));
    }

    @Override
    public Result querySeckillResult(Long orderId) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (orderId == null) {
            return Result.fail("订单号不能为空");
        }
        Long userId = currentUser.getId();

        // 第一级：查询最终订单表 tb_voucher_order
        VoucherOrder order = getBaseMapper().selectById(orderId);
        if (order != null) {
            if (!userId.equals(order.getUserId())) {
                return Result.fail("无权查看该订单");
            }
            return Result.ok(new SeckillResultDTO(
                    orderId,
                    order.getVoucherId(),
                    SeckillResultDTO.STATE_CREATED,
                    null,
                    order.getStatus()
            ));
        }

        // 第二级：查询可靠消息表 tb_seckill_order_outbox
        SeckillOrderOutbox outbox = outboxService != null ? outboxService.getByOrderId(orderId) : null;
        if (outbox != null) {
            if (!userId.equals(outbox.getUserId())) {
                return Result.fail("无权查看该订单");
            }
            Integer status = outbox.getStatus();
            if (Integer.valueOf(SeckillOrderOutbox.STATUS_COMPLETED).equals(status)) {
                VoucherOrder recheck = getBaseMapper().selectById(orderId);
                return Result.ok(new SeckillResultDTO(
                        orderId,
                        outbox.getVoucherId(),
                        SeckillResultDTO.STATE_CREATED,
                        null,
                        recheck != null ? recheck.getStatus() : 1
                ));
            }
            if (Integer.valueOf(SeckillOrderOutbox.STATUS_REJECTED).equals(status)
                    || Integer.valueOf(SeckillOrderOutbox.STATUS_COMPENSATED).equals(status)
                    || Integer.valueOf(SeckillOrderOutbox.STATUS_DEAD).equals(status)
                    || Integer.valueOf(SeckillOrderOutbox.STATUS_COMPENSATING).equals(status)) {
                return Result.ok(new SeckillResultDTO(
                        orderId,
                        outbox.getVoucherId(),
                        SeckillResultDTO.STATE_FAILED,
                        resolveFriendlyFailureReason(outbox.getLastError()),
                        null
                ));
            }
            // Outbox 处于 CREATED / RESERVED / SENDING / SENT 时，结合 Redis 预占 Hash 辅助确认
            SeckillResultDTO redisCheck = inspectRedisReservation(orderId, userId, outbox.getVoucherId());
            if (redisCheck != null && !SeckillResultDTO.STATE_QUEUING.equals(redisCheck.getState())) {
                return Result.ok(redisCheck);
            }
            return Result.ok(new SeckillResultDTO(
                    orderId,
                    outbox.getVoucherId(),
                    SeckillResultDTO.STATE_QUEUING,
                    null,
                    null
            ));
        }

        // 第三级：查询 Redis 预占 Hash seckill:reservation:{orderId}
        Map<Object, Object> reservation = stringRedisTemplate != null
                ? stringRedisTemplate.opsForHash().entries(RedisConstants.SECKILL_RESERVATION_KEY + orderId)
                : Collections.emptyMap();
        if (reservation != null && !reservation.isEmpty()) {
            Object storedUserObj = reservation.get("userId");
            if (storedUserObj == null || !String.valueOf(userId).equals(String.valueOf(storedUserObj))) {
                return Result.fail("无权查看该订单");
            }
            Long voucherId = parseLongSafely(reservation.get("voucherId"));
            String resStatus = reservation.get("status") == null ? "" : String.valueOf(reservation.get("status"));
            if ("COMPLETED".equals(resStatus)) {
                return Result.ok(new SeckillResultDTO(
                        orderId, voucherId, SeckillResultDTO.STATE_CREATED, null, 1
                ));
            }
            if ("COMPENSATED".equals(resStatus)) {
                return Result.ok(new SeckillResultDTO(
                        orderId, voucherId, SeckillResultDTO.STATE_FAILED, "抢购未成功，预占库存已自动释放", null
                ));
            }
            return Result.ok(new SeckillResultDTO(
                    orderId, voucherId, SeckillResultDTO.STATE_QUEUING, null, null
            ));
        }

        return Result.fail("未找到对应的抢购记录");
    }

    @Override
    public Result claimOrdinaryVoucher(Long voucherId) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (voucherId == null) {
            return Result.fail("优惠券参数不能为空");
        }
        Long userId = currentUser.getId();

        Voucher voucher = voucherMapper.selectById(voucherId);
        if (voucher == null) {
            return Result.fail("优惠券不存在");
        }
        if (!Integer.valueOf(1).equals(voucher.getStatus())) {
            return Result.fail("该礼遇已下架或过期");
        }
        if (!Integer.valueOf(0).equals(voucher.getType())) {
            return Result.fail("限时秒杀券请通过秒杀通道抢购");
        }

        RLock lock = redissonClient != null
                ? redissonClient.getLock(RedisConstants.LOCK_ORDER_KEY + userId)
                : null;
        boolean locked = false;
        try {
            if (lock != null) {
                locked = lock.tryLock(0, TimeUnit.SECONDS);
                if (!locked) {
                    return Result.fail("操作过于频繁，请稍后再试");
                }
            }

            long orderId = redisIdWorker.nextId("order");
            boolean created = transactionService.createOrdinaryOrder(orderId, userId, voucherId);
            if (!created) {
                return Result.fail("已购买过该礼遇");
            }

            if (orderTimeoutProducer != null) {
                orderTimeoutProducer.sendTimeoutCloseSafely(orderId, userId, voucherId);
            }
            return Result.ok(String.valueOf(orderId));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.fail("请求被中断，请稍后重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    public Result queryMyOrders(Integer status, Integer current) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        int pageNo = (current == null || current < 1) ? 1 : current;
        Page<VoucherOrderDTO> pageParam = new Page<>(pageNo, SystemConstants.MAX_PAGE_SIZE);
        IPage<VoucherOrderDTO> pageResult = getBaseMapper().queryMyOrders(
                pageParam, currentUser.getId(), status
        );
        if (pageResult == null || pageResult.getRecords() == null) {
            return Result.ok(Collections.emptyList(), 0L);
        }
        List<VoucherOrderDTO> records = pageResult.getRecords();
        long timeoutMinutes = resolvePayTimeoutMinutes();
        for (VoucherOrderDTO dto : records) {
            if (dto == null) {
                continue;
            }
            if (dto.getCreateTime() != null) {
                dto.setExpireTime(dto.getCreateTime().plusMinutes(timeoutMinutes));
            }
            if (orderVerifyCodeUtils != null
                    && dto.getId() != null
                    && dto.getUserId() != null
                    && (Integer.valueOf(2).equals(dto.getStatus()) || Integer.valueOf(3).equals(dto.getStatus()))) {
                dto.setVerifyCode(orderVerifyCodeUtils.generateVerifyCode(dto.getId(), dto.getUserId()));
            }
        }
        return Result.ok(records, pageResult.getTotal());
    }

    @Override
    public Result queryOrderById(Long orderId) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (orderId == null) {
            return Result.fail("订单号不能为空");
        }
        VoucherOrderDTO dto = getBaseMapper().queryOrderDetailById(orderId);
        if (dto == null) {
            return Result.fail("订单不存在");
        }
        if (!currentUser.getId().equals(dto.getUserId())) {
            return Result.fail("无权查看该订单");
        }
        if (dto.getCreateTime() != null) {
            dto.setExpireTime(dto.getCreateTime().plusMinutes(resolvePayTimeoutMinutes()));
        }
        if (orderVerifyCodeUtils != null && dto.getId() != null && dto.getUserId() != null) {
            dto.setVerifyCode(orderVerifyCodeUtils.generateVerifyCode(dto.getId(), dto.getUserId()));
        }
        return Result.ok(dto);
    }

    @Override
    public Result payOrder(Long orderId, Integer payType) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (orderId == null) {
            return Result.fail("订单号不能为空");
        }
        Long userId = currentUser.getId();

        VoucherOrder order = getBaseMapper().selectById(orderId);
        if (order == null) {
            return Result.fail("订单不存在");
        }
        if (!userId.equals(order.getUserId())) {
            return Result.fail("无权操作该订单");
        }
        if (Integer.valueOf(2).equals(order.getStatus())) {
            // PUT 幂等语义：已支付订单重复请求返回成功，且不会二次发放积分
            return Result.ok();
        }
        if (!Integer.valueOf(1).equals(order.getStatus())) {
            return Result.fail("当前订单状态不支持支付");
        }

        // 超过 15 分钟支付期则立即执行关单回补并拒绝支付
        long timeoutMinutes = resolvePayTimeoutMinutes();
        if (order.getCreateTime() != null
                && order.getCreateTime().plusMinutes(timeoutMinutes).isBefore(currentDateTime())) {
            transactionService.cancelOrCloseOrder(orderId, userId, order.getVoucherId());
            return Result.fail("订单已超过 15 分钟支付有效期，已自动取消");
        }

        int safePayType = (payType != null && payType >= 1 && payType <= 3) ? payType : 1;
        int earnedCredits = 10;
        if (voucherMapper != null && order.getVoucherId() != null) {
            Voucher voucher = voucherMapper.selectById(order.getVoucherId());
            if (voucher != null && voucher.getPayValue() != null && voucher.getPayValue() > 0) {
                earnedCredits = Math.max(1, (int) (voucher.getPayValue() / 100L));
            }
        }

        boolean paid = transactionService.payOrderAndGrantCredits(orderId, userId, safePayType, earnedCredits);
        if (paid) {
            return Result.ok();
        }

        VoucherOrder latest = getBaseMapper().selectById(orderId);
        if (latest != null && Integer.valueOf(2).equals(latest.getStatus())) {
            return Result.ok();
        }
        return Result.fail("订单状态已变更，无法完成支付");
    }

    @Override
    public Result verifyOrder(Long orderId, String code) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (orderId == null) {
            return Result.fail("订单号不能为空");
        }
        Long userId = currentUser.getId();

        VoucherOrder order = getBaseMapper().selectById(orderId);
        if (order == null) {
            return Result.fail("订单不存在");
        }
        if (!userId.equals(order.getUserId())) {
            return Result.fail("无权操作该订单");
        }
        if (StrUtil.isNotBlank(code)
                && orderVerifyCodeUtils != null
                && !orderVerifyCodeUtils.matches(orderId, userId, code)) {
            return Result.fail("核销码无效或校验失败");
        }
        if (Integer.valueOf(3).equals(order.getStatus())) {
            return Result.fail("该礼遇券已核销，请勿重复核销");
        }
        if (!Integer.valueOf(2).equals(order.getStatus())) {
            return Result.fail("订单尚未支付或已取消，无法核销");
        }

        boolean verified = transactionService.verifyOrder(orderId, userId);
        if (!verified) {
            return Result.fail("订单核销状态更新失败，请刷新重试");
        }
        return Result.ok();
    }

    @Override
    public Result cancelOrder(Long orderId) {
        UserDTO currentUser = UserHolder.getUser();
        if (currentUser == null || currentUser.getId() == null) {
            return Result.fail("请先登录");
        }
        if (orderId == null) {
            return Result.fail("订单号不能为空");
        }
        Long userId = currentUser.getId();

        VoucherOrder order = getBaseMapper().selectById(orderId);
        if (order == null) {
            return Result.fail("订单不存在");
        }
        if (!userId.equals(order.getUserId())) {
            return Result.fail("无权操作该订单");
        }
        if (Integer.valueOf(4).equals(order.getStatus())) {
            return Result.fail("订单已取消");
        }
        if (!Integer.valueOf(1).equals(order.getStatus())) {
            return Result.fail("已支付或已核销的订单不支持直接取消");
        }

        boolean cancelled = transactionService.cancelOrCloseOrder(orderId, userId, order.getVoucherId());
        if (!cancelled) {
            return Result.fail("订单状态已变更，无法取消");
        }
        return Result.ok();
    }

    /**
     * 优先从 Redis seckill:meta:{voucherId} 读取状态与起止毫秒时间戳，缺失时回源 DB 并补写。
     *
     * @return null 表示校验通过；非 null 表示拦截提示文案
     */
    private String validateSeckillEntryWindow(Long voucherId) {
        String metaKey = RedisConstants.SECKILL_META_KEY + voucherId;
        Map<Object, Object> meta = null;
        if (stringRedisTemplate != null) {
            try {
                meta = stringRedisTemplate.opsForHash().entries(metaKey);
            } catch (Exception e) {
                log.warn("读取秒杀元数据缓存异常，回退查询数据库, voucherId={}", voucherId, e);
            }
        }

        Integer status = parseIntegerSafely(meta == null ? null : meta.get("status"));
        Long beginMillis = parseLongSafely(meta == null ? null : meta.get("beginTime"));
        Long endMillis = parseLongSafely(meta == null ? null : meta.get("endTime"));

        if (status == null || beginMillis == null || endMillis == null) {
            if (voucherMapper == null || seckillVoucherMapper == null) {
                return null;
            }
            Voucher voucher = voucherMapper.selectById(voucherId);
            if (voucher == null) {
                return "优惠券不存在";
            }
            if (!Integer.valueOf(1).equals(voucher.getType())) {
                return "该礼遇为日常特惠券，请直接领购";
            }
            SeckillVoucher sv = seckillVoucherMapper.selectById(voucherId);
            if (sv == null) {
                return "秒杀活动信息不存在";
            }
            status = voucher.getStatus() == null ? 1 : voucher.getStatus();
            beginMillis = sv.getBeginTime() != null ? toEpochMillis(sv.getBeginTime()) : 0L;
            endMillis = sv.getEndTime() != null ? toEpochMillis(sv.getEndTime()) : Long.MAX_VALUE;

            // 回源补写 Redis seckill:meta:{id} 与缺省库存
            if (stringRedisTemplate != null) {
                try {
                    int safeStock = sv.getStock() == null ? 0 : Math.max(0, sv.getStock());
                    int safeInit = (sv.getInitStock() != null && sv.getInitStock() > 0) ? sv.getInitStock() : safeStock;
                    Map<String, String> rebuildMeta = new HashMap<>(6);
                    rebuildMeta.put("status", String.valueOf(status));
                    rebuildMeta.put("type", "1");
                    rebuildMeta.put("initStock", String.valueOf(safeInit));
                    rebuildMeta.put("beginTime", String.valueOf(beginMillis));
                    rebuildMeta.put("endTime", String.valueOf(endMillis));
                    stringRedisTemplate.opsForHash().putAll(metaKey, rebuildMeta);
                    stringRedisTemplate.opsForValue().setIfAbsent(
                            RedisConstants.SECKILL_STOCK_KEY + voucherId,
                            String.valueOf(safeStock)
                    );
                } catch (Exception e) {
                    log.warn("回源补写秒杀元数据至 Redis 失败, voucherId={}", voucherId, e);
                }
            }
        }

        if (!Integer.valueOf(1).equals(status)) {
            return "该礼遇已下架或不可用";
        }
        long nowMillis = toEpochMillis(currentDateTime());
        if (nowMillis < beginMillis) {
            return "秒杀尚未开始";
        }
        if (nowMillis > endMillis) {
            return "秒杀已经结束";
        }
        return null;
    }

    private SeckillResultDTO inspectRedisReservation(Long orderId, Long userId, Long fallbackVoucherId) {
        if (stringRedisTemplate == null) {
            return null;
        }
        try {
            Map<Object, Object> reservation = stringRedisTemplate.opsForHash()
                    .entries(RedisConstants.SECKILL_RESERVATION_KEY + orderId);
            if (reservation == null || reservation.isEmpty()) {
                return null;
            }
            Object storedUser = reservation.get("userId");
            if (storedUser != null && !String.valueOf(userId).equals(String.valueOf(storedUser))) {
                return null;
            }
            String resStatus = reservation.get("status") == null ? "" : String.valueOf(reservation.get("status"));
            if ("COMPLETED".equals(resStatus)) {
                return new SeckillResultDTO(orderId, fallbackVoucherId, SeckillResultDTO.STATE_CREATED, null, 1);
            }
            if ("COMPENSATED".equals(resStatus)) {
                return new SeckillResultDTO(orderId, fallbackVoucherId, SeckillResultDTO.STATE_FAILED,
                        "抢购未成功，预占库存已自动释放", null);
            }
            return new SeckillResultDTO(orderId, fallbackVoucherId, SeckillResultDTO.STATE_QUEUING, null, null);
        } catch (Exception e) {
            return null;
        }
    }

    private String resolveFriendlyFailureReason(String rawError) {
        if (StrUtil.isBlank(rawError)) {
            return "抢购未成功，库存已自动释放";
        }
        if (rawError.contains("DUPLICATE_USER_VOUCHER") || rawError.contains("code=2")) {
            return "您已参与过本场礼遇抢购（每人限购 1 张）";
        }
        if (rawError.contains("STOCK_NOT_ENOUGH") || rawError.contains("code=1")) {
            return "手慢一步，本场限量礼遇已抢光";
        }
        if (rawError.contains("VOUCHER_INVALID")) {
            return "该礼遇不在有效发售时间内或已下架";
        }
        return "抢购未成功，系统已完成库存释放";
    }

    private long resolvePayTimeoutMinutes() {
        return (rocketMQProperties != null && rocketMQProperties.getOrderPayTimeoutMinutes() > 0)
                ? rocketMQProperties.getOrderPayTimeoutMinutes()
                : 15L;
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }

    private long toEpochMillis(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private Long parseLongSafely(Object val) {
        if (val == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(val).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer parseIntegerSafely(Object val) {
        if (val == null) {
            return null;
        }
        try {
            return Integer.parseInt(String.valueOf(val).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
