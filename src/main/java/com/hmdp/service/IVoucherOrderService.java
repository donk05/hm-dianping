package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;

public interface IVoucherOrderService extends IService<VoucherOrder> {

    Result seckillVoucher(Long voucherId);

    Result querySeckillResult(Long orderId);

    Result claimOrdinaryVoucher(Long voucherId);

    Result queryMyOrders(Integer status, Integer current);

    Result queryOrderById(Long orderId);

    Result payOrder(Long orderId, Integer payType);

    Result verifyOrder(Long orderId, String code);

    Result cancelOrder(Long orderId);
}
