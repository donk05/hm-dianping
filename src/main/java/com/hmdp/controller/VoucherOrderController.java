package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.IVoucherOrderService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController
@RequestMapping("/voucher-order")
public class VoucherOrderController {

    @Resource
    private IVoucherOrderService voucherOrderService;

    /**
     * 秒杀券异步预占下单入口
     */
    @PostMapping("seckill/{id}")
    public Result seckillVoucher(@PathVariable("id") Long voucherId) {
        return voucherOrderService.seckillVoucher(voucherId);
    }

    /**
     * 秒杀异步下单三级结果轮询查询（QUEUING / CREATED / FAILED）
     */
    @GetMapping("/seckill/result/{orderId}")
    public Result querySeckillResult(@PathVariable("orderId") Long orderId) {
        return voucherOrderService.querySeckillResult(orderId);
    }

    /**
     * 普通到店礼遇券（type=0）同步下单（遵循 F2 规则：每人限购 1 张）
     */
    @PostMapping("/ordinary/{voucherId}")
    public Result claimOrdinaryVoucher(@PathVariable("voucherId") Long voucherId) {
        return voucherOrderService.claimOrdinaryVoucher(voucherId);
    }

    /**
     * 我的订单分页查询（JOIN 礼遇券与店铺摘要）
     */
    @GetMapping("/mine")
    public Result queryMyOrders(
            @RequestParam(value = "status", required = false) Integer status,
            @RequestParam(value = "current", required = false, defaultValue = "1") Integer current
    ) {
        return voucherOrderService.queryMyOrders(status, current);
    }

    /**
     * 订单与电子券包详情（含 8 位 HMAC-SHA256 核销码）
     */
    @GetMapping("/{id:[0-9]+}")
    public Result queryOrderById(@PathVariable("id") Long orderId) {
        return voucherOrderService.queryOrderById(orderId);
    }

    /**
     * 模拟收银台支付（CAS 1 -> 2 + 幂等赠积分）
     */
    @PutMapping("/{id:[0-9]+}/pay")
    public Result payOrder(
            @PathVariable("id") Long orderId,
            @RequestParam(value = "payType", required = false, defaultValue = "1") Integer payType
    ) {
        return voucherOrderService.payOrder(orderId, payType);
    }

    /**
     * 模拟到店核销（CAS 2 -> 3）
     */
    @PutMapping("/{id:[0-9]+}/verify")
    public Result verifyOrder(
            @PathVariable("id") Long orderId,
            @RequestParam(value = "code", required = false) String code
    ) {
        return voucherOrderService.verifyOrder(orderId, code);
    }

    /**
     * 未支付主动取消（CAS 1 -> 4 + 回补 DB/Redis 库存，不恢复抢购资格，遵循 F1 规则）
     */
    @PutMapping("/{id:[0-9]+}/cancel")
    public Result cancelOrder(@PathVariable("id") Long orderId) {
        return voucherOrderService.cancelOrder(orderId);
    }
}
