package com.hmdp.mq;

import com.hmdp.config.RocketMQProperties;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.impl.SeckillOrderOutboxService;
import com.hmdp.utils.SeckillCompensationUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;

/** 负责 Outbox 记录认领、发送、失败重试和发送侧补偿。 */
@Slf4j
@Service
public class SeckillOrderDispatchService {
    @Resource
    private SeckillOrderOutboxService outboxService;
    @Resource
    private SeckillOrderProducer producer;
    @Resource
    private SeckillCompensationUtils compensationUtils;
    @Resource
    private VoucherOrderMapper voucherOrderMapper;
    @Resource
    private RocketMQProperties properties;

    public void dispatchByOrderId(Long orderId) {
        SeckillOrderOutbox outbox = outboxService.getByOrderId(orderId);
        if (outbox != null) {
            dispatch(outbox);
        }
    }

    public void dispatch(SeckillOrderOutbox outbox) {
        if (!outboxService.tryClaimSending(outbox.getOrderId())) {
            return;
        }

        SeckillOrderMessage message = toMessage(outbox);
        try {
            producer.send(message);
            if (!outboxService.markSent(outbox.getOrderId())) {
                throw new IllegalStateException(
                        "failed to update seckill outbox to SENT"
                );
            }
            log.info("seckill order message sent, orderId={}",
                    outbox.getOrderId());
        } catch (Exception e) {
            handleSendFailure(outbox, message, e);
        }
    }

    private void handleSendFailure(SeckillOrderOutbox outbox,
                                   SeckillOrderMessage message,
                                   Exception exception) {
        int retryCount = outbox.getRetryCount() == null
                ? 0 : outbox.getRetryCount();
        retryCount++;
        String error = exception.toString();

        if (retryCount >= properties.getMaxSendAttempts()) {
            if (compensateOrComplete(outbox, message, error)) {
                return;
            }
            // 补偿失败时已经将 Outbox 标记为 COMPENSATING，恢复任务会继续处理。
            // 不能在 Redis 库存未恢复时把记录标记成已完成。
            return;
        }

        LocalDateTime nextRetryTime = LocalDateTime.now()
                .plusSeconds(backoffSeconds(retryCount));
        outboxService.markRetry(
                outbox.getOrderId(),
                retryCount,
                nextRetryTime,
                error
        );
        log.error("seckill order message send failed, retry later, orderId={}",
                outbox.getOrderId(), exception);
    }

    /**
     * 发送确认不确定或达到发送侧重试上限时，先查最终订单，再执行幂等补偿。
     */
    public boolean compensateOrComplete(
                                        SeckillOrderOutbox outbox,
                                        SeckillOrderMessage message,
                                        String error) {
        VoucherOrder existing = voucherOrderMapper.selectById(
                message.getOrderId()
        );
        if (existing != null) {
            compensationUtils.markCompleted(message);
            outboxService.markCompleted(message.getOrderId());
            return true;
        }

        try {
            compensationUtils.compensate(message);
            outboxService.markCompensated(message.getOrderId(), error);
            log.warn("seckill order compensated after send failures, orderId={}",
                    message.getOrderId());
            return true;
        } catch (Exception compensationException) {
            log.error("seckill order compensation failed, orderId={}",
                    message.getOrderId(), compensationException);
            outboxService.markCompensating(
                    message.getOrderId(),
                    error + "; compensation=" + compensationException
            );
            return false;
        }
    }

    private long backoffSeconds(int retryCount) {
        long base = Math.max(1L, properties.getRetryIntervalSeconds());
        int exponent = Math.min(Math.max(retryCount - 1, 0), 6);
        return base * (1L << exponent);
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
