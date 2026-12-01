package com.hmdp.service.impl;

import cn.hutool.json.JSONUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.utils.RedisConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopTypeServiceImplTest {

    private ShopTypeMapper shopTypeMapper;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RedissonClient redissonClient;
    private RLock lock;
    private ShopTypeServiceImpl shopTypeService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        shopTypeMapper = mock(ShopTypeMapper.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redissonClient.getLock(RedisConstants.LOCK_SHOP_TYPE_KEY)).thenReturn(lock);

        shopTypeService = new ShopTypeServiceImpl();
        ReflectionTestUtils.setField(shopTypeService, "baseMapper", shopTypeMapper);
        ReflectionTestUtils.setField(shopTypeService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(shopTypeService, "redissonClient", redissonClient);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryListReturnsCachedJsonDirectlyWithoutLockOrDb() {
        List<ShopType> expected = Arrays.asList(buildType(1L, "美食", 1), buildType(2L, "KTV", 2));
        when(valueOperations.get(RedisConstants.CACHE_SHOP_TYPE_KEY)).thenReturn(JSONUtil.toJsonStr(expected));

        Result result = shopTypeService.queryList();

        assertTrue(result.getSuccess());
        List<ShopType> actual = (List<ShopType>) result.getData();
        assertEquals(2, actual.size());
        assertEquals("美食", actual.get(0).getName());
        verify(redissonClient, never()).getLock(anyString());
        verify(shopTypeMapper, never()).selectList(any());
        verify(stringRedisTemplate, never()).opsForList();
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryListUnderConcurrencyQueriesDbOnceAndOverwritesStringWithJitteredTtl() throws Exception {
        List<ShopType> dbTypes = Arrays.asList(buildType(1L, "美食", 1), buildType(2L, "丽人", 2));
        AtomicReference<String> redisStore = new AtomicReference<>();
        AtomicReference<Long> storedTtl = new AtomicReference<>();
        AtomicInteger dbQueryCount = new AtomicInteger();
        ReentrantLock realMutex = new ReentrantLock();

        when(valueOperations.get(RedisConstants.CACHE_SHOP_TYPE_KEY)).thenAnswer(inv -> redisStore.get());
        doAnswer(inv -> {
            redisStore.set(inv.getArgument(1));
            storedTtl.set(inv.getArgument(2));
            return null;
        }).when(valueOperations).set(eq(RedisConstants.CACHE_SHOP_TYPE_KEY), anyString(), anyLong(), eq(TimeUnit.SECONDS));

        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenAnswer(inv -> realMutex.tryLock(inv.getArgument(0), inv.getArgument(1)));
        when(lock.isHeldByCurrentThread()).thenAnswer(inv -> realMutex.isHeldByCurrentThread());
        doAnswer(inv -> {
            realMutex.unlock();
            return null;
        }).when(lock).unlock();

        when(shopTypeMapper.selectList(any())).thenAnswer(inv -> {
            dbQueryCount.incrementAndGet();
            return dbTypes;
        });

        int concurrency = 8;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        try {
            List<Callable<Result>> tasks = Collections.nCopies(concurrency, () -> shopTypeService.queryList());
            List<Future<Result>> futures = pool.invokeAll(tasks);
            for (Future<Result> future : futures) {
                Result res = future.get(5, TimeUnit.SECONDS);
                assertTrue(res.getSuccess());
                List<ShopType> list = (List<ShopType>) res.getData();
                assertEquals(2, list.size(), "并发下分类列表绝不能重复追加膨胀");
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, dbQueryCount.get(), "高并发未命中应通过互斥锁 + Double-Check 仅回源一次 DB");
        verify(stringRedisTemplate, never()).opsForList();
        assertNotNull(storedTtl.get());
        long baseTtl = TimeUnit.MINUTES.toSeconds(RedisConstants.CACHE_SHOP_TYPE_TTL);
        assertTrue(storedTtl.get() >= baseTtl
                && storedTtl.get() <= baseTtl + RedisConstants.CACHE_TTL_JITTER_MAX_SECONDS);
    }

    @Test
    void queryListCachesShortNullValueWhenDbEmptyAndShortCircuitsNextCall() throws Exception {
        when(valueOperations.get(RedisConstants.CACHE_SHOP_TYPE_KEY)).thenReturn(null, null, "");
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(shopTypeMapper.selectList(any())).thenReturn(Collections.emptyList());

        Result first = shopTypeService.queryList();
        assertFalse(first.getSuccess());

        ArgumentCaptor<Long> ttlCaptor = ArgumentCaptor.forClass(Long.class);
        verify(valueOperations).set(eq(RedisConstants.CACHE_SHOP_TYPE_KEY), eq(""), ttlCaptor.capture(), eq(TimeUnit.SECONDS));
        long nullTtl = ttlCaptor.getValue();
        long minNullTtl = TimeUnit.MINUTES.toSeconds(RedisConstants.CACHE_NULL_TTL);
        assertTrue(nullTtl >= minNullTtl && nullTtl <= minNullTtl + RedisConstants.CACHE_NULL_JITTER_MAX_SECONDS);
        verify(lock).unlock();

        Result second = shopTypeService.queryList();
        assertFalse(second.getSuccess());
        verify(shopTypeMapper, times(1)).selectList(any());
    }

    @Test
    void queryListRestoresInterruptStatusWhenLockWaitInterrupted() throws Exception {
        when(valueOperations.get(RedisConstants.CACHE_SHOP_TYPE_KEY)).thenReturn(null, null);
        when(lock.tryLock(anyLong(), eq(TimeUnit.MILLISECONDS))).thenThrow(new InterruptedException("interrupted"));

        try {
            Result result = shopTypeService.queryList();
            assertFalse(result.getSuccess());
            assertTrue(Thread.currentThread().isInterrupted());
            verify(lock, never()).unlock();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void updateShopTypeEvictsCacheAfterCommitAndSwallowsRedisException() {
        ShopType type = buildType(1L, "美食-更新", 1);
        when(shopTypeMapper.updateById(type)).thenReturn(1);
        doThrow(new RuntimeException("Redis down"))
                .when(stringRedisTemplate).delete(RedisConstants.CACHE_SHOP_TYPE_KEY);

        TransactionSynchronizationManager.initSynchronization();
        Result result = shopTypeService.updateShopType(type);

        assertTrue(result.getSuccess());
        // 事务提交前不删缓存
        verify(stringRedisTemplate, never()).delete(RedisConstants.CACHE_SHOP_TYPE_KEY);

        // 触发 afterCommit 后删缓存，且 Redis 异常被吞并告警不影响结果
        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        verify(stringRedisTemplate).delete(RedisConstants.CACHE_SHOP_TYPE_KEY);
    }

    private ShopType buildType(Long id, String name, Integer sort) {
        ShopType type = new ShopType();
        type.setId(id);
        type.setName(name);
        type.setSort(sort);
        return type;
    }
}
