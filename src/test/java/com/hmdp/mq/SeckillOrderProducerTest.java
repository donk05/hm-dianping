package com.hmdp.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hmdp.config.RocketMQProperties;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SeckillOrderProducerTest {
    private DefaultMQProducer mqProducer;
    private SeckillOrderProducer producer;
    private RocketMQProperties properties;

    @BeforeEach
    void setUp() {
        mqProducer = mock(DefaultMQProducer.class);
        properties = new RocketMQProperties();
        properties.setTopic("hmdp-seckill-order-topic");
        properties.setTag("SECKILL_ORDER");
        properties.setSendTimeout(1234);

        producer = new SeckillOrderProducer();
        ReflectionTestUtils.setField(producer, "seckillOrderProducer",
                mqProducer);
        ReflectionTestUtils.setField(producer, "properties", properties);
        ReflectionTestUtils.setField(producer, "objectMapper",
                new ObjectMapper().registerModule(new JavaTimeModule()));
    }

    @Test
    void sendUsesOrderIdAsMessageKeyAndChecksSuccessStatus() throws Exception {
        SendResult sendResult = mock(SendResult.class);
        when(sendResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(mqProducer.send(any(Message.class), eq(1234L)))
                .thenReturn(sendResult);

        SeckillOrderMessage message = message();
        producer.send(message);

        org.mockito.ArgumentCaptor<Message> captor =
                org.mockito.ArgumentCaptor.forClass(Message.class);
        verify(mqProducer).send(captor.capture(), eq(1234L));
        Message sent = captor.getValue();
        assertEquals("hmdp-seckill-order-topic", sent.getTopic());
        assertEquals("SECKILL_ORDER", sent.getTags());
        assertEquals("10001", sent.getKeys());
        assertEquals("10001", sent.getProperty("orderId"));
    }

    @Test
    void sendThrowsWhenBrokerDoesNotConfirmStorage() throws Exception {
        SendResult sendResult = mock(SendResult.class);
        when(sendResult.getSendStatus())
                .thenReturn(SendStatus.FLUSH_SLAVE_TIMEOUT);
        when(mqProducer.send(any(Message.class), eq(1234L)))
                .thenReturn(sendResult);

        assertThrows(IllegalStateException.class,
                () -> producer.send(message()));
    }

    private SeckillOrderMessage message() {
        SeckillOrderMessage message = new SeckillOrderMessage();
        message.setOrderId(10001L);
        message.setUserId(20001L);
        message.setVoucherId(30001L);
        message.setCreateTime(LocalDateTime.of(2026, 11, 26, 11, 0));
        return message;
    }
}
