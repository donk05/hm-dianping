package com.hmdp.service.impl;

import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.ShopBloomFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopServiceImplTest {

    private ShopMapper shopMapper;
    private StringRedisTemplate stringRedisTemplate;
    private GeoOperations<String, String> geoOperations;
    private CacheClient cacheClient;
    private ShopBloomFilter shopBloomFilter;
    private ShopServiceImpl shopService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        shopMapper = mock(ShopMapper.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        geoOperations = mock(GeoOperations.class);
        cacheClient = mock(CacheClient.class);
        shopBloomFilter = mock(ShopBloomFilter.class);

        when(stringRedisTemplate.opsForGeo()).thenReturn(geoOperations);

        shopService = new ShopServiceImpl();
        ReflectionTestUtils.setField(shopService, "baseMapper", shopMapper);
        ReflectionTestUtils.setField(shopService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(shopService, "cacheClient", cacheClient);
        ReflectionTestUtils.setField(shopService, "shopBloomFilter", shopBloomFilter);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void queryByIdDelegatesToCacheClientAndHandlesMissingShop() {
        Shop shop = buildShop(1L, 1L, 120.149993, 30.334229, "茶餐厅");
        when(cacheClient.queryWithLogicalExpire(
                eq(RedisConstants.CACHE_SHOP_KEY),
                eq(RedisConstants.LOCK_SHOP_KEY),
                eq(1L),
                eq(Shop.class),
                any(),
                any(),
                eq(RedisConstants.CACHE_SHOP_TTL),
                eq(TimeUnit.MINUTES)
        )).thenReturn(shop);

        Result found = shopService.queryById(1L);
        assertTrue(found.getSuccess());
        assertEquals(shop, found.getData());

        Result missing = shopService.queryById(2L);
        assertFalse(missing.getSuccess());
        assertEquals("店铺不存在", missing.getErrorMsg());
    }

    @Test
    void saveShopSyncsBloomFilterAndGeoOnlyAfterCommit() {
        Shop shop = buildShop(null, 2L, 120.15, 30.28, "新开火锅店");
        doAnswer(inv -> {
            Shop arg = inv.getArgument(0);
            arg.setId(100L);
            return 1;
        }).when(shopMapper).insert(any(Shop.class));

        TransactionSynchronizationManager.initSynchronization();
        Result result = shopService.saveShop(shop);

        assertTrue(result.getSuccess());
        assertEquals(100L, result.getData());
        // 提交前绝不能提前同步外部状态
        verify(shopBloomFilter, never()).add(anyLong());
        verify(geoOperations, never()).add(anyString(), any(Point.class), anyString());

        triggerAfterCommit();

        verify(shopBloomFilter).add(100L);
        verify(stringRedisTemplate).delete(RedisConstants.CACHE_SHOP_KEY + 100L);
        verify(geoOperations).add(RedisConstants.SHOP_GEO_KEY + 2L, new Point(120.15, 30.28), "100");
    }

    @Test
    void updateRemovesOldGeoAndAddsNewGeoWhenTypeIdChanges() {
        Shop oldShop = buildShop(10L, 1L, 120.15, 30.28, "老店");
        Shop patch = buildShop(10L, 2L, 120.15, 30.28, "换分类店");
        Shop updatedShop = buildShop(10L, 2L, 120.15, 30.28, "换分类店");

        when(shopMapper.selectById(10L)).thenReturn(oldShop, updatedShop);
        when(shopMapper.updateById(patch)).thenReturn(1);

        TransactionSynchronizationManager.initSynchronization();
        Result result = shopService.update(patch);

        assertTrue(result.getSuccess());
        verify(geoOperations, never()).remove(anyString(), any());
        verify(geoOperations, never()).add(anyString(), any(Point.class), anyString());

        triggerAfterCommit();

        verify(cacheClient).setWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY + 10L,
                updatedShop,
                RedisConstants.CACHE_SHOP_TTL,
                TimeUnit.MINUTES
        );
        verify(shopBloomFilter).add(10L);
        verify(geoOperations).remove(RedisConstants.SHOP_GEO_KEY + 1L, "10");
        verify(geoOperations).add(RedisConstants.SHOP_GEO_KEY + 2L, new Point(120.15, 30.28), "10");
    }

    @Test
    void updateOverwritesGeoWithoutRemoveWhenOnlyCoordinatesChange() {
        Shop oldShop = buildShop(11L, 3L, 120.10, 30.20, "坐标店");
        Shop patch = buildShop(11L, 3L, 120.25, 30.35, "坐标店");
        Shop updatedShop = buildShop(11L, 3L, 120.25, 30.35, "坐标店");

        when(shopMapper.selectById(11L)).thenReturn(oldShop, updatedShop);
        when(shopMapper.updateById(patch)).thenReturn(1);

        TransactionSynchronizationManager.initSynchronization();
        Result result = shopService.update(patch);
        assertTrue(result.getSuccess());

        triggerAfterCommit();

        verify(cacheClient).setWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY + 11L,
                updatedShop,
                RedisConstants.CACHE_SHOP_TTL,
                TimeUnit.MINUTES
        );
        verify(geoOperations, never()).remove(anyString(), any());
        verify(geoOperations).add(RedisConstants.SHOP_GEO_KEY + 3L, new Point(120.25, 30.35), "11");
    }

    @Test
    void updateSkipsGeoWhenTypeAndCoordinatesUnchanged() {
        Shop oldShop = buildShop(12L, 3L, 120.10, 30.20, "旧名称");
        Shop patch = new Shop().setId(12L).setName("新名称");
        Shop updatedShop = buildShop(12L, 3L, 120.10, 30.20, "新名称");

        when(shopMapper.selectById(12L)).thenReturn(oldShop, updatedShop);
        when(shopMapper.updateById(patch)).thenReturn(1);

        TransactionSynchronizationManager.initSynchronization();
        Result result = shopService.update(patch);
        assertTrue(result.getSuccess());

        triggerAfterCommit();

        verify(cacheClient).setWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY + 12L,
                updatedShop,
                RedisConstants.CACHE_SHOP_TTL,
                TimeUnit.MINUTES
        );
        verify(geoOperations, never()).remove(anyString(), any());
        verify(geoOperations, never()).add(anyString(), any(Point.class), anyString());
    }

    @Test
    void afterCommitSwallowsRedisAndGeoExceptionsWithoutBreakingTransactionResult() {
        Shop oldShop = buildShop(13L, 1L, 120.10, 30.20, "容错店");
        Shop patch = buildShop(13L, 2L, 120.20, 30.30, "容错店-新");
        Shop updatedShop = buildShop(13L, 2L, 120.20, 30.30, "容错店-新");

        when(shopMapper.selectById(13L)).thenReturn(oldShop, updatedShop);
        when(shopMapper.updateById(patch)).thenReturn(1);
        doThrow(new RuntimeException("Redis cache fail"))
                .when(cacheClient).setWithLogicalExpire(anyString(), any(), anyLong(), any());
        doThrow(new RuntimeException("Bloom fail")).when(shopBloomFilter).add(13L);
        doThrow(new RuntimeException("GEO remove fail")).when(geoOperations).remove(anyString(), any());
        doThrow(new RuntimeException("GEO add fail")).when(geoOperations).add(anyString(), any(Point.class), anyString());

        TransactionSynchronizationManager.initSynchronization();
        Result result = shopService.update(patch);
        assertTrue(result.getSuccess());

        // 触发 afterCommit：所有外部异常均应被捕获并告警，不向外抛出
        triggerAfterCommit();

        verify(geoOperations).remove(RedisConstants.SHOP_GEO_KEY + 1L, "13");
        verify(geoOperations).add(RedisConstants.SHOP_GEO_KEY + 2L, new Point(120.20, 30.30), "13");
    }

    private void triggerAfterCommit() {
        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
    }

    private Shop buildShop(Long id, Long typeId, Double x, Double y, String name) {
        Shop shop = new Shop();
        shop.setId(id);
        shop.setTypeId(typeId);
        shop.setX(x);
        shop.setY(y);
        shop.setName(name);
        return shop;
    }
}
