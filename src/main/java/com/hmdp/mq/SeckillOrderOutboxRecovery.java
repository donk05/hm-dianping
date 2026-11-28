package com.hmdp.mq;

import com.hmdp.config.RocketMQProperties;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.impl.SeckillOrderOutboxService;
import com.hmdp.utils.SeckillCompensationUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 恢复应用在“Outbox 已写入 / Redis 已预占 / MQ 尚未确认”之间宕机的记录。
 */
@Slf4j
@Component
public class SeckillOrderOutboxRecovery {
    @Resource
    private SeckillOrderOutboxService outboxService;
    @Resource
    private SeckillOrderDispatchService dispatchService;
    @Resource
    private SeckillCompensationUtils compensationUtils;
    @Resource
    private RocketMQProperties properties;
    @Resource
    private VoucherOrderMapper voucherOrderMapper;

    @Scheduled(
            fixedDelayString = "${rocketmq.outbox-scan-interval-ms}",
            initialDelayString = "${rocketmq.outbox-initial-delay-ms}"
    )
    public void recover() {
        List<SeckillOrderOutbox> records = outboxService.findRecoverable(
                properties.getOutboxBatchSize()
        );
        LocalDateTime now = LocalDateTime.now();
        for (SeckillOrderOutbox record : records) {
            try {
                if (record.getStatus()
                        == SeckillOrderOutbox.STATUS_CREATED) {
                    recoverCreated(record, now);
                    continue;
                }
                if (record.getStatus()
                        == SeckillOrderOutbox.STATUS_SENDING) {
                    recoverSending(record, now);
                    continue;
                }
                if (record.getStatus()
                        == SeckillOrderOutbox.STATUS_SENT) {
                    recoverSent(record, now);
                    continue;
                }
                if (record.getStatus()
                        == SeckillOrderOutbox.STATUS_RESERVED
                        && isDue(record, now)) {
                    dispatchService.dispatch(record);
                    continue;
                }
                if (record.getStatus()
                        == SeckillOrderOutbox.STATUS_COMPENSATING) {
                    SeckillOrderMessage message = toMessage(record);
                    dispatchService.compensateOrComplete(
                            record, message, record.getLastError()
                    );
                }
            } catch (Exception e) {
                log.error("seckill outbox recovery failed, orderId={}",
                        record.getOrderId(), e);
            }
        }
    }

    private void recoverCreated(SeckillOrderOutbox record,
                                LocalDateTime now) {
        if (compensationUtils.isReserved(record.getOrderId())) {
            outboxService.markReserved(record.getOrderId());
            return;
        }
        if (record.getCreatedAt() != null
                && record.getCreatedAt().plusSeconds(
                properties.getPendingTimeoutSeconds()).isBefore(now)) {
            outboxService.markRejected(
                    record.getOrderId(),
                    "outbox created but Redis reservation was not found"
            );
        }
    }

    private void recoverSending(SeckillOrderOutbox record,
                                LocalDateTime now) {
        if (record.getUpdatedAt() != null
                && record.getUpdatedAt().plusSeconds(
                properties.getSendingLeaseSeconds()).isBefore(now)) {
            outboxService.resetStaleSending(
                    record.getOrderId(),
                    now.minusSeconds(properties.getSendingLeaseSeconds())
            );
        }
    }

    private void recoverSent(SeckillOrderOutbox record,
                             LocalDateTime now) {
        VoucherOrder order = voucherOrderMapper.selectById(record.getOrderId());
        if (order != null) {
            SeckillOrderMessage message = toMessage(record);
            compensationUtils.markCompleted(message);
            outboxService.markCompleted(record.getOrderId());
            return;
        }
        if (record.getUpdatedAt() != null
                && record.getUpdatedAt().plusSeconds(
                properties.getSentLeaseSeconds()).isBefore(now)
                && outboxService.resetStaleSent(
                record.getOrderId(),
                now.minusSeconds(properties.getSentLeaseSeconds()))) {
            log.warn("stale SENT outbox reset for idempotent resend, orderId={}",
                    record.getOrderId());
        }
    }

    private boolean isDue(SeckillOrderOutbox record, LocalDateTime now) {
        return record.getNextRetryTime() == null
                || !record.getNextRetryTime().isAfter(now);
    }

    private SeckillOrderMessage toMessage(SeckillOrderOutbox outbox) {
        SeckillOrderMessage message = new SeckillOrderMessage();
        message.setOrderId(outbox.getOrderId());
        message.setUserId(outbox.getUserId());
        message.setVoucherId(outbox.getVoucherId());
        message.setCreateTime(outbox.getCreatedAt());
        return message;
    }
}
