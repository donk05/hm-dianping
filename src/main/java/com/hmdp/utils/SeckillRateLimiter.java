package com.hmdp.utils;

import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateIntervalUnit;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 秒杀入口两级限流器（遵循 F8 规则）：
 * 1. 全局维度：单实例 Redisson RRateLimiter 令牌桶（仅占用固定全局 Key，绝不按 userId 创建 RRateLimiter）。
 * 2. 用户维度：Redis Lua 固定窗口（INCR + EXPIRE 1s 原子执行，自动过期零内存泄漏）。
 */
@Slf4j
@Component
public class SeckillRateLimiter {

    public enum Decision {
        ALLOWED,
        GLOBAL_LIMITED,
        USER_LIMITED
    }

    private static final DefaultRedisScript<Long> USER_RATE_SCRIPT;

    static {
        USER_RATE_SCRIPT = new DefaultRedisScript<>();
        USER_RATE_SCRIPT.setLocation(new ClassPathResource("seckill_user_rate_limit.lua"));
        USER_RATE_SCRIPT.setResultType(Long.class);
    }

    private final AtomicBoolean globalRateInitialized = new AtomicBoolean(false);

    @Value("${hmdp.seckill.global-qps:300}")
    private long globalPermitsPerSecond = 300L;

    @Value("${hmdp.seckill.user-qps:3}")
    private long userPermitsPerSecond = 3L;

    @Value("${hmdp.seckill.user-window-seconds:1}")
    private long userWindowSeconds = 1L;

    @Resource
    private RedissonClient redissonClient;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public Decision tryAcquire(Long userId) {
        if (!acquireGlobalPermit()) {
            return Decision.GLOBAL_LIMITED;
        }
        if (userId != null && !acquireUserPermit(userId)) {
            return Decision.USER_LIMITED;
        }
        return Decision.ALLOWED;
    }

    private boolean acquireGlobalPermit() {
        if (redissonClient == null || globalPermitsPerSecond <= 0) {
            return true;
        }
        try {
            RRateLimiter limiter = redissonClient.getRateLimiter(RedisConstants.SECKILL_GLOBAL_RATE_KEY);
            if (limiter == null) {
                return true;
            }
            if (globalRateInitialized.compareAndSet(false, true)) {
                limiter.trySetRate(RateType.OVERALL, globalPermitsPerSecond, 1L, RateIntervalUnit.SECONDS);
            }
            return limiter.tryAcquire();
        } catch (Exception e) {
            globalRateInitialized.set(false);
            log.warn("全局秒杀令牌桶限流执行异常，Fail-Open 放行交由后续闸门保护", e);
            return true;
        }
    }

    private boolean acquireUserPermit(Long userId) {
        if (stringRedisTemplate == null || userPermitsPerSecond <= 0) {
            return true;
        }
        try {
            String key = RedisConstants.SECKILL_USER_RATE_KEY + userId;
            Long allowed = stringRedisTemplate.execute(
                    USER_RATE_SCRIPT,
                    Collections.singletonList(key),
                    String.valueOf(userPermitsPerSecond),
                    String.valueOf(Math.max(1L, userWindowSeconds))
            );
            return allowed == null || allowed == 1L;
        } catch (Exception e) {
            log.warn("用户维度秒杀限流脚本执行异常，userId={}，Fail-Open 放行", userId, e);
            return true;
        }
    }
}
