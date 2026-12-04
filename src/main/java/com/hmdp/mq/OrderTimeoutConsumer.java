package com.hmdp.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.impl.VoucherOrderTransactionService;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;

/**
 * RocketMQ 5.5.1 15 分钟超时未支付定时关单消费者（幂等 CAS 1 -> 4 + 回补库存，遵循 F1 & F3 规则）。
 */
@Slf4j
@Component
public class OrderTimeoutConsumer implements MessageListenerConcurrently {

    @Resource
    private ObjectMapper objectMapper;

    @Resource
    private VoucherOrderMapper voucherOrderMapper;

    @Resource
    private VoucherOrderTransactionService transactionService;

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(
            List<MessageExt> messages,
            ConsumeConcurrentlyContext context
    ) {
        if (messages == null || messages.isEmpty()) {
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        }
        MessageExt ext = messages.get(0);
        OrderTimeoutMessage payload;
        try {
            payload = objectMapper.readValue(ext.getBody(), OrderTimeoutMessage.class);
        } catch (Exception e) {
            log.error("解析超时关单消息失败，跳过无效载荷, msgId={}, keys={}",
                    ext.getMsgId(), ext.getKeys(), e);
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        }

        if (payload == null || payload.getOrderId() == null) {
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        }

        try {
            Long voucherId = payload.getVoucherId();
            if (voucherId == null && voucherOrderMapper != null) {
                VoucherOrder order = voucherOrderMapper.selectById(payload.getOrderId());
                if (order == null || !Integer.valueOf(1).equals(order.getStatus())) {
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                }
                voucherId = order.getVoucherId();
            }
            if (voucherId == null) {
                return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            }

            boolean closed = transactionService.cancelOrCloseOrder(payload.getOrderId(), null, voucherId);
            if (closed) {
                log.info("RocketMQ 定时关单成功并回补库存, orderId={}, voucherId={}",
                        payload.getOrderId(), voucherId);
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        } catch (Exception e) {
            log.error("执行超时关单异常，等待 MQ 重试或每分钟扫表兜底, orderId={}", payload.getOrderId(), e);
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        }
    }
}
