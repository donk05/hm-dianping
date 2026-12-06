package com.hmdp.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "rocketmq")
public class RocketMQProperties {
    private String nameServer;
    private String producerGroup;
    private String consumerGroup;
    private String topic;
    private String tag;
    private int sendTimeout = 3000;
    private int retryTimesWhenSendFailed = 2;
    private int consumerThreadMin = 4;
    private int consumerThreadMax = 8;
    private int maxReconsumeTimes = 16;
    private int maxSendAttempts = 8;
    private long outboxScanIntervalMs = 5000L;
    private long outboxInitialDelayMs = 10000L;
    private long pendingTimeoutSeconds = 60L;
    private long sendingLeaseSeconds = 60L;
    private long sentLeaseSeconds = 300L;
    private long retryIntervalSeconds = 5L;
    private int outboxBatchSize = 100;

    /** 15分钟超时关单独立消费组与标签（默认复用已创建的秒杀 Topic，通过 Tag + 独立消费组完全隔离） */
    private String timeoutConsumerGroup = "hmdp-order-timeout-consumer";
    private String timeoutTopic = "hmdp-seckill-order-topic";
    private String timeoutTag = "ORDER_TIMEOUT_CLOSE";
    private long orderPayTimeoutMinutes = 15L;
    private long orderTimeoutScanIntervalMs = 60000L;
    private long orderTimeoutInitialDelayMs = 15000L;
    private int orderTimeoutBatchSize = 100;

    /** 互动消息通知（O5）独立 Topic 与消费组 */
    private boolean interactionEnabled = true;
    private String interactionConsumerGroup = "hmdp-interaction-consumer";
    private String interactionTopic = "hmdp-interaction-topic";
    private String interactionTag = "INTERACTION_EVENT";
}
