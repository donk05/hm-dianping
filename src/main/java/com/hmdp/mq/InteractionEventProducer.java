package com.hmdp.mq;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.config.RocketMQProperties;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Objects;

/**
 * 社区互动事件 RocketMQ 生产者（点赞、评论回复、关注异步通知，严格 Fail-Open 不影响主链路）。
 */
@Slf4j
@Component
public class InteractionEventProducer {

    private static final int MAX_CONTENT_SNIPPET = 120;

    @Resource(name = "rocketMqProducer")
    private DefaultMQProducer mqProducer;

    @Resource
    private RocketMQProperties properties;

    @Resource
    private ObjectMapper objectMapper;

    public SendResult sendInteraction(InteractionEventMessage payload) throws Exception {
        if (payload == null || payload.getUserId() == null || payload.getActorId() == null
                || payload.getType() == null || payload.getTargetType() == null || payload.getTargetId() == null) {
            return null;
        }
        // 不向自己发送互动通知
        if (Objects.equals(payload.getUserId(), payload.getActorId())) {
            return null;
        }
        if (payload.getOccurredAt() == null) {
            payload.setOccurredAt(System.currentTimeMillis());
        }
        if (StrUtil.isNotBlank(payload.getContent()) && payload.getContent().length() > MAX_CONTENT_SNIPPET) {
            payload.setContent(payload.getContent().substring(0, MAX_CONTENT_SNIPPET));
        }

        String topic = StrUtil.isNotBlank(properties.getInteractionTopic())
                ? properties.getInteractionTopic()
                : "hmdp-interaction-topic";
        String tag = StrUtil.isNotBlank(properties.getInteractionTag())
                ? properties.getInteractionTag()
                : "INTERACTION_EVENT";

        byte[] body = objectMapper.writeValueAsBytes(payload);
        Message message = new Message(topic, tag, body);
        message.setKeys("interact-" + payload.getType() + "-" + payload.getActorId() + "-" + payload.getTargetId());

        SendResult result = mqProducer.send(message, properties.getSendTimeout());
        if (result == null || result.getSendStatus() != SendStatus.SEND_OK) {
            throw new IllegalStateException("RocketMQ interaction event was not stored: " + result);
        }
        return result;
    }

    /**
     * 安全发送互动通知：忽略自互动与异常降级记录告警，不阻塞点赞/评论/关注核心业务。
     */
    public void sendInteractionSafely(Long receiverUserId, Long actorId, int type, int targetType, Long targetId, String content) {
        if (receiverUserId == null || actorId == null || targetId == null || Objects.equals(receiverUserId, actorId)) {
            return;
        }
        if (properties != null && !properties.isInteractionEnabled()) {
            return;
        }
        try {
            InteractionEventMessage msg = new InteractionEventMessage(
                    receiverUserId,
                    actorId,
                    type,
                    targetType,
                    targetId,
                    StrUtil.isBlank(content) ? "" : content.trim(),
                    System.currentTimeMillis()
            );
            sendInteraction(msg);
        } catch (Exception e) {
            log.warn("投递互动消息通知失败（已降级跳过），receiverId={}, actorId={}, type={}, targetId={}",
                    receiverUserId, actorId, type, targetId, e);
        }
    }
}
