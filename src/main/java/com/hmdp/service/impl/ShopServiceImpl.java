package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.ShopBloomFilter;
import com.hmdp.utils.SystemConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    private static final double MIN_LONGITUDE = -180.0D;
    private static final double MAX_LONGITUDE = 180.0D;
    private static final double MIN_LATITUDE = -85.05112878D;
    private static final double MAX_LATITUDE = 85.05112878D;
    private static final double DEFAULT_GEO_DISTANCE_METERS = 5000.0D;
    private static final double MAX_GEO_DISTANCE_METERS = 20000.0D;
    private static final int MAX_GEO_PAGE = 20;
    private static final String SORT_BY_COMMENTS = "comments";
    private static final String SORT_BY_SCORE = "score";
    private static final double EARTH_RADIUS_METERS = 6372797.560856D;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CacheClient cacheClient;

    @Resource
    private ShopBloomFilter shopBloomFilter;

    @Override
    public Result queryById(Long id) {
        Shop shop = cacheClient.queryWithLogicalExpire(
                RedisConstants.CACHE_SHOP_KEY,
                RedisConstants.LOCK_SHOP_KEY,
                id,
                Shop.class,
                this::getById,
                shopBloomFilter::mightContain,
                RedisConstants.CACHE_SHOP_TTL,
                TimeUnit.MINUTES
        );
        if (shop == null) {
            return Result.fail("店铺不存在");
        }
        return Result.ok(shop);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result saveShop(Shop shop) {
        if (shop == null) {
            return Result.fail("店铺信息不能为空");
        }
        boolean saved = save(shop);
        if (!saved || shop.getId() == null) {
            return Result.fail("新增店铺失败");
        }
        Long shopId = shop.getId();
        Long typeId = shop.getTypeId();
        Double x = shop.getX();
        Double y = shop.getY();

        runAfterCommit(() -> {
            addToBloomFilterSafely(shopId);
            deleteShopCacheSafely(shopId);
            if (typeId != null && isValidCoordinate(x, y)) {
                addShopGeoSafely(shopId, typeId, x, y);
            }
        });
        return Result.ok(shopId);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Result update(Shop shop) {
        if (shop == null || shop.getId() == null) {
            return Result.fail("店铺id不能为空");
        }
        Long id = shop.getId();
        Shop oldShop = getById(id);
        if (oldShop == null) {
            return Result.fail("店铺不存在");
        }

        boolean updatedFlag = updateById(shop);
        if (!updatedFlag) {
            return Result.fail("更新店铺失败");
        }
        Shop updated = getById(id);

        runAfterCommit(() -> {
            if (updated != null) {
                refreshShopCacheSafely(updated);
                addToBloomFilterSafely(id);
                syncGeoAfterUpdate(oldShop, updated);
            }
        });
        return Result.ok();
    }

    @Override
    public Result queryShopByType(Integer typeId, Integer current, Double x, Double y) {
        return queryShopByType(typeId, current, x, y, null, null);
    }

    @Override
    public Result queryShopByType(Integer typeId, Integer current, Double x, Double y, String sortBy, Double distance) {
        if (typeId == null) {
            return Result.fail("商铺类型不能为空");
        }
        int safeCurrent = normalizeCurrent(current);
        String normalizedSortBy = StrUtil.trimToEmpty(sortBy);
        if (StrUtil.isNotEmpty(normalizedSortBy)
                && !SORT_BY_COMMENTS.equals(normalizedSortBy)
                && !SORT_BY_SCORE.equals(normalizedSortBy)) {
            return Result.fail("不支持的排序方式");
        }
        boolean validCoord = isValidCoordinate(x, y);

        // 1. 人气 / 评分多维排序分支（严格白名单硬编码列名，杜绝 SQL 注入）
        if (SORT_BY_COMMENTS.equals(normalizedSortBy) || SORT_BY_SCORE.equals(normalizedSortBy)) {
            QueryWrapper<Shop> wrapper = new QueryWrapper<Shop>().eq("type_id", typeId);
            if (SORT_BY_COMMENTS.equals(normalizedSortBy)) {
                wrapper.orderByDesc("comments").orderByAsc("id");
            } else {
                wrapper.orderByDesc("score").orderByAsc("id");
            }
            Page<Shop> page = page(new Page<>(safeCurrent, SystemConstants.DEFAULT_PAGE_SIZE), wrapper);
            List<Shop> records = page == null || page.getRecords() == null
                    ? Collections.emptyList()
                    : page.getRecords();
            if (validCoord) {
                for (Shop shop : records) {
                    if (shop != null && isValidCoordinate(shop.getX(), shop.getY())) {
                        shop.setDistance(calculateHaversineDistance(x, y, shop.getX(), shop.getY()));
                    }
                }
            }
            return Result.ok(records);
        }

        // 2. 无合法坐标时走数据库默认分页
        if (!validCoord) {
            QueryWrapper<Shop> wrapper = new QueryWrapper<Shop>()
                    .eq("type_id", typeId)
                    .orderByAsc("id");
            Page<Shop> page = page(new Page<>(safeCurrent, SystemConstants.DEFAULT_PAGE_SIZE), wrapper);
            List<Shop> records = page == null || page.getRecords() == null
                    ? Collections.emptyList()
                    : page.getRecords();
            return Result.ok(records);
        }

        // 3. 校验并收敛 GEO 搜索半径，限制最大深度分页防止 limit(end) 内存放大
        double searchRadius = DEFAULT_GEO_DISTANCE_METERS;
        if (distance != null) {
            if (Double.isNaN(distance) || Double.isInfinite(distance) || distance <= 0.0D) {
                return Result.fail("搜索半径必须大于0");
            }
            searchRadius = Math.min(distance, MAX_GEO_DISTANCE_METERS);
        }
        if (safeCurrent > MAX_GEO_PAGE) {
            return Result.ok(Collections.emptyList());
        }

        int from = (safeCurrent - 1) * SystemConstants.DEFAULT_PAGE_SIZE;
        int end = safeCurrent * SystemConstants.DEFAULT_PAGE_SIZE;
        String key = RedisConstants.SHOP_GEO_KEY + typeId;
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo()
                .search(
                        key,
                        GeoReference.fromCoordinate(x, y),
                        new Distance(searchRadius),
                        RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(end)
                );
        if (results == null) {
            return Result.ok(Collections.emptyList());
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();
        if (list == null || list.size() <= from) {
            return Result.ok(Collections.emptyList());
        }
        List<Long> ids = new ArrayList<>(list.size() - from);
        Map<String, Distance> distanceMap = new HashMap<>(list.size() - from);
        list.stream().skip(from).forEach(result -> {
            String shopId = result.getContent().getName();
            ids.add(Long.valueOf(shopId));
            distanceMap.put(shopId, result.getDistance());
        });
        if (ids.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        String idsStr = StrUtil.join(",", ids);
        QueryWrapper<Shop> wrapper = new QueryWrapper<Shop>()
                .in("id", ids)
                .last("ORDER BY FIELD(id," + idsStr + ")");
        List<Shop> shops = list(wrapper);
        if (shops == null || shops.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        for (Shop shop : shops) {
            Distance shopDistance = distanceMap.get(shop.getId().toString());
            if (shopDistance != null) {
                shop.setDistance(shopDistance.getValue());
            }
        }
        return Result.ok(shops);
    }

    @Override
    public Result queryShopByName(String name, Integer current) {
        int safeCurrent = normalizeCurrent(current);
        String keyword = StrUtil.trimToNull(name);
        QueryWrapper<Shop> wrapper = new QueryWrapper<>();
        if (keyword != null) {
            wrapper.like("name", keyword);
        }
        wrapper.orderByAsc("id");
        Page<Shop> page = page(new Page<>(safeCurrent, SystemConstants.MAX_PAGE_SIZE), wrapper);
        List<Shop> records = page == null || page.getRecords() == null
                ? Collections.emptyList()
                : page.getRecords();
        return Result.ok(records);
    }

    private void syncGeoAfterUpdate(Shop oldShop, Shop updated) {
        Long shopId = updated.getId();
        Long oldTypeId = oldShop.getTypeId();
        Long newTypeId = updated.getTypeId();
        Double oldX = oldShop.getX();
        Double oldY = oldShop.getY();
        Double newX = updated.getX();
        Double newY = updated.getY();

        boolean typeChanged = !Objects.equals(oldTypeId, newTypeId);
        boolean coordChanged = !Objects.equals(oldX, newX) || !Objects.equals(oldY, newY);
        if (!typeChanged && !coordChanged) {
            return;
        }

        if (typeChanged) {
            if (oldTypeId != null) {
                removeShopGeoSafely(shopId, oldTypeId);
            }
            if (newTypeId != null && isValidCoordinate(newX, newY)) {
                addShopGeoSafely(shopId, newTypeId, newX, newY);
            }
            return;
        }

        if (newTypeId == null) {
            return;
        }
        if (isValidCoordinate(newX, newY)) {
            addShopGeoSafely(shopId, newTypeId, newX, newY);
        } else {
            removeShopGeoSafely(shopId, newTypeId);
        }
    }

    private void refreshShopCacheSafely(Shop shop) {
        String key = RedisConstants.CACHE_SHOP_KEY + shop.getId();
        try {
            cacheClient.setWithLogicalExpire(key, shop, RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
        } catch (Exception e) {
            log.warn("事务提交后刷新商户缓存失败, shopId={}, key={}", shop.getId(), key, e);
        }
    }

    private void deleteShopCacheSafely(Long shopId) {
        String key = RedisConstants.CACHE_SHOP_KEY + shopId;
        try {
            stringRedisTemplate.delete(key);
        } catch (Exception e) {
            log.warn("事务提交后清理商户潜在空值缓存失败, shopId={}, key={}", shopId, key, e);
        }
    }

    private void addToBloomFilterSafely(Long shopId) {
        try {
            shopBloomFilter.add(shopId);
        } catch (Exception e) {
            log.warn("事务提交后同步商户布隆过滤器失败, shopId={}", shopId, e);
        }
    }

    private void addShopGeoSafely(Long shopId, Long typeId, Double x, Double y) {
        String key = RedisConstants.SHOP_GEO_KEY + typeId;
        try {
            stringRedisTemplate.opsForGeo().add(key, new Point(x, y), shopId.toString());
        } catch (Exception e) {
            log.warn("事务提交后写入商户 GEO 索引失败, shopId={}, typeId={}, x={}, y={}, key={}",
                    shopId, typeId, x, y, key, e);
        }
    }

    private void removeShopGeoSafely(Long shopId, Long typeId) {
        String key = RedisConstants.SHOP_GEO_KEY + typeId;
        try {
            stringRedisTemplate.opsForGeo().remove(key, shopId.toString());
        } catch (Exception e) {
            log.warn("事务提交后移除商户旧 GEO 索引失败, shopId={}, typeId={}, key={}",
                    shopId, typeId, key, e);
        }
    }

    private int normalizeCurrent(Integer current) {
        return current == null || current < 1 ? 1 : current;
    }

    private double calculateHaversineDistance(double lon1, double lat1, double lon2, double lat2) {
        double latRad1 = Math.toRadians(lat1);
        double latRad2 = Math.toRadians(lat2);
        double deltaLat = Math.toRadians(lat2 - lat1);
        double deltaLon = Math.toRadians(lon2 - lon1);
        double sinHalfLat = Math.sin(deltaLat / 2.0D);
        double sinHalfLon = Math.sin(deltaLon / 2.0D);
        double a = sinHalfLat * sinHalfLat
                + Math.cos(latRad1) * Math.cos(latRad2) * sinHalfLon * sinHalfLon;
        double c = 2.0D * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0D, 1.0D - a)));
        return EARTH_RADIUS_METERS * c;
    }

    private boolean isValidCoordinate(Double x, Double y) {
        if (x == null || y == null || Double.isNaN(x) || Double.isInfinite(x)
                || Double.isNaN(y) || Double.isInfinite(y)) {
            return false;
        }
        return x >= MIN_LONGITUDE && x <= MAX_LONGITUDE && y >= MIN_LATITUDE && y <= MAX_LATITUDE;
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
