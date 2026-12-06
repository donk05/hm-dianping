package com.hmdp.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.config.RocketMQProperties;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.concurrent.TimeUnit;

/**
 * 投递 RocketMQ 5.5.1 原生定时关单消息（setDeliverTimeMs，遵循 F3 规则）。
 */
@Slf4j
@Component
public class OrderTimeoutProducer {

    @Resource(name = "rocketMqProducer")
    private DefaultMQProducer mqProducer;

    @Resource
    private RocketMQProperties properties;

    @Resource
    private ObjectMapper objectMapper;

    public SendResult sendTimeoutCloseMessage(Long orderId, Long userId, Long voucherId) throws Exception {
        long timeoutMinutes = properties.getOrderPayTimeoutMinutes() > 0
                ? properties.getOrderPayTimeoutMinutes()
                : 15L;
        long deliverTimeMs = currentTimeMillis() + TimeUnit.MINUTES.toMillis(timeoutMinutes);

        OrderTimeoutMessage payload = new OrderTimeoutMessage(orderId, userId, voucherId, deliverTimeMs);
        byte[] body = objectMapper.writeValueAsBytes(payload);

        String topic = properties.getTimeoutTopic() != null
                ? properties.getTimeoutTopic()
                : properties.getTopic();
        String tag = properties.getTimeoutTag() != null
                ? properties.getTimeoutTag()
                : "ORDER_TIMEOUT_CLOSE";

        Message message = new Message(topic, tag, body);
        message.setKeys("timeout-" + orderId);
        message.putUserProperty("orderId", String.valueOf(orderId));
        message.setDeliverTimeMs(deliverTimeMs);

        SendResult sendResult = mqProducer.send(message, properties.getSendTimeout());
        if (sendResult == null || sendResult.getSendStatus() != SendStatus.SEND_OK) {
            throw new IllegalStateException("RocketMQ timeout-close message was not stored: " + sendResult);
        }
        return sendResult;
    }

    /**
     * 安全投递定时关单消息：异常时降级记录告警，交由每分钟 @Scheduled 扫表任务兜底关单，不阻塞已提交订单。
     */
    public void sendTimeoutCloseSafely(Long orderId, Long userId, Long voucherId) {
        if (orderId == null || voucherId == null) {
            return;
        }
        try {
            sendTimeoutCloseMessage(orderId, userId, voucherId);
        } catch (Exception e) {
            log.warn("投递 15 分钟定时关单消息失败，将由每分钟扫表兜底处理, orderId={}, voucherId={}",
                    orderId, voucherId, e);
        }
    }

    protected long currentTimeMillis() {
        return System.currentTimeMillis();
    }
}
