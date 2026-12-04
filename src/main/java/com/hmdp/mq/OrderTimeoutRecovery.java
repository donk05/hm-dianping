package com.hmdp.mq;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.config.RocketMQProperties;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.impl.OrderStockRestoreService;
import com.hmdp.service.impl.VoucherOrderTransactionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 每分钟超时未支付订单扫表兜底任务（遵循 F1 & F3 规则）：
 * 1. 扫描 status = 1 AND create_time <= now - 15m 的订单执行幂等 CAS 1 -> 4 并回补库存；
 * 2. 对 afterCommit 阶段因 Redis 瞬时异常未能完成的库存回补执行幂等 Lua 重试。
 */
@Slf4j
@Component
public class OrderTimeoutRecovery {

    @Resource
    private VoucherOrderMapper voucherOrderMapper;

    @Resource
    private VoucherOrderTransactionService transactionService;

    @Resource
    private OrderStockRestoreService orderStockRestoreService;

    @Resource
    private RocketMQProperties properties;

    @Scheduled(
            fixedDelayString = "${rocketmq.order-timeout-scan-interval-ms:60000}",
            initialDelayString = "${rocketmq.order-timeout-initial-delay-ms:15000}"
    )
    public int scanAndCloseExpiredOrders() {
        if (orderStockRestoreService != null) {
            orderStockRestoreService.retryPendingRestores();
        }
        if (voucherOrderMapper == null || transactionService == null) {
            return 0;
        }

        long timeoutMinutes = (properties != null && properties.getOrderPayTimeoutMinutes() > 0)
                ? properties.getOrderPayTimeoutMinutes()
                : 15L;
        int batchSize = (properties != null && properties.getOrderTimeoutBatchSize() > 0)
                ? properties.getOrderTimeoutBatchSize()
                : 100;

        LocalDateTime deadline = currentDateTime().minusMinutes(timeoutMinutes);
        List<VoucherOrder> expiredOrders = voucherOrderMapper.selectList(
                new QueryWrapper<VoucherOrder>()
                        .eq("status", 1)
                        .le("create_time", deadline)
                        .orderByAsc("create_time")
                        .last("LIMIT " + batchSize)
        );
        if (expiredOrders == null || expiredOrders.isEmpty()) {
            return 0;
        }

        int closedCount = 0;
        for (VoucherOrder order : expiredOrders) {
            if (order == null || order.getId() == null || order.getVoucherId() == null) {
                continue;
            }
            try {
                if (transactionService.cancelOrCloseOrder(order.getId(), null, order.getVoucherId())) {
                    closedCount++;
                    log.info("定时扫表兜底关闭超时未支付订单, orderId={}, voucherId={}",
                            order.getId(), order.getVoucherId());
                }
            } catch (Exception e) {
                log.error("扫表关闭超时订单失败, orderId={}", order.getId(), e);
            }
        }
        return closedCount;
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }
}
