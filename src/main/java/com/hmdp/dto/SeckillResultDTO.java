package com.hmdp.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 秒杀异步下单三级结果查询 DTO（QUEUING / CREATED / FAILED）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
public class SeckillResultDTO {

    public static final String STATE_QUEUING = "QUEUING";
    public static final String STATE_CREATED = "CREATED";
    public static final String STATE_FAILED = "FAILED";

    @JsonSerialize(using = ToStringSerializer.class)
    private Long orderId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long voucherId;

    private String state;

    private String reason;

    private Integer orderStatus;
}
