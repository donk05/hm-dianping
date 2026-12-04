package com.hmdp.mq;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * RocketMQ 5.5.1 订单超时未支付自动关单定时消息体。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderTimeoutMessage {
    private Long orderId;
    private Long userId;
    private Long voucherId;
    private Long deliverTimeMs;
}
