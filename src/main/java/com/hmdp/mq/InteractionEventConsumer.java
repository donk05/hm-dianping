package com.hmdp.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.entity.Notification;
import com.hmdp.service.INotificationService;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * 社区互动消息 RocketMQ 消费者（O5）：异步持久化至 tb_notification 并维护 Redis 未读数。
 */
@Slf4j
@Component
public class InteractionEventConsumer implements MessageListenerConcurrently {

    @Resource
    private ObjectMapper objectMapper;

    @Resource
    private INotificationService notificationService;

    @Override
    public ConsumeConcurrentlyStatus consumeMessage(
            List<MessageExt> messages,
            ConsumeConcurrentlyContext context
    ) {
        if (messages == null || messages.isEmpty()) {
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        }
        for (MessageExt ext : messages) {
            if (ext == null || ext.getBody() == null) {
                continue;
            }
            InteractionEventMessage payload;
            try {
                payload = objectMapper.readValue(ext.getBody(), InteractionEventMessage.class);
            } catch (Exception e) {
                log.error("解析互动通知消息失败，跳过无效载荷, msgId={}, keys={}", ext.getMsgId(), ext.getKeys(), e);
                continue;
            }
            if (payload == null || payload.getUserId() == null || payload.getActorId() == null
                    || payload.getType() == null || payload.getTargetType() == null || payload.getTargetId() == null) {
                continue;
            }
            if (Objects.equals(payload.getUserId(), payload.getActorId())) {
                continue;
            }
            try {
                Notification notification = new Notification()
                        .setUserId(payload.getUserId())
                        .setActorId(payload.getActorId())
                        .setType(payload.getType())
                        .setTargetType(payload.getTargetType())
                        .setTargetId(payload.getTargetId())
                        .setContent(payload.getContent())
                        .setIsRead(0)
                        .setCreateTime(payload.getOccurredAt() != null
                                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(payload.getOccurredAt()), ZoneId.systemDefault())
                                : LocalDateTime.now());
                notificationService.recordNotification(notification);
            } catch (Exception e) {
                log.error("消费互动通知失败，等待重试, msgId={}, receiverId={}", ext.getMsgId(), payload.getUserId(), e);
                return ConsumeConcurrentlyStatus.RECONSUME_LATER;
            }
        }
        return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
    }
}
