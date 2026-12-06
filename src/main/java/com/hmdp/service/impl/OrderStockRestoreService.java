package com.hmdp.service.impl;

import com.hmdp.utils.RedisConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 取消订单 / 超时关单后的 Redis 库存幂等回补服务（严格遵循 F1 规则：只回补库存，不恢复抢购资格）。
 * 支持 Spring 事务 afterCommit 触发，并在 Redis 瞬时抖动时记录内存待重试队列交由定时扫表兜底重试。
 */
@Slf4j
@Service
public class OrderStockRestoreService {

    private static final DefaultRedisScript<Long> STOCK_RESTORE_SCRIPT;
    private static final String ROLLBACK_MARK_TTL_SECONDS = "604800"; // 7 天幂等防重窗口
    private static final int MAX_PENDING_SIZE = 10_000;

    static {
        STOCK_RESTORE_SCRIPT = new DefaultRedisScript<>();
        STOCK_RESTORE_SCRIPT.setLocation(new ClassPathResource("seckill_stock_restore.lua"));
        STOCK_RESTORE_SCRIPT.setResultType(Long.class);
    }

    /** orderId -> voucherId（仅当 afterCommit Redis 回补瞬时异常时暂存重试） */
    private final ConcurrentHashMap<Long, Long> pendingRestores = new ConcurrentHashMap<>();

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public void restoreRedisStockAfterCommit(Long orderId, Long voucherId) {
        if (orderId == null || voucherId == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    tryRestoreRedisStock(orderId, voucherId);
                }
            });
        } else {
            tryRestoreRedisStock(orderId, voucherId);
        }
    }

    public boolean tryRestoreRedisStock(Long orderId, Long voucherId) {
        if (orderId == null || voucherId == null || stringRedisTemplate == null) {
            return false;
        }
        try {
            Long res = stringRedisTemplate.execute(
                    STOCK_RESTORE_SCRIPT,
                    Arrays.asList(
                            RedisConstants.SECKILL_STOCK_KEY + voucherId,
                            RedisConstants.SECKILL_ORDER_ROLLBACK_KEY + orderId
                    ),
                    ROLLBACK_MARK_TTL_SECONDS
            );
            pendingRestores.remove(orderId);
            log.debug("关单 Redis 库存幂等回补完成, orderId={}, voucherId={}, scriptResult={}",
                    orderId, voucherId, res);
            return true;
        } catch (Exception e) {
            if (pendingRestores.size() < MAX_PENDING_SIZE) {
                pendingRestores.put(orderId, voucherId);
            }
            log.warn("关单后回补 Redis 库存失败，已加入补偿队列等待定时扫表重试, orderId={}, voucherId={}",
                    orderId, voucherId, e);
            return false;
        }
    }

    public int retryPendingRestores() {
        if (pendingRestores.isEmpty()) {
            return 0;
        }
        int succeeded = 0;
        for (Map.Entry<Long, Long> entry : pendingRestores.entrySet()) {
            if (tryRestoreRedisStock(entry.getKey(), entry.getValue())) {
                succeeded++;
            }
        }
        return succeeded;
    }

    public int getPendingCount() {
        return pendingRestores.size();
    }
}
