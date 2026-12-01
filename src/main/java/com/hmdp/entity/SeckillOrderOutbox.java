package com.hmdp.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 秒杀订单的可靠消息 Outbox 记录。
 *
 * 这张表记录的是“待发送/已发送/已完成”的消息生命周期，不是最终订单表。
 */
@Data
@TableName("tb_seckill_order_outbox")
public class SeckillOrderOutbox {
    public static final int STATUS_CREATED = 0;
    public static final int STATUS_RESERVED = 1;
    public static final int STATUS_SENDING = 2;
    public static final int STATUS_SENT = 3;
    public static final int STATUS_COMPLETED = 4;
    public static final int STATUS_REJECTED = 5;
    public static final int STATUS_COMPENSATED = 6;
    public static final int STATUS_DEAD = 7;
    public static final int STATUS_COMPENSATING = 8;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private Long userId;
    private Long voucherId;
    private Integer status;
    private Integer retryCount;
    private LocalDateTime nextRetryTime;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
