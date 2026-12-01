package com.hmdp.utils;

import cn.hutool.json.JSONUtil;
import com.hmdp.entity.Shop;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CacheClientTest {

    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RedissonClient redissonClient;
    private RLock lock;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redissonClient.getLock(anyString())).thenReturn(lock);
    }

    @Test
    void queryWithLogicalExpireInterceptsByBloomFilterWithoutTouchingRedisOrDb() {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        AtomicInteger dbCalls = new AtomicInteger();

        Shop result = client.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY,
                RedisConstants.LOCK_SHOP_KEY,
                999L,
                Shop.class,
                id -> {
                    dbCalls.incrementAndGet();
                    return buildShop(id, "不应该查库");
                },
                id -> false,
                30L,
                TimeUnit.MINUTES
        );

        assertNull(result);
        assertEquals(0, dbCalls.get());
        verify(valueOperations, never()).get(anyString());
    }

    @Test
    void queryWithLogicalExpireWritesJitteredNullValueAndShortCircuitsSubsequentHit() throws Exception {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        String key = RedisConstants.CACHE_SHOP_KEY + 404L;

        when(valueOperations.get(key)).thenReturn(null, null, "");
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        AtomicInteger dbCalls = new AtomicInteger();
        Function<Long, Shop> dbFallback = id -> {
            dbCalls.incrementAndGet();
            return null;
        };

        Shop first = client.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                404L, Shop.class, dbFallback, id -> true, 30L, TimeUnit.MINUTES);
        assertNull(first);
        assertEquals(1, dbCalls.get());

        ArgumentCaptor<Long> ttlCaptor = ArgumentCaptor.forClass(Long.class);
        verify(valueOperations).set(eq(key), eq(""), ttlCaptor.capture(), eq(TimeUnit.SECONDS));
        long nullTtl = ttlCaptor.getValue();
        long minNullTtl = TimeUnit.MINUTES.toSeconds(RedisConstants.CACHE_NULL_TTL);
        long maxNullTtl = minNullTtl + RedisConstants.CACHE_NULL_JITTER_MAX_SECONDS;
        assertTrue(nullTtl >= minNullTtl && nullTtl <= maxNullTtl,
                "空值 TTL 应带随机抖动，实际: " + nullTtl);
        verify(lock).unlock();

        // 第二次命中空值哨兵，直接返回 null 不查库、不抢锁
        Shop second = client.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                404L, Shop.class, dbFallback, id -> true, 30L, TimeUnit.MINUTES);
        assertNull(second);
        assertEquals(1, dbCalls.get());
        verify(lock, times(1)).tryLock(anyLong(), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void queryWithLogicalExpireColdMissLoadsFromDbWithWatchdogLockAndDynamicLockKey() throws Exception {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        String key = "cache:custom:10";
        String expectedLockKey = "lock:cache:custom:10";
        Shop dbShop = buildShop(10L, "冷启动商户");

        when(valueOperations.get(key)).thenReturn(null, null);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        Shop result = client.queryWithLogicalExpire(
                "cache:custom:", 10L, Shop.class, id -> dbShop, 30L, TimeUnit.MINUTES);

        assertNotNull(result);
        assertEquals("冷启动商户", result.getName());
        verify(redissonClient).getLock(expectedLockKey);
        verify(lock).tryLock(anyLong(), eq(TimeUnit.MILLISECONDS));
        verify(lock).isHeldByCurrentThread();
        verify(lock).unlock();

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(eq(key), jsonCaptor.capture());
        RedisData written = JSONUtil.toBean(jsonCaptor.getValue(), RedisData.class);
        assertNotNull(written.getExpireTime());
        assertTrue(written.getExpireTime().isAfter(LocalDateTime.now()));
    }

    @Test
    void queryWithLogicalExpireColdMissDoubleCheckHitsCacheSkipsDb() throws Exception {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        String key = RedisConstants.CACHE_SHOP_KEY + 11L;
        String cachedJson = buildLogicalJson(buildShop(11L, "并发已回填"), LocalDateTime.now().plusMinutes(10));

        when(valueOperations.get(key)).thenReturn(null, cachedJson);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        AtomicInteger dbCalls = new AtomicInteger();
        Shop result = client.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                11L, Shop.class, id -> {
                    dbCalls.incrementAndGet();
                    return buildShop(id, "不应查库");
                }, id -> true, 30L, TimeUnit.MINUTES);

        assertNotNull(result);
        assertEquals("并发已回填", result.getName());
        assertEquals(0, dbCalls.get());
        verify(lock).unlock();
    }

    @Test
    void queryWithLogicalExpireColdMissRestoresInterruptStatusWhenInterrupted() throws Exception {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        String key = RedisConstants.CACHE_SHOP_KEY + 12L;

        when(valueOperations.get(key)).thenReturn(null, null);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenThrow(new InterruptedException("interrupted"));

        try {
            Shop result = client.queryWithLogicalExpire(
                    RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                    12L, Shop.class, id -> buildShop(id, "不应查库"), id -> true, 30L, TimeUnit.MINUTES);
            assertNull(result);
            assertTrue(Thread.currentThread().isInterrupted());
            verify(lock, never()).unlock();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void queryWithLogicalExpireAsyncRebuildLocksAndUnlocksOnSameWorkerThread() throws Exception {
        ExecutorService singleWorker = Executors.newSingleThreadExecutor();
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, singleWorker);
        String key = RedisConstants.CACHE_SHOP_KEY + 1L;
        String expiredJson = buildLogicalJson(buildShop(1L, "旧商户名称"), LocalDateTime.now().minusMinutes(5));
        Shop freshShop = buildShop(1L, "新商户名称");

        when(valueOperations.get(key)).thenReturn(expiredJson, expiredJson);

        AtomicLong lockThreadId = new AtomicLong(-1L);
        AtomicLong unlockThreadId = new AtomicLong(-1L);
        CountDownLatch finishedLatch = new CountDownLatch(1);

        when(lock.tryLock(0L, TimeUnit.SECONDS)).thenAnswer(invocation -> {
            lockThreadId.set(Thread.currentThread().getId());
            return true;
        });
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        doAnswer(invocation -> {
            unlockThreadId.set(Thread.currentThread().getId());
            finishedLatch.countDown();
            return null;
        }).when(lock).unlock();

        try {
            long callerThreadId = Thread.currentThread().getId();
            Shop returned = client.queryWithLogicalExpire(
                    RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                    1L, Shop.class, id -> freshShop, id -> true, 30L, TimeUnit.MINUTES);

            assertNotNull(returned);
            assertEquals("旧商户名称", returned.getName());
            assertTrue(finishedLatch.await(5, TimeUnit.SECONDS), "异步重建未在预期时间内完成");

            assertNotEquals(callerThreadId, lockThreadId.get(), "加锁必须在异步重建线程中执行");
            assertEquals(lockThreadId.get(), unlockThreadId.get(), "加锁与解锁必须在同一异步线程中执行");
            verify(valueOperations).set(eq(key), anyString());
            verify(lock).tryLock(0L, TimeUnit.SECONDS);
            verify(lock).isHeldByCurrentThread();
            verify(lock).unlock();
        } finally {
            client.destroy();
        }
    }

    @Test
    void queryWithLogicalExpireAsyncRebuildDoubleCheckSkipsDbWhenAlreadyRefreshed() throws Exception {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        String key = RedisConstants.CACHE_SHOP_KEY + 2L;
        String expiredJson = buildLogicalJson(buildShop(2L, "旧数据"), LocalDateTime.now().minusMinutes(1));
        String refreshedJson = buildLogicalJson(buildShop(2L, "已刷新数据"), LocalDateTime.now().plusMinutes(20));

        when(valueOperations.get(key)).thenReturn(expiredJson, refreshedJson);
        when(lock.tryLock(0L, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        AtomicInteger dbCalls = new AtomicInteger();
        Shop returned = client.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                2L, Shop.class, id -> {
                    dbCalls.incrementAndGet();
                    return buildShop(id, "不应查库");
                }, id -> true, 30L, TimeUnit.MINUTES);

        assertEquals("旧数据", returned.getName());
        assertEquals(0, dbCalls.get());
        verify(valueOperations, never()).set(eq(key), anyString());
        verify(lock).unlock();
        assertFalse(client.isRebuilding(key));
    }

    @Test
    void queryWithLogicalExpireAsyncRebuildWritesNullValueWhenDeletedInDb() throws Exception {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        String key = RedisConstants.CACHE_SHOP_KEY + 3L;
        String expiredJson = buildLogicalJson(buildShop(3L, "已下架旧数据"), LocalDateTime.now().minusMinutes(1));

        when(valueOperations.get(key)).thenReturn(expiredJson, expiredJson);
        when(lock.tryLock(0L, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        Shop returned = client.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                3L, Shop.class, id -> null, id -> true, 30L, TimeUnit.MINUTES);

        assertEquals("已下架旧数据", returned.getName());
        verify(valueOperations).set(eq(key), eq(""), anyLong(), eq(TimeUnit.SECONDS));
        verify(lock).unlock();
    }

    @Test
    void queryWithLogicalExpireDeduplicatesInFlightAsyncRebuildsLocally() throws Exception {
        AtomicInteger submittedTasks = new AtomicInteger();
        AtomicReference<Runnable> capturedTask = new AtomicReference<>();
        ExecutorService capturingExecutor = mock(ExecutorService.class);
        doAnswer(invocation -> {
            submittedTasks.incrementAndGet();
            capturedTask.set(invocation.getArgument(0));
            return null;
        }).when(capturingExecutor).execute(org.mockito.ArgumentMatchers.any(Runnable.class));

        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, capturingExecutor);
        String key = RedisConstants.CACHE_SHOP_KEY + 4L;
        String expiredJson = buildLogicalJson(buildShop(4L, "热点商户"), LocalDateTime.now().minusSeconds(10));
        when(valueOperations.get(key)).thenReturn(expiredJson);
        when(lock.tryLock(0L, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        // 连续触发 5 次过期读请求，本地防洪应只提交 1 次异步任务
        for (int i = 0; i < 5; i++) {
            Shop shop = client.queryWithLogicalExpire(
                    RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                    4L, Shop.class, id -> buildShop(id, "刷新后"), id -> true, 30L, TimeUnit.MINUTES);
            assertEquals("热点商户", shop.getName());
        }
        assertEquals(1, submittedTasks.get());
        assertTrue(client.isRebuilding(key));

        // 执行完该异步任务后，in-flight 占位被释放，后续过期读可重新触发
        capturedTask.get().run();
        assertFalse(client.isRebuilding(key));

        client.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                4L, Shop.class, id -> buildShop(id, "再次刷新"), id -> true, 30L, TimeUnit.MINUTES);
        assertEquals(2, submittedTasks.get());
    }

    @Test
    void boundedExecutorDiscardsOverflowTaskAndReleasesRebuildingKey() throws Exception {
        // core=1, max=1, queueCapacity=1：第 1 个占线程，第 2 个占队列，第 3 个必触发拒绝策略
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, 1, 1, 1);
        CountDownLatch taskStarted = new CountDownLatch(1);
        CountDownLatch releaseBlocker = new CountDownLatch(1);

        String key1 = RedisConstants.CACHE_SHOP_KEY + 101L;
        String key2 = RedisConstants.CACHE_SHOP_KEY + 102L;
        String key3 = RedisConstants.CACHE_SHOP_KEY + 103L;

        when(valueOperations.get(key1)).thenReturn(buildLogicalJson(buildShop(101L, "S1"), LocalDateTime.now().minusMinutes(1)));
        when(valueOperations.get(key2)).thenReturn(buildLogicalJson(buildShop(102L, "S2"), LocalDateTime.now().minusMinutes(1)));
        when(valueOperations.get(key3)).thenReturn(buildLogicalJson(buildShop(103L, "S3"), LocalDateTime.now().minusMinutes(1)));
        when(lock.tryLock(0L, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        try {
            // key1 占用唯一工作线程并阻塞
            client.queryWithLogicalExpire(
                    RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                    101L, Shop.class, id -> {
                        taskStarted.countDown();
                        try {
                            releaseBlocker.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return buildShop(id, "S1-new");
                    }, id -> true, 30L, TimeUnit.MINUTES);
            assertTrue(taskStarted.await(5, TimeUnit.SECONDS));

            // key2 进入容量为 1 的有界队列
            client.queryWithLogicalExpire(
                    RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                    102L, Shop.class, id -> buildShop(id, "S2-new"), id -> true, 30L, TimeUnit.MINUTES);

            // key3 触发拒绝策略：应被丢弃且不抛异常，且 rebuildingKeys 中的 key3 立即清理
            Shop key3Result = client.queryWithLogicalExpire(
                    RedisConstants.CACHE_SHOP_KEY, RedisConstants.LOCK_SHOP_KEY,
                    103L, Shop.class, id -> buildShop(id, "S3-new"), id -> true, 30L, TimeUnit.MINUTES);

            assertNotNull(key3Result);
            assertEquals("S3", key3Result.getName());
            assertFalse(client.isRebuilding(key3), "被拒绝丢弃的 key 必须从 rebuildingKeys 释放");
        } finally {
            releaseBlocker.countDown();
            client.destroy();
        }
    }

    @Test
    void queryWithPassThroughHandlesHitNullAndJitteredWrite() {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, directExecutor());
        String key = RedisConstants.CACHE_SHOP_KEY + 20L;
        Shop dbShop = buildShop(20L, "穿透测试商户");

        when(valueOperations.get(key)).thenReturn(null);
        Shop loaded = client.queryWithPassThrough(
                RedisConstants.CACHE_SHOP_KEY, 20L, Shop.class, id -> dbShop, 30L, TimeUnit.MINUTES);
        assertNotNull(loaded);
        assertEquals("穿透测试商户", loaded.getName());

        ArgumentCaptor<Long> ttlCaptor = ArgumentCaptor.forClass(Long.class);
        verify(valueOperations).set(eq(key), anyString(), ttlCaptor.capture(), eq(TimeUnit.SECONDS));
        long ttl = ttlCaptor.getValue();
        long baseSeconds = TimeUnit.MINUTES.toSeconds(30L);
        assertTrue(ttl >= baseSeconds && ttl <= baseSeconds + RedisConstants.CACHE_TTL_JITTER_MAX_SECONDS);
    }

    @Test
    void destroyShutsDownExecutorGracefully() {
        CacheClient client = new CacheClient(stringRedisTemplate, redissonClient, 1, 1, 4);
        client.destroy();
        // 再次调用幂等不抛异常
        client.destroy();
    }

    private ExecutorService directExecutor() {
        return new AbstractExecutorService() {
            private volatile boolean shutdown = false;

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @Override
            public List<Runnable> shutdownNow() {
                shutdown = true;
                return Collections.emptyList();
            }

            @Override
            public boolean isShutdown() {
                return shutdown;
            }

            @Override
            public boolean isTerminated() {
                return shutdown;
            }

            @Override
            public boolean awaitTermination(long timeout, TimeUnit unit) {
                return true;
            }

            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
    }

    private Shop buildShop(Long id, String name) {
        Shop shop = new Shop();
        shop.setId(id);
        shop.setName(name);
        shop.setTypeId(1L);
        return shop;
    }

    private String buildLogicalJson(Shop shop, LocalDateTime expireTime) {
        RedisData data = new RedisData();
        data.setData(shop);
        data.setExpireTime(expireTime);
        return JSONUtil.toJsonStr(data);
    }
}
