package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import com.hmdp.utils.RedisConstants;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements IShopTypeService {

    private static final long LOCK_WAIT_MILLIS = 3000L;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private RedissonClient redissonClient;

    @Override
    public Result queryList() {
        Result cachedResult = readCachedList();
        if (cachedResult != null) {
            return cachedResult;
        }

        RLock lock = redissonClient.getLock(RedisConstants.LOCK_SHOP_TYPE_KEY);
        boolean locked = false;
        try {
            locked = lock.tryLock(LOCK_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.warn("查询商户分类等待分布式锁超时, lockKey={}", RedisConstants.LOCK_SHOP_TYPE_KEY);
                Result fallbackResult = readCachedList();
                return fallbackResult != null ? fallbackResult : Result.fail("系统繁忙，请稍后重试");
            }

            // Double-Check：抢锁成功后再次检查缓存，防止并发重复查库
            Result doubleCheckResult = readCachedList();
            if (doubleCheckResult != null) {
                return doubleCheckResult;
            }

            List<ShopType> typeList = query().orderByAsc("sort").list();
            if (typeList == null || typeList.isEmpty()) {
                long nullTtlSeconds = TimeUnit.MINUTES.toSeconds(RedisConstants.CACHE_NULL_TTL)
                        + randomJitterSeconds(RedisConstants.CACHE_NULL_JITTER_MAX_SECONDS);
                stringRedisTemplate.opsForValue().set(
                        RedisConstants.CACHE_SHOP_TYPE_KEY, "", nullTtlSeconds, TimeUnit.SECONDS);
                return Result.fail("没有查到店铺分类信息");
            }

            long ttlSeconds = TimeUnit.MINUTES.toSeconds(RedisConstants.CACHE_SHOP_TYPE_TTL)
                    + randomJitterSeconds(RedisConstants.CACHE_TTL_JITTER_MAX_SECONDS);
            stringRedisTemplate.opsForValue().set(
                    RedisConstants.CACHE_SHOP_TYPE_KEY,
                    JSONUtil.toJsonStr(typeList),
                    ttlSeconds,
                    TimeUnit.SECONDS
            );
            return Result.ok(typeList);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("查询商户分类等待分布式锁被中断, lockKey={}", RedisConstants.LOCK_SHOP_TYPE_KEY, e);
            Result fallbackResult = readCachedList();
            return fallbackResult != null ? fallbackResult : Result.fail("系统繁忙，请稍后重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result saveShopType(ShopType shopType) {
        if (shopType == null) {
            return Result.fail("店铺分类信息不能为空");
        }
        boolean saved = save(shopType);
        if (!saved) {
            return Result.fail("新增店铺分类失败");
        }
        runAfterCommit(this::evictShopTypeCache);
        return Result.ok(shopType.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result updateShopType(ShopType shopType) {
        if (shopType == null || shopType.getId() == null) {
            return Result.fail("店铺分类id不能为空");
        }
        boolean updated = updateById(shopType);
        if (!updated) {
            return Result.fail("店铺分类不存在");
        }
        runAfterCommit(this::evictShopTypeCache);
        return Result.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result deleteShopType(Long id) {
        if (id == null) {
            return Result.fail("店铺分类id不能为空");
        }
        boolean removed = removeById(id);
        if (!removed) {
            return Result.fail("店铺分类不存在");
        }
        runAfterCommit(this::evictShopTypeCache);
        return Result.ok();
    }

    @Override
    public void evictShopTypeCache() {
        try {
            stringRedisTemplate.delete(RedisConstants.CACHE_SHOP_TYPE_KEY);
        } catch (Exception e) {
            log.warn("清理商户分类缓存失败, key={}", RedisConstants.CACHE_SHOP_TYPE_KEY, e);
        }
    }

    private Result readCachedList() {
        String typeJson = stringRedisTemplate.opsForValue().get(RedisConstants.CACHE_SHOP_TYPE_KEY);
        if (StrUtil.isNotBlank(typeJson)) {
            List<ShopType> typeList = JSONUtil.toList(typeJson, ShopType.class);
            return Result.ok(typeList);
        }
        if ("".equals(typeJson)) {
            return Result.fail("没有查到店铺分类信息");
        }
        return null;
    }

    private long randomJitterSeconds(long maxJitterSeconds) {
        if (maxJitterSeconds <= 0) {
            return 0L;
        }
        return ThreadLocalRandom.current().nextLong(maxJitterSeconds + 1);
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
