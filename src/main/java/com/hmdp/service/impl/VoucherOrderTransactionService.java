package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.UserInfo;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillVoucherMapper;
import com.hmdp.mapper.UserInfoMapper;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.mq.SeckillOrderMessage;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;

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
    private VoucherMapper voucherMapper;
    @Resource
    private UserInfoMapper userInfoMapper;
    @Resource
    private SeckillOrderOutboxService outboxService;
    @Resource
    private OrderStockRestoreService orderStockRestoreService;

    public enum ConsumeResult {
        CREATED,
        ALREADY_EXISTS,
        DUPLICATE_USER_VOUCHER,
        STOCK_NOT_ENOUGH,
        VOUCHER_INVALID,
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

        // Consumer 事务内二次防御校验：防止活动期间下架或非法时间窗消息落单。
        if (!isSeckillVoucherValidForOrder(message)) {
            return ConsumeResult.VOUCHER_INVALID;
        }

        // 条件更新保证数据库库存不会扣成负数。
        int updated = seckillVoucherMapper.update(null,
                new UpdateWrapper<SeckillVoucher>()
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
        order.setStatus(1);
        order.setPayType(1);
        voucherOrderMapper.insert(order);

        // 与订单写入处在同一个数据库事务中，消息状态不会先于订单提交。
        markCompletedOrThrow(message, outbox);
        return ConsumeResult.CREATED;
    }

    /**
     * 普通券（type=0）同步事务落单（遵循 F2 规则：每人限购 1 张，捕获唯一索引冲突）。
     *
     * @return true 落单成功；false 用户已购买过该礼遇
     */
    @Transactional
    public boolean createOrdinaryOrder(Long orderId, Long userId, Long voucherId) {
        Integer existingCount = voucherOrderMapper.selectCount(
                new QueryWrapper<VoucherOrder>()
                        .eq("user_id", userId)
                        .eq("voucher_id", voucherId)
        );
        if (existingCount != null && existingCount > 0) {
            return false;
        }

        VoucherOrder order = new VoucherOrder();
        order.setId(orderId);
        order.setUserId(userId);
        order.setVoucherId(voucherId);
        order.setPayType(1);
        order.setStatus(1);
        order.setCreateTime(LocalDateTime.now());
        try {
            voucherOrderMapper.insert(order);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    /**
     * 模拟支付 CAS 1 -> 2，并在同一本地事务内幂等赠送积分（仅当 CAS 更新行数为 1 时发放积分）。
     */
    @Transactional
    public boolean payOrderAndGrantCredits(Long orderId, Long userId, int payType, int earnedCredits) {
        LocalDateTime now = LocalDateTime.now();
        int updated = voucherOrderMapper.update(null,
                new UpdateWrapper<VoucherOrder>()
                        .eq("id", orderId)
                        .eq("user_id", userId)
                        .eq("status", 1)
                        .set("status", 2)
                        .set("pay_type", payType)
                        .set("pay_time", now)
                        .set("update_time", now)
        );
        if (updated != 1) {
            return false;
        }

        if (earnedCredits > 0 && userInfoMapper != null) {
            int infoUpdated = userInfoMapper.update(null,
                    new UpdateWrapper<UserInfo>()
                            .eq("user_id", userId)
                            .setSql("credits = IFNULL(credits, 0) + " + earnedCredits)
            );
            if (infoUpdated == 0) {
                UserInfo initInfo = new UserInfo()
                        .setUserId(userId)
                        .setCredits(earnedCredits);
                try {
                    userInfoMapper.insert(initInfo);
                } catch (DuplicateKeyException ignored) {
                    userInfoMapper.update(null,
                            new UpdateWrapper<UserInfo>()
                                    .eq("user_id", userId)
                                    .setSql("credits = IFNULL(credits, 0) + " + earnedCredits)
                    );
                }
            }
        }
        return true;
    }

    /**
     * 模拟到店核销 CAS 2 -> 3。
     */
    @Transactional
    public boolean verifyOrder(Long orderId, Long userId) {
        LocalDateTime now = LocalDateTime.now();
        int updated = voucherOrderMapper.update(null,
                new UpdateWrapper<VoucherOrder>()
                        .eq("id", orderId)
                        .eq("user_id", userId)
                        .eq("status", 2)
                        .set("status", 3)
                        .set("use_time", now)
                        .set("update_time", now)
        );
        return updated == 1;
    }

    /**
     * 主动取消或 15 分钟超时关单 CAS 1 -> 4（严格遵循 F1 规则：只回补 DB 与 Redis 库存，不恢复 seckill:order 抢购资格）。
     */
    @Transactional
    public boolean cancelOrCloseOrder(Long orderId, Long expectedUserId, Long voucherId) {
        LocalDateTime now = LocalDateTime.now();
        UpdateWrapper<VoucherOrder> wrapper = new UpdateWrapper<VoucherOrder>()
                .eq("id", orderId)
                .eq("status", 1)
                .set("status", 4)
                .set("update_time", now);
        if (expectedUserId != null) {
            wrapper.eq("user_id", expectedUserId);
        }

        int updated = voucherOrderMapper.update(null, wrapper);
        if (updated != 1) {
            return false;
        }

        int stockRestored = seckillVoucherMapper.update(null,
                new UpdateWrapper<SeckillVoucher>()
                        .eq("voucher_id", voucherId)
                        .setSql("stock = stock + 1")
        );
        if (stockRestored == 1 && orderStockRestoreService != null) {
            orderStockRestoreService.restoreRedisStockAfterCommit(orderId, voucherId);
        }
        return true;
    }

    private boolean isSeckillVoucherValidForOrder(SeckillOrderMessage message) {
        if (voucherMapper != null) {
            Voucher voucher = voucherMapper.selectById(message.getVoucherId());
            if (voucher == null
                    || !Integer.valueOf(1).equals(voucher.getStatus())
                    || !Integer.valueOf(1).equals(voucher.getType())) {
                return false;
            }
        }
        SeckillVoucher seckillVoucher = seckillVoucherMapper.selectById(message.getVoucherId());
        if (seckillVoucher == null) {
            return false;
        }
        LocalDateTime referenceTime = message.getCreateTime() != null
                ? message.getCreateTime()
                : LocalDateTime.now();
        if (seckillVoucher.getBeginTime() != null && referenceTime.isBefore(seckillVoucher.getBeginTime())) {
            return false;
        }
        if (seckillVoucher.getEndTime() != null && referenceTime.isAfter(seckillVoucher.getEndTime())) {
            return false;
        }
        return true;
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
