package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Voucher;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherService;
import com.hmdp.utils.RedisConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class VoucherServiceImpl extends ServiceImpl<VoucherMapper, Voucher> implements IVoucherService {

    @Resource
    private ISeckillVoucherService seckillVoucherService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public Result queryVoucherOfShop(Long shopId) {
        if (shopId == null) {
            return Result.ok(Collections.emptyList());
        }
        List<Voucher> vouchers = getBaseMapper().queryVoucherOfShop(shopId);
        if (vouchers == null || vouchers.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        refreshLiveStockFromRedis(vouchers);
        return Result.ok(vouchers);
    }

    @Override
    @Transactional
    public void addSeckillVoucher(Voucher voucher) {
        save(voucher);
        SeckillVoucher seckillVoucher = new SeckillVoucher();
        seckillVoucher.setVoucherId(voucher.getId());
        seckillVoucher.setStock(voucher.getStock());
        seckillVoucher.setInitStock(voucher.getInitStock() != null ? voucher.getInitStock() : voucher.getStock());
        seckillVoucher.setBeginTime(voucher.getBeginTime());
        seckillVoucher.setEndTime(voucher.getEndTime());
        seckillVoucherService.save(seckillVoucher);

        stringRedisTemplate.opsForValue().set(
                RedisConstants.SECKILL_STOCK_KEY + voucher.getId(),
                voucher.getStock().toString()
        );
    }

    public void refreshLiveStockFromRedis(List<Voucher> vouchers) {
        if (vouchers == null || vouchers.isEmpty() || stringRedisTemplate == null) {
            return;
        }
        List<Voucher> seckillItems = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (Voucher v : vouchers) {
            if (v != null && v.getId() != null && Integer.valueOf(1).equals(v.getType())) {
                seckillItems.add(v);
                keys.add(RedisConstants.SECKILL_STOCK_KEY + v.getId());
                if (v.getInitStock() == null || v.getInitStock() <= 0) {
                    v.setInitStock(v.getStock());
                }
            }
        }
        if (keys.isEmpty()) {
            return;
        }
        try {
            List<String> stockValues = stringRedisTemplate.opsForValue().multiGet(keys);
            if (stockValues == null) {
                return;
            }
            for (int i = 0; i < seckillItems.size() && i < stockValues.size(); i++) {
                String raw = stockValues.get(i);
                if (StrUtil.isNotBlank(raw)) {
                    try {
                        int redisStock = Integer.parseInt(raw.trim());
                        Voucher item = seckillItems.get(i);
                        item.setStock(Math.max(0, redisStock));
                        if (item.getInitStock() == null || item.getInitStock() < item.getStock()) {
                            item.setInitStock(item.getStock());
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } catch (Exception e) {
            log.warn("从 Redis 批量刷新秒杀券实时库存失败，保留数据库库存值兜底", e);
        }
    }
}
