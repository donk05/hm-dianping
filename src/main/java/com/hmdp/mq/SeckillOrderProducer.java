package com.hmdp.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.config.RocketMQProperties;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.client.producer.SendStatus;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 只负责把秒杀消息序列化并可靠地同步发送到 RocketMQ。 */
@Component
public class SeckillOrderProducer {
    @Resource(name = "rocketMqProducer")
    private DefaultMQProducer seckillOrderProducer;
    @Resource
    private RocketMQProperties properties;
    @Resource
    private ObjectMapper objectMapper;

    public SendResult send(SeckillOrderMessage orderMessage)
            throws Exception {
        byte[] body = objectMapper.writeValueAsBytes(orderMessage);
        Message message = new Message(
                properties.getTopic(),
                properties.getTag(),
                body
        );
        message.setKeys(String.valueOf(orderMessage.getOrderId()));
        message.putUserProperty(
                "orderId", String.valueOf(orderMessage.getOrderId())
        );

        SendResult sendResult = seckillOrderProducer.send(
                message,
                properties.getSendTimeout()
        );
        if (sendResult == null
                || sendResult.getSendStatus() != SendStatus.SEND_OK) {
            throw new IllegalStateException(
                    "RocketMQ message was not stored successfully: "
                            + sendResult
            );
        }
        return sendResult;
    }
}
