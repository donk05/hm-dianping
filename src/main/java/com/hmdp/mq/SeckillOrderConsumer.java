package com.hmdp.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.config.RocketMQProperties;
import com.hmdp.service.impl.SeckillOrderOutboxService;
import com.hmdp.service.impl.VoucherOrderTransactionService;
import com.hmdp.utils.SeckillCompensationUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * RocketMQ 并发消费者。单条消息一个批次，避免批量失败时重复处理整批订单。
 */
@Slf4j
@Component
public class SeckillOrderConsumer implements MessageListenerConcurrently {
    @Resource
    private ObjectMapper objectMapper;
    @Resource
    private VoucherOrderTransactionService transactionService;
    @Resource
    private SeckillOrderOutboxService outboxService;
    @Resource
    private SeckillCompensationUtils compensationUtils;
    @Resource
    private SeckillOrderDispatchService dispatchService;
    @Resource
    private OrderTimeoutProducer orderTimeoutProducer;
    @Resource
    private RedissonClient redissonClient;
    @Resource
    private RocketMQProperties properties;

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(
            List<MessageExt> messages,
            ConsumeConcurrentlyContext context
    ) {
        if (messages == null || messages.isEmpty()) {
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        }

        MessageExt messageExt = messages.get(0);
        SeckillOrderMessage orderMessage;
        try {
            orderMessage = objectMapper.readValue(
                    messageExt.getBody(),
                    SeckillOrderMessage.class
            );
            validate(orderMessage);
        } catch (Exception e) {
            log.error("invalid seckill order message, msgId={}, keys={}",
                    messageExt.getMsgId(), messageExt.getKeys(), e);
            return retryOrDeadLetter(messageExt, null, e);
        }

        RLock lock = redissonClient.getLock(
                "lock:order:" + orderMessage.getUserId()
        );
        boolean locked = false;
        try {
            locked = lock.tryLock(0, TimeUnit.SECONDS);
            if (!locked) {
                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
            }

            VoucherOrderTransactionService.ConsumeResult result =
                    transactionService.createOrder(orderMessage);
            switch (result) {
                case CREATED:
                    // DB 订单事务已提交：先执行 Redis 完成收尾，再异步注册 15 分钟超时定时关单消息（F3 规则）
                    compensationUtils.markCompleted(orderMessage);
                    if (orderTimeoutProducer != null) {
                        orderTimeoutProducer.sendTimeoutCloseSafely(
                                orderMessage.getOrderId(),
                                orderMessage.getUserId(),
                                orderMessage.getVoucherId()
                        );
                    }
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                case ALREADY_EXISTS:
                    // DB 事务已经提交；Redis 状态更新失败时让 MQ 重试。
                    compensationUtils.markCompleted(orderMessage);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                case DUPLICATE_USER_VOUCHER:
                    // 已有订单的用户资格不能被这次失败请求的补偿移除。
                    compensateBusinessFailure(orderMessage,
                            "database business validation failed: " + result,
                            false);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                case STOCK_NOT_ENOUGH:
                case VOUCHER_INVALID:
                    compensateBusinessFailure(orderMessage,
                            "database business validation failed: " + result,
                            true);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                case TERMINAL:
                default:
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            }
        } catch (Exception e) {
            log.error("consume seckill order failed, orderId={}, reconsumeTimes={}",
                    orderMessage.getOrderId(),
                    messageExt.getReconsumeTimes(), e);
            return retryOrDeadLetter(messageExt, orderMessage, e);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void compensateBusinessFailure(SeckillOrderMessage message,
                                           String reason,
                                           boolean removeUserQualification) {
        if (removeUserQualification) {
            compensationUtils.compensate(message);
        } else {
            compensationUtils.compensateKeepingUserQualification(message);
        }
        outboxService.markCompensated(message.getOrderId(), reason);
    }

    private ConsumeConcurrentlyStatus retryOrDeadLetter(
            MessageExt messageExt,
            SeckillOrderMessage message,
            Exception exception
    ) {
        if (messageExt.getReconsumeTimes()
                >= properties.getMaxReconsumeTimes()) {
            if (message != null) {
                try {
                    boolean compensated = dispatchService.compensateOrComplete(
                            outboxService.getByOrderId(message.getOrderId()),
                            message,
                            exception.toString()
                    );
                    if (compensated) {
                        log.warn("seckill order reached retry limit; "
                                        + "compensation completed, message will enter DLQ, orderId={}",
                                message.getOrderId());
                    }
                } catch (Exception compensationException) {
                    log.error("final seckill compensation failed, orderId={}",
                            message.getOrderId(), compensationException);
                }
            }
            // 返回失败，让 RocketMQ 按消费重试上限进入 %DLQ%ConsumerGroup。
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
        return ConsumeConcurrentlyStatus.RECONSUME_LATER;
    }

    private void validate(SeckillOrderMessage message) {
        if (message == null
                || message.getOrderId() == null
                || message.getUserId() == null
                || message.getVoucherId() == null) {
            throw new IllegalArgumentException(
                    "orderId, userId and voucherId are required"
            );
        }
    }
}
