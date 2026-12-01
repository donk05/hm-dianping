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
    private int sendTimeout;
    private int retryTimesWhenSendFailed;
    private int consumerThreadMin;
    private int consumerThreadMax;
    private int maxReconsumeTimes;
    private int maxSendAttempts;
    private long outboxScanIntervalMs;
    private long outboxInitialDelayMs;
    private long pendingTimeoutSeconds;
    private long sendingLeaseSeconds;
    private long sentLeaseSeconds;
    private long retryIntervalSeconds;
    private int outboxBatchSize;
}
