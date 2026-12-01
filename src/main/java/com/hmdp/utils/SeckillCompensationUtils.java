package com.hmdp.utils;

import com.hmdp.mq.SeckillOrderMessage;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Arrays;

/**
 * 秒杀 Redis 预占的完成和补偿操作。
 *
 * 补偿脚本通过 reservation Hash 的状态保证重复执行不会重复加库存。
 */
@Component
public class SeckillCompensationUtils {
    private static final DefaultRedisScript<Long> COMPENSATE_SCRIPT;

    static {
        COMPENSATE_SCRIPT = new DefaultRedisScript<>();
        COMPENSATE_SCRIPT.setLocation(
                new ClassPathResource("seckill_compensate.lua")
        );
        COMPENSATE_SCRIPT.setResultType(Long.class);
    }

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public void markCompleted(SeckillOrderMessage message) {
        String reservationKey = reservationKey(message.getOrderId());
        if (Boolean.TRUE.equals(
                stringRedisTemplate.hasKey(reservationKey))) {
            stringRedisTemplate.opsForHash().put(
                    reservationKey, "status", "COMPLETED"
            );
            stringRedisTemplate.opsForHash().put(
                    reservationKey,
                    "completedAt",
                    LocalDateTime.now().toString()
            );
        }
    }

    public boolean isReserved(Long orderId) {
        Object status = stringRedisTemplate.opsForHash().get(
                reservationKey(orderId), "status"
        );
        return "RESERVED".equals(status);
    }

    /**
     * 返回 1 表示本次完成了补偿，0 表示已经补偿/没有预占，-1 表示数据不匹配。
     */
    public long compensate(SeckillOrderMessage message) {
        return compensate(message, true);
    }

    /**
     * 释放预占库存；若 MySQL 已确认该用户已有订单，则保留 Redis 一人一单资格。
     */
    public long compensateKeepingUserQualification(
            SeckillOrderMessage message) {
        return compensate(message, false);
    }

    private long compensate(SeckillOrderMessage message,
                            boolean removeUserQualification) {
        Long result = stringRedisTemplate.execute(
                COMPENSATE_SCRIPT,
                Arrays.asList(
                        RedisConstants.SECKILL_STOCK_KEY
                                + message.getVoucherId(),
                        RedisConstants.SECKILL_ORDER_KEY
                                + message.getVoucherId(),
                        reservationKey(message.getOrderId())
                ),
                String.valueOf(message.getUserId()),
                LocalDateTime.now().toString(),
                removeUserQualification ? "1" : "0"
        );
        if (result == null) {
            throw new IllegalStateException(
                    "Redis compensation returned null"
            );
        }
        if (result == -1L) {
            throw new IllegalStateException(
                    "Redis reservation user does not match order"
            );
        }
        return result;
    }

    private String reservationKey(Long orderId) {
        return RedisConstants.SECKILL_RESERVATION_KEY + orderId;
    }
}
