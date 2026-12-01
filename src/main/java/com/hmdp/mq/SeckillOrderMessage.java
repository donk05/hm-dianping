package com.hmdp.mq;

import lombok.Data;

import java.time.LocalDateTime;

/** RocketMQ 消息体；orderId 是消息的业务幂等键。 */
@Data
public class SeckillOrderMessage {
    private Long orderId;
    private Long userId;
    private Long voucherId;
    private LocalDateTime createTime;
}
