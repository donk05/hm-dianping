package com.hmdp.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * 我的订单列表与电子券包详情 DTO（聚合订单、礼遇券与门店摘要及动态核销码）。
 */
@Data
@Accessors(chain = true)
public class VoucherOrderDTO {

    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long userId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long voucherId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long shopId;

    private Integer payType;

    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime expireTime;

    private LocalDateTime payTime;

    private LocalDateTime useTime;

    private LocalDateTime refundTime;

    private LocalDateTime updateTime;

    private String voucherTitle;

    private String voucherSubTitle;

    private String voucherCover;

    private String voucherTag;

    private String voucherRules;

    private Long payValue;

    private Long actualValue;

    private Integer voucherType;

    private String shopName;

    private String shopArea;

    private String shopAddress;

    private String verifyCode;
}
