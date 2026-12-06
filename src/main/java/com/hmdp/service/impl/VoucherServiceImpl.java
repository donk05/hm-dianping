package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillOrderOutboxMapper;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class VoucherServiceImpl extends ServiceImpl<VoucherMapper, Voucher> implements IVoucherService {

    @Resource
    private ISeckillVoucherService seckillVoucherService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private VoucherOrderMapper voucherOrderMapper;
    @Resource
    private SeckillOrderOutboxMapper seckillOrderOutboxMapper;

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
        enrichUserVoucherStatus(vouchers);
        return Result.ok(vouchers);
    }

    @Override
    public Result queryDrops(String state) {
        List<Voucher> all = getBaseMapper().queryAllDropVouchers();
        if (all == null || all.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        refreshLiveStockFromRedis(all);
        enrichUserVoucherStatus(all);

        String normalizedState = StrUtil.isBlank(state)
                ? "all"
                : state.trim().toLowerCase(Locale.ROOT);
        LocalDateTime now = LocalDateTime.now();

        List<Voucher> liveList = new ArrayList<>();
        List<Voucher> upcomingList = new ArrayList<>();
        List<Voucher> endedList = new ArrayList<>();

        for (Voucher v : all) {
            if (v == null) {
                continue;
            }
            String bucket = classifyDropState(v, now);
            if ("live".equals(bucket)) {
                liveList.add(v);
            } else if ("upcoming".equals(bucket)) {
                upcomingList.add(v);
            } else if ("ended".equals(bucket)) {
                endedList.add(v);
            }
        }

        // LIVE 排序：有库存秒杀券优先 -> 日常特惠普通券 -> 已抢光秒杀券（保留 100% 进度张力）
        liveList.sort(Comparator
                .comparingInt(this::liveSortRank)
                .thenComparing(v -> v.getBeginTime() == null ? LocalDateTime.MAX : v.getBeginTime())
                .thenComparing(v -> v.getId() == null ? Long.MAX_VALUE : v.getId()));

        upcomingList.sort(Comparator
                .comparing((Voucher v) -> v.getBeginTime() == null ? LocalDateTime.MAX : v.getBeginTime())
                .thenComparing(v -> v.getId() == null ? Long.MAX_VALUE : v.getId()));

        endedList.sort(Comparator
                .comparing((Voucher v) -> v.getEndTime() == null ? LocalDateTime.MIN : v.getEndTime(), Comparator.reverseOrder())
                .thenComparing(v -> v.getId() == null ? 0L : v.getId(), Comparator.reverseOrder()));

        switch (normalizedState) {
            case "live":
                return Result.ok(liveList);
            case "upcoming":
                return Result.ok(upcomingList);
            case "ended":
                return Result.ok(endedList);
            case "all":
            default:
                List<Voucher> merged = new ArrayList<>(liveList.size() + upcomingList.size() + endedList.size());
                merged.addAll(liveList);
                merged.addAll(upcomingList);
                merged.addAll(endedList);
                return Result.ok(merged);
        }
    }

    @Override
    @Transactional
    public void addSeckillVoucher(Voucher voucher) {
        if (voucher.getType() == null) {
            voucher.setType(1);
        }
        if (voucher.getStatus() == null) {
            voucher.setStatus(1);
        }
        save(voucher);
        int initStock = voucher.getInitStock() != null && voucher.getInitStock() > 0
                ? voucher.getInitStock()
                : (voucher.getStock() == null ? 0 : voucher.getStock());

        SeckillVoucher seckillVoucher = new SeckillVoucher();
        seckillVoucher.setVoucherId(voucher.getId());
        seckillVoucher.setStock(voucher.getStock());
        seckillVoucher.setInitStock(initStock);
        seckillVoucher.setBeginTime(voucher.getBeginTime());
        seckillVoucher.setEndTime(voucher.getEndTime());
        seckillVoucherService.save(seckillVoucher);

        if (stringRedisTemplate != null && voucher.getId() != null) {
            int safeStock = voucher.getStock() == null ? 0 : Math.max(0, voucher.getStock());
            stringRedisTemplate.opsForValue().set(
                    RedisConstants.SECKILL_STOCK_KEY + voucher.getId(),
                    String.valueOf(safeStock)
            );
            Map<String, String> meta = new HashMap<>(6);
            meta.put("status", String.valueOf(voucher.getStatus()));
            meta.put("type", "1");
            meta.put("initStock", String.valueOf(initStock));
            if (voucher.getBeginTime() != null) {
                meta.put("beginTime", String.valueOf(toEpochMillis(voucher.getBeginTime())));
            }
            if (voucher.getEndTime() != null) {
                meta.put("endTime", String.valueOf(toEpochMillis(voucher.getEndTime())));
            }
            stringRedisTemplate.opsForHash().putAll(RedisConstants.SECKILL_META_KEY + voucher.getId(), meta);
        }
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

    public void enrichUserVoucherStatus(List<Voucher> vouchers) {
        if (vouchers == null || vouchers.isEmpty()) {
            return;
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null) {
            for (Voucher v : vouchers) {
                if (v != null) {
                    v.setClaimed(false);
                }
            }
            return;
        }
        Set<Long> voucherIds = vouchers.stream()
                .filter(Objects::nonNull)
                .map(Voucher::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (voucherIds.isEmpty()) {
            return;
        }

        Map<Long, VoucherOrder> orderMap = new HashMap<>();
        if (voucherOrderMapper != null) {
            try {
                List<VoucherOrder> userOrders = voucherOrderMapper.selectList(
                        new QueryWrapper<VoucherOrder>()
                                .eq("user_id", user.getId())
                                .in("voucher_id", voucherIds)
                );
                if (userOrders != null) {
                    for (VoucherOrder order : userOrders) {
                        if (order != null && order.getVoucherId() != null) {
                            orderMap.put(order.getVoucherId(), order);
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("批量回填用户优惠券订单状态失败，降级跳过", e);
            }
        }

        Map<Long, SeckillOrderOutbox> queuingOutboxMap = new HashMap<>();
        if (seckillOrderOutboxMapper != null) {
            try {
                List<SeckillOrderOutbox> outboxes = seckillOrderOutboxMapper.selectList(
                        new QueryWrapper<SeckillOrderOutbox>()
                                .eq("user_id", user.getId())
                                .in("voucher_id", voucherIds)
                                .in("status", Arrays.asList(
                                        SeckillOrderOutbox.STATUS_RESERVED,
                                        SeckillOrderOutbox.STATUS_SENDING,
                                        SeckillOrderOutbox.STATUS_SENT
                                ))
                                .orderByDesc("id")
                );
                if (outboxes != null) {
                    for (SeckillOrderOutbox ob : outboxes) {
                        if (ob != null && ob.getVoucherId() != null && !queuingOutboxMap.containsKey(ob.getVoucherId())) {
                            queuingOutboxMap.put(ob.getVoucherId(), ob);
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("回填用户排队中秒杀请求跳过", e);
            }
        }

        for (Voucher v : vouchers) {
            if (v == null || v.getId() == null) {
                continue;
            }
            VoucherOrder order = orderMap.get(v.getId());
            if (order != null) {
                v.setClaimed(true);
                v.setUserOrderId(order.getId());
                v.setUserOrderStatus(order.getStatus());
            } else if (queuingOutboxMap.containsKey(v.getId())) {
                SeckillOrderOutbox ob = queuingOutboxMap.get(v.getId());
                v.setClaimed(false);
                v.setUserOrderId(ob.getOrderId());
                v.setUserOrderStatus(0); // 0 代表异步排队锁单中
            } else {
                v.setClaimed(false);
            }
        }
    }

    private String classifyDropState(Voucher v, LocalDateTime now) {
        if (Integer.valueOf(3).equals(v.getStatus())) {
            return "ended";
        }
        if (Integer.valueOf(1).equals(v.getType())) {
            if (v.getEndTime() != null && !v.getEndTime().isAfter(now)) {
                return "ended";
            }
            if (v.getBeginTime() != null && v.getBeginTime().isAfter(now)) {
                return "upcoming";
            }
            return "live";
        }
        return Integer.valueOf(1).equals(v.getStatus()) ? "live" : "ended";
    }

    private int liveSortRank(Voucher v) {
        if (Integer.valueOf(1).equals(v.getType())) {
            return (v.getStock() != null && v.getStock() > 0) ? 0 : 2;
        }
        return 1;
    }

    private long toEpochMillis(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
