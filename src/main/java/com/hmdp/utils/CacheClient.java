package com.hmdp.utils;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;

@Slf4j
@Component
public class CacheClient implements DisposableBean {

    private static final int DEFAULT_CORE_POOL_SIZE = 4;
    private static final int DEFAULT_MAX_POOL_SIZE = 8;
    private static final int DEFAULT_QUEUE_CAPACITY = 128;
    private static final long DEFAULT_KEEP_ALIVE_SECONDS = 60L;
    private static final long COLD_LOCK_WAIT_MILLIS = 3000L;
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 10L;

    private final StringRedisTemplate stringRedisTemplate;
    private final RedissonClient redissonClient;
    private final ExecutorService cacheRebuildExecutor;
    private final Set<String> rebuildingKeys = ConcurrentHashMap.newKeySet();

    @Autowired
    public CacheClient(StringRedisTemplate stringRedisTemplate, RedissonClient redissonClient) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.redissonClient = redissonClient;
        this.cacheRebuildExecutor = createBoundedRebuildExecutor(
                DEFAULT_CORE_POOL_SIZE, DEFAULT_MAX_POOL_SIZE, DEFAULT_QUEUE_CAPACITY);
    }

    CacheClient(StringRedisTemplate stringRedisTemplate,
                RedissonClient redissonClient,
                ExecutorService cacheRebuildExecutor) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.redissonClient = redissonClient;
        this.cacheRebuildExecutor = cacheRebuildExecutor;
    }

    CacheClient(StringRedisTemplate stringRedisTemplate,
                RedissonClient redissonClient,
                int corePoolSize,
                int maxPoolSize,
                int queueCapacity) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.redissonClient = redissonClient;
        this.cacheRebuildExecutor = createBoundedRebuildExecutor(corePoolSize, maxPoolSize, queueCapacity);
    }

    private ThreadPoolExecutor createBoundedRebuildExecutor(int corePoolSize, int maxPoolSize, int queueCapacity) {
        AtomicInteger threadNumber = new AtomicInteger(1);
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable, "cache-rebuild-pool-" + threadNumber.getAndIncrement());
            thread.setDaemon(false);
            return thread;
        };
        return new ThreadPoolExecutor(
                corePoolSize,
                maxPoolSize,
                DEFAULT_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                threadFactory,
                (runnable, executor) -> {
                    String rejectedKey = "unknown";
                    if (runnable instanceof KeyedRebuildTask) {
                        rejectedKey = ((KeyedRebuildTask) runnable).getKey();
                        rebuildingKeys.remove(rejectedKey);
                    }
                    log.warn("缓存重建线程池队列已满，丢弃重建任务, key={}, activeCount={}, queueSize={}",
                            rejectedKey, executor.getActiveCount(), executor.getQueue().size());
                }
        );
    }

    public void set(String key, Object value, Long time, TimeUnit unit) {
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), time, unit);
    }

    public void setWithJitter(String key, Object value, Long time, TimeUnit unit, long maxJitterSeconds) {
        long baseSeconds = Math.max(1L, unit.toSeconds(time));
        long ttlSeconds = baseSeconds + randomJitterSeconds(maxJitterSeconds);
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value), ttlSeconds, TimeUnit.SECONDS);
    }

    public void setNullValue(String key) {
        long baseSeconds = TimeUnit.MINUTES.toSeconds(RedisConstants.CACHE_NULL_TTL);
        long ttlSeconds = baseSeconds + randomJitterSeconds(RedisConstants.CACHE_NULL_JITTER_MAX_SECONDS);
        stringRedisTemplate.opsForValue().set(key, "", ttlSeconds, TimeUnit.SECONDS);
    }

    public void setWithLogicalExpire(String key, Object value, Long time, TimeUnit unit) {
        RedisData redisData = new RedisData();
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        redisData.setData(value);
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData));
    }

    public <R, ID> R queryWithPassThrough(String keyPrefix,
                                          ID id,
                                          Class<R> type,
                                          Function<ID, R> dbFallback,
                                          Long time,
                                          TimeUnit unit) {
        return queryWithPassThrough(keyPrefix, id, type, dbFallback, null, time, unit);
    }

    public <R, ID> R queryWithPassThrough(String keyPrefix,
                                          ID id,
                                          Class<R> type,
                                          Function<ID, R> dbFallback,
                                          Predicate<ID> bloomFilter,
                                          Long time,
                                          TimeUnit unit) {
        if (id == null) {
            return null;
        }
        if (bloomFilter != null && !bloomFilter.test(id)) {
            return null;
        }
        String key = keyPrefix + id;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (StrUtil.isNotBlank(json)) {
            return JSONUtil.toBean(json, type);
        }
        if ("".equals(json)) {
            return null;
        }
        R r = dbFallback.apply(id);
        if (r == null) {
            setNullValue(key);
            return null;
        }
        setWithJitter(key, r, time, unit, RedisConstants.CACHE_TTL_JITTER_MAX_SECONDS);
        return r;
    }

    public <R, ID> R queryWithLogicalExpire(String keyPrefix,
                                            ID id,
                                            Class<R> type,
                                            Function<ID, R> dbFallback,
                                            Long time,
                                            TimeUnit unit) {
        return queryWithLogicalExpire(keyPrefix, "lock:" + keyPrefix, id, type, dbFallback, null, time, unit);
    }

    public <R, ID> R queryWithLogicalExpire(String keyPrefix,
                                            String lockKeyPrefix,
                                            ID id,
                                            Class<R> type,
                                            Function<ID, R> dbFallback,
                                            Predicate<ID> bloomFilter,
                                            Long time,
                                            TimeUnit unit) {
        if (id == null) {
            return null;
        }
        if (bloomFilter != null && !bloomFilter.test(id)) {
            return null;
        }
        String key = keyPrefix + id;
        String lockKey = lockKeyPrefix + id;
        String json = stringRedisTemplate.opsForValue().get(key);

        if ("".equals(json)) {
            return null;
        }
        if (json == null) {
            return loadColdDataWithMutex(key, lockKey, id, type, dbFallback, time, unit);
        }

        RedisData redisData = parseRedisData(json);
        if (redisData == null) {
            return loadColdDataWithMutex(key, lockKey, id, type, dbFallback, time, unit);
        }

        R r = extractData(redisData, type);
        LocalDateTime expireTime = redisData.getExpireTime();
        if (expireTime != null && expireTime.isAfter(LocalDateTime.now())) {
            return r;
        }

        submitAsyncRebuild(key, lockKey, id, dbFallback, time, unit);
        return r;
    }

    private <R, ID> R loadColdDataWithMutex(String key,
                                            String lockKey,
                                            ID id,
                                            Class<R> type,
                                            Function<ID, R> dbFallback,
                                            Long time,
                                            TimeUnit unit) {
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            locked = lock.tryLock(COLD_LOCK_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.warn("冷启动回源等待分布式锁超时, key={}, lockKey={}", key, lockKey);
                return readExistingLogicalValue(key, type);
            }

            String doubleCheckJson = stringRedisTemplate.opsForValue().get(key);
            if ("".equals(doubleCheckJson)) {
                return null;
            }
            if (StrUtil.isNotBlank(doubleCheckJson)) {
                RedisData cached = parseRedisData(doubleCheckJson);
                if (cached != null) {
                    return extractData(cached, type);
                }
            }

            R dbValue = dbFallback.apply(id);
            if (dbValue == null) {
                setNullValue(key);
                return null;
            }
            setWithLogicalExpire(key, dbValue, time, unit);
            return dbValue;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("冷启动回源等待分布式锁被中断, key={}, lockKey={}", key, lockKey, e);
            return readExistingLogicalValue(key, type);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private <R, ID> void submitAsyncRebuild(String key,
                                            String lockKey,
                                            ID id,
                                            Function<ID, R> dbFallback,
                                            Long time,
                                            TimeUnit unit) {
        if (!rebuildingKeys.add(key)) {
            return;
        }
        KeyedRebuildTask task = new KeyedRebuildTask(key, () -> {
            RLock lock = redissonClient.getLock(lockKey);
            boolean locked = false;
            try {
                locked = lock.tryLock(0, TimeUnit.SECONDS);
                if (!locked) {
                    return;
                }
                String latestJson = stringRedisTemplate.opsForValue().get(key);
                if ("".equals(latestJson)) {
                    return;
                }
                if (StrUtil.isNotBlank(latestJson)) {
                    RedisData latestData = parseRedisData(latestJson);
                    if (latestData != null
                            && latestData.getExpireTime() != null
                            && latestData.getExpireTime().isAfter(LocalDateTime.now())) {
                        return;
                    }
                }
                R freshValue = dbFallback.apply(id);
                if (freshValue == null) {
                    setNullValue(key);
                } else {
                    setWithLogicalExpire(key, freshValue, time, unit);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("异步缓存重建获取分布式锁被中断, key={}, lockKey={}", key, lockKey, e);
            } catch (Exception e) {
                log.error("异步缓存重建失败, key={}, lockKey={}", key, lockKey, e);
            } finally {
                if (locked && lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
                rebuildingKeys.remove(key);
            }
        });

        try {
            cacheRebuildExecutor.execute(task);
        } catch (RuntimeException e) {
            rebuildingKeys.remove(key);
            log.warn("提交异步缓存重建任务失败, key={}", key, e);
        }
    }

    private <R> R readExistingLogicalValue(String key, Class<R> type) {
        String latestJson = stringRedisTemplate.opsForValue().get(key);
        if (StrUtil.isBlank(latestJson)) {
            return null;
        }
        RedisData cached = parseRedisData(latestJson);
        return cached == null ? null : extractData(cached, type);
    }

    private RedisData parseRedisData(String json) {
        try {
            return JSONUtil.toBean(json, RedisData.class);
        } catch (Exception e) {
            log.warn("缓存 JSON 解析 RedisData 失败, json={}", json, e);
            return null;
        }
    }

    private <R> R extractData(RedisData redisData, Class<R> type) {
        Object rawData = redisData.getData();
        if (rawData == null) {
            return null;
        }
        if (rawData instanceof JSONObject) {
            return JSONUtil.toBean((JSONObject) rawData, type);
        }
        if (type.isInstance(rawData)) {
            return type.cast(rawData);
        }
        return JSONUtil.toBean(JSONUtil.toJsonStr(rawData), type);
    }

    private long randomJitterSeconds(long maxJitterSeconds) {
        if (maxJitterSeconds <= 0) {
            return 0L;
        }
        return ThreadLocalRandom.current().nextLong(maxJitterSeconds + 1);
    }

    boolean isRebuilding(String key) {
        return rebuildingKeys.contains(key);
    }

    @Override
    public void destroy() {
        cacheRebuildExecutor.shutdown();
        try {
            if (!cacheRebuildExecutor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                log.warn("缓存重建线程池在 {}s 内未完成停机，强制关闭", SHUTDOWN_TIMEOUT_SECONDS);
                cacheRebuildExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("缓存重建线程池优雅停机被中断，立即强制关闭", e);
            cacheRebuildExecutor.shutdownNow();
        }
    }

    private static final class KeyedRebuildTask implements Runnable {
        private final String key;
        private final Runnable delegate;

        private KeyedRebuildTask(String key, Runnable delegate) {
            this.key = key;
            this.delegate = delegate;
        }

        private String getKey() {
            return key;
        }

        @Override
        public void run() {
            delegate.run();
        }
    }
}
