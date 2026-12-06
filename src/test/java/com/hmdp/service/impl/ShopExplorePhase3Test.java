package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.FavoriteMapper;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.ShopBloomFilter;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.HyperLogLogOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.BoundingBox;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShopExplorePhase3Test {

    private ShopMapper shopMapper;
    private FavoriteMapper favoriteMapper;
    private StringRedisTemplate stringRedisTemplate;
    private GeoOperations<String, String> geoOperations;
    private HyperLogLogOperations<String, String> hllOperations;
    private CacheClient cacheClient;
    private ShopBloomFilter shopBloomFilter;
    private ShopServiceImpl shopService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        shopMapper = mock(ShopMapper.class);
        favoriteMapper = mock(FavoriteMapper.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        geoOperations = mock(GeoOperations.class);
        hllOperations = mock(HyperLogLogOperations.class);
        cacheClient = mock(CacheClient.class);
        shopBloomFilter = mock(ShopBloomFilter.class);

        when(stringRedisTemplate.opsForGeo()).thenReturn(geoOperations);
        when(stringRedisTemplate.opsForHyperLogLog()).thenReturn(hllOperations);

        shopService = new ShopServiceImpl();
        ReflectionTestUtils.setField(shopService, "baseMapper", shopMapper);
        ReflectionTestUtils.setField(shopService, "favoriteMapper", favoriteMapper);
        ReflectionTestUtils.setField(shopService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(shopService, "cacheClient", cacheClient);
        ReflectionTestUtils.setField(shopService, "shopBloomFilter", shopBloomFilter);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopByType_supportsAllTypesAndPriceRange() {
        Result invalidPrice = shopService.queryShopByType(0, 1, null, null, "score", null, 200L, 100L);
        assertFalse(invalidPrice.getSuccess());
        assertEquals("最低价格不能高于最高价格", invalidPrice.getErrorMsg());

        Shop coffee = new Shop().setId(1L).setName("手冲咖啡").setTypeId(1L).setAvgPrice(68L).setX(120.15).setY(30.27);
        Page<Shop> page = new Page<>(1, 5);
        page.setRecords(Collections.singletonList(coffee));
        when(shopMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(page);

        Result res = shopService.queryShopByType(0, 1, 120.155, 30.274, "score", null, 50L, 100L);
        assertTrue(res.getSuccess());
        List<Shop> list = (List<Shop>) res.getData();
        assertEquals(1, list.size());
        assertNotNull(list.get(0).getDistance());

        ArgumentCaptor<QueryWrapper<Shop>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(shopMapper).selectPage(any(Page.class), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertFalse(sql.contains("type_id"));
        assertTrue(sql.contains("avg_price >="));
        assertTrue(sql.contains("avg_price <="));
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryShopWithin_degradesFromGeoSearchByBoxToGeoRadiusAndFiltersBounds() {
        when(geoOperations.search(
                eq(RedisConstants.SHOP_GEO_ALL_KEY),
                any(GeoReference.class),
                any(BoundingBox.class),
                any(RedisGeoCommands.GeoSearchCommandArgs.class)
        )).thenThrow(new RuntimeException("ERR unknown command 'GEOSEARCH'"));

        GeoResults<RedisGeoCommands.GeoLocation<String>> radiusResults = new GeoResults<>(Arrays.asList(
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>("1", new Point(120.14, 30.26)), new Distance(200.0D)),
                new GeoResult<>(new RedisGeoCommands.GeoLocation<>("2", new Point(120.16, 30.28)), new Distance(450.0D))
        ));
        when(geoOperations.radius(
                eq(RedisConstants.SHOP_GEO_ALL_KEY),
                any(Circle.class),
                any(RedisGeoCommands.GeoRadiusCommandArgs.class)
        )).thenReturn(radiusResults);

        Shop s1 = new Shop().setId(1L).setName("西湖小馆").setX(120.14).setY(30.26).setAvgPrice(85L);
        when(shopMapper.selectList(any(QueryWrapper.class))).thenReturn(Collections.singletonList(s1));

        Result res = shopService.queryShopWithin(120.10, 120.20, 30.22, 30.30, 0, 50L, 150L, null, 20);
        assertTrue(res.getSuccess());
        List<Shop> shops = (List<Shop>) res.getData();
        assertEquals(1, shops.size());
        assertEquals(200.0D, shops.get(0).getDistance(), 0.01D);

        verify(geoOperations).radius(eq(RedisConstants.SHOP_GEO_ALL_KEY), any(Circle.class), any());
        ArgumentCaptor<QueryWrapper<Shop>> wrapperCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(shopMapper).selectList(wrapperCaptor.capture());
        String sql = wrapperCaptor.getValue().getSqlSegment();
        assertTrue(sql.contains("x BETWEEN"));
        assertTrue(sql.contains("y BETWEEN"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryById_recordsShopHyperLogLogUvAndFavoriteState() {
        UserDTO user = new UserDTO();
        user.setId(8L);
        UserHolder.saveUser(user);

        Shop shop = new Shop().setId(5L).setName("湖畔咖啡");
        when(cacheClient.queryWithLogicalExpire(
                eq(RedisConstants.CACHE_SHOP_KEY),
                eq(RedisConstants.LOCK_SHOP_KEY),
                eq(5L),
                eq(Shop.class),
                any(),
                any(),
                eq(RedisConstants.CACHE_SHOP_TTL),
                eq(TimeUnit.MINUTES)
        )).thenReturn(shop);
        when(hllOperations.size(RedisConstants.UV_SHOP_KEY + 5L)).thenReturn(42L);
        when(favoriteMapper.selectCount(any(QueryWrapper.class))).thenReturn(1);

        Result res = shopService.queryById(5L, "127.0.0.1");
        assertTrue(res.getSuccess());
        Shop data = (Shop) res.getData();
        assertEquals(42L, data.getViewCount());
        assertTrue(Boolean.TRUE.equals(data.getIsFavorite()));
        verify(hllOperations).add(RedisConstants.UV_SHOP_KEY + 5L, "u:8");
    }
}
