package com.hmdp.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.config.RocketMQProperties;
import com.hmdp.entity.Notification;
import com.hmdp.service.INotificationService;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class InteractionEventMqTest {

    private ObjectMapper objectMapper;
    private RocketMQProperties properties;
    private DefaultMQProducer mqProducer;
    private InteractionEventProducer producer;
    private INotificationService notificationService;
    private InteractionEventConsumer consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        properties = new RocketMQProperties();
        mqProducer = mock(DefaultMQProducer.class);

        producer = new InteractionEventProducer();
        ReflectionTestUtils.setField(producer, "mqProducer", mqProducer);
        ReflectionTestUtils.setField(producer, "properties", properties);
        ReflectionTestUtils.setField(producer, "objectMapper", objectMapper);

        notificationService = mock(INotificationService.class);
        consumer = new InteractionEventConsumer();
        ReflectionTestUtils.setField(consumer, "objectMapper", objectMapper);
        ReflectionTestUtils.setField(consumer, "notificationService", notificationService);
    }

    @Test
    void sendInteractionSafely_shouldPublishToInteractionTopic() throws Exception {
        SendResult okResult = new SendResult();
        okResult.setSendStatus(SendStatus.SEND_OK);
        when(mqProducer.send(any(Message.class), anyLong())).thenReturn(okResult);

        producer.sendInteractionSafely(1L, 2L, Notification.TYPE_LIKE, Notification.TARGET_BLOG, 10L, "天目里手冲指南");

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(mqProducer, times(1)).send(captor.capture(), eq(3000L));
        Message sent = captor.getValue();
        assertEquals("hmdp-interaction-topic", sent.getTopic());
        assertEquals("INTERACTION_EVENT", sent.getTags());

        InteractionEventMessage decoded = objectMapper.readValue(sent.getBody(), InteractionEventMessage.class);
        assertEquals(1L, decoded.getUserId());
        assertEquals(2L, decoded.getActorId());
        assertEquals(Notification.TYPE_LIKE, decoded.getType());
        assertEquals(10L, decoded.getTargetId());
        assertEquals("天目里手冲指南", decoded.getContent());
    }

    @Test
    void sendInteractionSafely_shouldSkipSelfInteractionAndDisabledFlag() throws Exception {
        producer.sendInteractionSafely(1L, 1L, Notification.TYPE_LIKE, Notification.TARGET_BLOG, 10L, "self");
        properties.setInteractionEnabled(false);
        producer.sendInteractionSafely(1L, 2L, Notification.TYPE_FOLLOW, Notification.TARGET_USER, 2L, "follow");

        verify(mqProducer, never()).send(any(Message.class), anyLong());
    }

    @Test
    void sendInteractionSafely_shouldFailOpenWhenBrokerThrows() throws Exception {
        when(mqProducer.send(any(Message.class), anyLong())).thenThrow(new RuntimeException("broker down"));

        assertDoesNotThrow(() ->
                producer.sendInteractionSafely(1L, 2L, Notification.TYPE_COMMENT, Notification.TARGET_BLOG, 5L, "好赞！")
        );
    }

    @Test
    void consumer_shouldPersistValidNotificationAndSkipInvalidOrSelf() throws Exception {
        InteractionEventMessage payload = new InteractionEventMessage(
                1L, 3L, Notification.TYPE_COMMENT, Notification.TARGET_BLOG, 20L, "太好拍了", System.currentTimeMillis()
        );
        MessageExt ext = new MessageExt();
        ext.setMsgId("msg-1");
        ext.setBody(objectMapper.writeValueAsBytes(payload));

        ConsumeConcurrentlyStatus status = consumer.consumeMessage(
                Collections.singletonList(ext),
                mock(ConsumeConcurrentlyContext.class)
        );
        assertEquals(ConsumeConcurrentlyStatus.CONSUME_SUCCESS, status);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, times(1)).recordNotification(captor.capture());
        Notification saved = captor.getValue();
        assertEquals(1L, saved.getUserId());
        assertEquals(3L, saved.getActorId());
        assertEquals(Notification.TYPE_COMMENT, saved.getType());
        assertEquals(0, saved.getIsRead());

        // Malformed payload should not block consumer
        MessageExt bad = new MessageExt();
        bad.setMsgId("msg-bad");
        bad.setBody("not-json".getBytes(StandardCharsets.UTF_8));
        assertEquals(
                ConsumeConcurrentlyStatus.CONSUME_SUCCESS,
                consumer.consumeMessage(Collections.singletonList(bad), mock(ConsumeConcurrentlyContext.class))
        );
    }

    @Test
    void consumer_shouldReturnReconsumeLaterOnPersistenceError() throws Exception {
        InteractionEventMessage payload = new InteractionEventMessage(
                1L, 4L, Notification.TYPE_FOLLOW, Notification.TARGET_USER, 4L, "关注了你", System.currentTimeMillis()
        );
        MessageExt ext = new MessageExt();
        ext.setMsgId("msg-err");
        ext.setBody(objectMapper.writeValueAsBytes(payload));
        doThrow(new RuntimeException("db timeout")).when(notificationService).recordNotification(any(Notification.class));

        ConsumeConcurrentlyStatus status = consumer.consumeMessage(
                Collections.singletonList(ext),
                mock(ConsumeConcurrentlyContext.class)
        );
        assertEquals(ConsumeConcurrentlyStatus.RECONSUME_LATER, status);
    }
}
