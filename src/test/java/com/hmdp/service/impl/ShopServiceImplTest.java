package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.ShopBloomFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByTypeFourArgDelegatesToDefaultGeoSearch() {
        GeoResults<RedisGeoCommands.GeoLocation<String>> geoResults = new GeoResults<>(Arrays.asList(
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>("2", new Point(120.15, 30.33)), new Distance(120.5D)),
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>("1", new Point(120.16, 30.33)), new Distance(350.0D))
        ));
        when(geoOperations.search(
                eq(RedisConstants.SHOP_GEO_KEY + 1),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        )).thenReturn(geoResults);

        Shop shop2 = buildShop(2L, 1L, 120.15, 30.33, "近店");
        Shop shop1 = buildShop(1L, 1L, 120.16, 30.33, "远店");
        when(shopMapper.selectList(any(QueryWrapper.class))).thenReturn(Arrays.asList(shop2, shop1));

        Result result = shopService.queryShopByType(1, 1, 120.149993, 30.334229);

        assertTrue(result.getSuccess());
        List<Shop> shops = (List<Shop>) result.getData();
        assertEquals(2, shops.size());
        assertEquals(2L, shops.get(0).getId());
        assertEquals(120.5D, shops.get(0).getDistance(), 0.001D);
        assertEquals(1L, shops.get(1).getId());
        assertEquals(350.0D, shops.get(1).getDistance(), 0.001D);

        ArgumentCaptor<Distance> distanceCaptor = ArgumentCaptor.forClass(Distance.class);
        verify(geoOperations).search(
                eq(RedisConstants.SHOP_GEO_KEY + 1),
                any(GeoReference.class),
                distanceCaptor.capture(),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        );
        assertEquals(5000.0D, distanceCaptor.getValue().getValue(), 0.001D);
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByTypeSortByCommentsOrdersAndBackfillsHaversineDistance() {
        Shop samePos = buildShop(1L, 1L, 120.149993, 30.334229, "高人气近店");
        Shop nearby = buildShop(2L, 1L, 120.159993, 30.334229, "高人气邻店");
        Page<Shop> mockPage = new Page<>(1, 5);
        mockPage.setRecords(Arrays.asList(samePos, nearby));
        when(shopMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(mockPage);

        Result result = shopService.queryShopByType(1, 1, 120.149993, 30.334229, "comments", null);

        assertTrue(result.getSuccess());
        List<Shop> shops = (List<Shop>) result.getData();
        assertEquals(2, shops.size());
        assertNotNull(shops.get(0).getDistance());
        assertEquals(0.0D, shops.get(0).getDistance(), 0.001D);
        assertNotNull(shops.get(1).getDistance());
        assertTrue(shops.get(1).getDistance() > 900.0D && shops.get(1).getDistance() < 1050.0D);

        ArgumentCaptor<QueryWrapper<Shop>> wrapperCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(shopMapper).selectPage(any(Page.class), wrapperCaptor.capture());
        String sqlSegment = wrapperCaptor.getValue().getSqlSegment();
        assertTrue(sqlSegment.contains("comments DESC"));
        assertTrue(sqlSegment.contains("id ASC"));
        verify(geoOperations, never()).search(
                anyString(),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByTypeSortByScoreOrdersWithoutGeoWhenCoordMissing() {
        Shop topRated = buildShop(5L, 1L, 120.15, 30.33, "高分店");
        Page<Shop> mockPage = new Page<>(2, 5);
        mockPage.setRecords(Collections.singletonList(topRated));
        when(shopMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(mockPage);

        Result result = shopService.queryShopByType(1, 2, null, null, "score", null);

        assertTrue(result.getSuccess());
        List<Shop> shops = (List<Shop>) result.getData();
        assertEquals(1, shops.size());
        assertNull(shops.get(0).getDistance());

        ArgumentCaptor<Page<Shop>> pageCaptor = ArgumentCaptor.forClass(Page.class);
        ArgumentCaptor<QueryWrapper<Shop>> wrapperCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(shopMapper).selectPage(pageCaptor.capture(), wrapperCaptor.capture());
        assertEquals(2L, pageCaptor.getValue().getCurrent());
        assertEquals(5L, pageCaptor.getValue().getSize());
        String sqlSegment = wrapperCaptor.getValue().getSqlSegment();
        assertTrue(sqlSegment.contains("score DESC"));
        assertTrue(sqlSegment.contains("id ASC"));
        verify(geoOperations, never()).search(
                anyString(),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByTypeRejectsInvalidSortByToPreventSqlInjection() {
        Result injection = shopService.queryShopByType(1, 1, 120.15, 30.33, "score; DROP TABLE tb_shop--", null);
        Result unknown = shopService.queryShopByType(1, 1, 120.15, 30.33, "avg_price", null);

        assertFalse(injection.getSuccess());
        assertEquals("不支持的排序方式", injection.getErrorMsg());
        assertFalse(unknown.getSuccess());
        assertEquals("不支持的排序方式", unknown.getErrorMsg());

        verify(shopMapper, never()).selectPage(any(Page.class), any(QueryWrapper.class));
        verify(geoOperations, never()).search(
                anyString(),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByTypeNormalizesNonPositiveCurrentAndGuardsDeepGeoPage() {
        GeoResults<RedisGeoCommands.GeoLocation<String>> geoResults = new GeoResults<>(Collections.singletonList(
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>("1", new Point(120.15, 30.33)), new Distance(88.0D))
        ));
        when(geoOperations.search(
                eq(RedisConstants.SHOP_GEO_KEY + 1),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        )).thenReturn(geoResults);
        when(shopMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(Collections.singletonList(buildShop(1L, 1L, 120.15, 30.33, "首店")));

        // current <= 0 应归一化为第 1 页
        Result zeroPage = shopService.queryShopByType(1, 0, 120.15, 30.33, "", null);
        assertTrue(zeroPage.getSuccess());
        assertEquals(1, ((List<Shop>) zeroPage.getData()).size());

        // current > MAX_GEO_PAGE (20) 应直接返回空列表且不再触发 Redis GEO 查询
        Result deepPage = shopService.queryShopByType(1, 21, 120.15, 30.33, "", null);
        assertTrue(deepPage.getSuccess());
        assertTrue(((List<Shop>) deepPage.getData()).isEmpty());

        verify(geoOperations, times(1)).search(
                eq(RedisConstants.SHOP_GEO_KEY + 1),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByTypeValidatesAndClampsCustomDistance() {
        when(geoOperations.search(
                eq(RedisConstants.SHOP_GEO_KEY + 1),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        )).thenReturn(new GeoResults<>(Collections.emptyList()));

        // 非法 <= 0 半径直接拦截
        Result zeroRadius = shopService.queryShopByType(1, 1, 120.15, 30.33, "", 0.0D);
        Result negativeRadius = shopService.queryShopByType(1, 1, 120.15, 30.33, "", -500.0D);
        assertFalse(zeroRadius.getSuccess());
        assertEquals("搜索半径必须大于0", zeroRadius.getErrorMsg());
        assertFalse(negativeRadius.getSuccess());
        assertEquals("搜索半径必须大于0", negativeRadius.getErrorMsg());

        // 合法自定义半径原样透传，超出上限 20000 收敛至 20000
        assertTrue(shopService.queryShopByType(1, 1, 120.15, 30.33, "", 8000.0D).getSuccess());
        assertTrue(shopService.queryShopByType(1, 1, 120.15, 30.33, "", 50000.0D).getSuccess());

        ArgumentCaptor<Distance> distanceCaptor = ArgumentCaptor.forClass(Distance.class);
        verify(geoOperations, times(2)).search(
                eq(RedisConstants.SHOP_GEO_KEY + 1),
                any(GeoReference.class),
                distanceCaptor.capture(),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        );
        List<Distance> captured = distanceCaptor.getAllValues();
        assertEquals(8000.0D, captured.get(0).getValue(), 0.001D);
        assertEquals(20000.0D, captured.get(1).getValue(), 0.001D);
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByTypeFallsBackToDbWhenCoordinateInvalid() {
        Page<Shop> mockPage = new Page<>(1, 5);
        mockPage.setRecords(Collections.singletonList(buildShop(9L, 1L, 120.15, 30.33, "降级店")));
        when(shopMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(mockPage);

        Result result = shopService.queryShopByType(1, 1, 200.0D, 30.0D, "", null);

        assertTrue(result.getSuccess());
        assertEquals(1, ((List<Shop>) result.getData()).size());
        verify(shopMapper).selectPage(any(Page.class), any(QueryWrapper.class));
        verify(geoOperations, never()).search(
                anyString(),
                any(GeoReference.class),
                any(Distance.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByNameNormalizesCurrentAndTrimsKeyword() {
        Page<Shop> mockPage = new Page<>(1, 10);
        mockPage.setRecords(Collections.singletonList(buildShop(3L, 1L, 120.15, 30.33, "老字号茶餐厅")));
        when(shopMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(mockPage);

        Result result = shopService.queryShopByName("  茶餐厅  ", 0);

        assertTrue(result.getSuccess());
        assertEquals(1, ((List<Shop>) result.getData()).size());

        ArgumentCaptor<Page<Shop>> pageCaptor = ArgumentCaptor.forClass(Page.class);
        ArgumentCaptor<QueryWrapper<Shop>> wrapperCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(shopMapper).selectPage(pageCaptor.capture(), wrapperCaptor.capture());
        assertEquals(1L, pageCaptor.getValue().getCurrent());
        assertEquals(10L, pageCaptor.getValue().getSize());
        String sqlSegment = wrapperCaptor.getValue().getSqlSegment();
        assertTrue(sqlSegment.contains("name LIKE"));
        assertTrue(sqlSegment.contains("id ASC"));
        assertTrue(wrapperCaptor.getValue().getParamNameValuePairs().containsValue("%茶餐厅%"));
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
