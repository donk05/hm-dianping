package com.hmdp.config;

import com.hmdp.mq.InteractionEventConsumer;
import com.hmdp.mq.OrderTimeoutConsumer;
import com.hmdp.mq.SeckillOrderConsumer;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(RocketMQProperties.class)
public class RocketMQConfig {

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    public DefaultMQProducer rocketMqProducer(RocketMQProperties properties) {
        DefaultMQProducer producer = new DefaultMQProducer(
                properties.getProducerGroup()
        );
        producer.setNamesrvAddr(properties.getNameServer());
        producer.setSendMsgTimeout(properties.getSendTimeout());
        producer.setRetryTimesWhenSendFailed(
                properties.getRetryTimesWhenSendFailed()
        );
        producer.setRetryAnotherBrokerWhenNotStoreOK(true);
        return producer;
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    public DefaultMQPushConsumer rocketMqConsumer(
            RocketMQProperties properties,
            SeckillOrderConsumer listener
    ) throws MQClientException {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(
                properties.getConsumerGroup()
        );
        consumer.setNamesrvAddr(properties.getNameServer());
        consumer.setConsumeThreadMin(properties.getConsumerThreadMin());
        consumer.setConsumeThreadMax(properties.getConsumerThreadMax());
        consumer.setMaxReconsumeTimes(properties.getMaxReconsumeTimes());
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(
                // 新 Consumer Group 首次启动不能跳过已经写入 Topic 的订单消息；
                // 已存在 Group 仍会从 RocketMQ 保存的消费位点继续消费。
                ConsumeFromWhere.CONSUME_FROM_MIN_OFFSET
        );
        consumer.subscribe(properties.getTopic(), properties.getTag());
        consumer.registerMessageListener(
                (MessageListenerConcurrently) listener
        );
        return consumer;
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    public DefaultMQPushConsumer orderTimeoutMqConsumer(
            RocketMQProperties properties,
            OrderTimeoutConsumer listener
    ) throws MQClientException {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(
                properties.getTimeoutConsumerGroup()
        );
        consumer.setNamesrvAddr(properties.getNameServer());
        consumer.setConsumeThreadMin(2);
        consumer.setConsumeThreadMax(4);
        consumer.setMaxReconsumeTimes(properties.getMaxReconsumeTimes());
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_MIN_OFFSET);
        String topic = properties.getTimeoutTopic() != null
                ? properties.getTimeoutTopic()
                : properties.getTopic();
        String tag = properties.getTimeoutTag() != null
                ? properties.getTimeoutTag()
                : "ORDER_TIMEOUT_CLOSE";
        consumer.subscribe(topic, tag);
        consumer.registerMessageListener((MessageListenerConcurrently) listener);
        return consumer;
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "rocketmq", name = "interaction-enabled", havingValue = "true", matchIfMissing = true)
    public DefaultMQPushConsumer interactionMqConsumer(
            RocketMQProperties properties,
            InteractionEventConsumer listener
    ) throws MQClientException {
        DefaultMQPushConsumer consumer = new DefaultMQPushConsumer(
                properties.getInteractionConsumerGroup()
        );
        consumer.setNamesrvAddr(properties.getNameServer());
        consumer.setConsumeThreadMin(2);
        consumer.setConsumeThreadMax(4);
        consumer.setMaxReconsumeTimes(properties.getMaxReconsumeTimes());
        consumer.setConsumeMessageBatchMaxSize(4);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_LAST_OFFSET);
        String topic = properties.getInteractionTopic() != null
                ? properties.getInteractionTopic()
                : "hmdp-interaction-topic";
        String tag = properties.getInteractionTag() != null
                ? properties.getInteractionTag()
                : "INTERACTION_EVENT";
        consumer.subscribe(topic, tag);
        consumer.registerMessageListener((MessageListenerConcurrently) listener);
        return consumer;
    }
}
