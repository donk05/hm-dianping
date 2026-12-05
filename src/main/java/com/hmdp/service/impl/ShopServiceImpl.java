package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Favorite;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.FavoriteMapper;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.ShopBloomFilter;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.HyperLogLogOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.BoundingBox;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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
    private static final double MAX_WITHIN_BOX_METERS = 100000.0D;
    private static final int MAX_GEO_PAGE = 20;
    private static final int DEFAULT_WITHIN_LIMIT = 30;
    private static final int MAX_WITHIN_LIMIT = 50;
    private static final int GEO_CANDIDATE_CAP = 200;
    private static final String SORT_BY_COMMENTS = "comments";
    private static final String SORT_BY_SCORE = "score";
    private static final double EARTH_RADIUS_METERS = 6372797.560856D;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private CacheClient cacheClient;

    @Resource
    private ShopBloomFilter shopBloomFilter;

    @Resource
    private FavoriteMapper favoriteMapper;

    @Override
    public Result queryById(Long id) {
        return queryById(id, null);
    }

    @Override
    public Result queryById(Long id, String clientFingerprint) {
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
        Long uv = recordAndCountShopUvSafely(id, clientFingerprint);
        if (uv != null) {
            shop.setViewCount(uv);
        }
        fillShopFavoriteStateSafely(shop);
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
            if (isValidCoordinate(x, y)) {
                if (typeId != null) {
                    addShopGeoSafely(shopId, typeId, x, y);
                }
                addShopAllGeoSafely(shopId, x, y);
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
        return queryShopByType(typeId, current, x, y, null, null, null, null);
    }

    @Override
    public Result queryShopByType(Integer typeId, Integer current, Double x, Double y, String sortBy, Double distance) {
        return queryShopByType(typeId, current, x, y, sortBy, distance, null, null);
    }

    @Override
    public Result queryShopByType(Integer typeId, Integer current, Double x, Double y,
                                  String sortBy, Double distance, Long minPrice, Long maxPrice) {
        String priceErr = validatePriceRange(minPrice, maxPrice);
        if (priceErr != null) {
            return Result.fail(priceErr);
        }
        int safeCurrent = normalizeCurrent(current);
        String normalizedSortBy = StrUtil.trimToEmpty(sortBy);
        if (StrUtil.isNotEmpty(normalizedSortBy)
                && !SORT_BY_COMMENTS.equals(normalizedSortBy)
                && !SORT_BY_SCORE.equals(normalizedSortBy)) {
            return Result.fail("不支持的排序方式");
        }
        boolean filterByType = typeId != null && typeId > 0;
        boolean hasPriceFilter = minPrice != null || maxPrice != null;
        boolean validCoord = isValidCoordinate(x, y);

        // 1. 人气 / 评分多维排序分支（严格白名单硬编码列名，杜绝 SQL 注入）
        if (SORT_BY_COMMENTS.equals(normalizedSortBy) || SORT_BY_SCORE.equals(normalizedSortBy)) {
            QueryWrapper<Shop> wrapper = new QueryWrapper<>();
            if (filterByType) {
                wrapper.eq("type_id", typeId);
            }
            applyPriceFilter(wrapper, minPrice, maxPrice);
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
                fillHaversineDistances(records, x, y);
            }
            return Result.ok(records);
        }

        // 2. 无合法坐标时走数据库默认分页
        if (!validCoord) {
            QueryWrapper<Shop> wrapper = new QueryWrapper<>();
            if (filterByType) {
                wrapper.eq("type_id", typeId);
            }
            applyPriceFilter(wrapper, minPrice, maxPrice);
            wrapper.orderByAsc("id");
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

        int pageSize = SystemConstants.DEFAULT_PAGE_SIZE;
        int from = (safeCurrent - 1) * pageSize;
        int end = safeCurrent * pageSize;
        String key = filterByType ? (RedisConstants.SHOP_GEO_KEY + typeId) : RedisConstants.SHOP_GEO_ALL_KEY;
        int geoLimit = hasPriceFilter ? Math.min(GEO_CANDIDATE_CAP, Math.max(end * 4, 40)) : end;

        GeoResults<RedisGeoCommands.GeoLocation<String>> results = null;
        try {
            results = stringRedisTemplate.opsForGeo()
                    .search(
                            key,
                            GeoReference.fromCoordinate(x, y),
                            new Distance(searchRadius),
                            RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(geoLimit)
                    );
        } catch (Exception e) {
            log.warn("Redis GEO 附近检索失败，尝试兼容降级, key={}", key, e);
            if (!filterByType) {
                return Result.ok(queryNearbyFromDbFallback(null, x, y, searchRadius, minPrice, maxPrice, from, pageSize));
            }
            return Result.ok(Collections.emptyList());
        }

        if (results == null || results.getContent() == null || results.getContent().isEmpty()) {
            if (!filterByType) {
                return Result.ok(queryNearbyFromDbFallback(null, x, y, searchRadius, minPrice, maxPrice, from, pageSize));
            }
            return Result.ok(Collections.emptyList());
        }

        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();
        if (!hasPriceFilter) {
            if (list.size() <= from) {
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

        // 带价格带筛选：先对 GEO 候选集按数据库价格条件过滤并维持距离顺序，再做内存切片分页
        List<Long> candidateIds = new ArrayList<>(list.size());
        Map<String, Distance> distanceMap = new HashMap<>(list.size());
        for (GeoResult<RedisGeoCommands.GeoLocation<String>> result : list) {
            String shopId = result.getContent().getName();
            candidateIds.add(Long.valueOf(shopId));
            distanceMap.put(shopId, result.getDistance());
        }
        String idsStr = StrUtil.join(",", candidateIds);
        QueryWrapper<Shop> wrapper = new QueryWrapper<Shop>()
                .in("id", candidateIds);
        applyPriceFilter(wrapper, minPrice, maxPrice);
        wrapper.last("ORDER BY FIELD(id," + idsStr + ")");
        List<Shop> filtered = list(wrapper);
        if (filtered == null || filtered.size() <= from) {
            return Result.ok(Collections.emptyList());
        }
        List<Shop> paged = new ArrayList<>(filtered.subList(from, Math.min(end, filtered.size())));
        for (Shop shop : paged) {
            Distance shopDistance = distanceMap.get(shop.getId().toString());
            if (shopDistance != null) {
                shop.setDistance(shopDistance.getValue());
            }
        }
        return Result.ok(paged);
    }

    @Override
    public Result queryShopWithin(Double minX, Double maxX, Double minY, Double maxY,
                                  Integer typeId, Long minPrice, Long maxPrice, String sortBy, Integer limit) {
        if (!isValidCoordinate(minX, minY) || !isValidCoordinate(maxX, maxY) || minX >= maxX || minY >= maxY) {
            return Result.fail("地图视口坐标范围不合法");
        }
        String priceErr = validatePriceRange(minPrice, maxPrice);
        if (priceErr != null) {
            return Result.fail(priceErr);
        }
        String normalizedSortBy = StrUtil.trimToEmpty(sortBy);
        if (StrUtil.isNotEmpty(normalizedSortBy)
                && !SORT_BY_COMMENTS.equals(normalizedSortBy)
                && !SORT_BY_SCORE.equals(normalizedSortBy)) {
            return Result.fail("不支持的排序方式");
        }
        int safeLimit = limit == null ? DEFAULT_WITHIN_LIMIT : Math.max(1, Math.min(limit, MAX_WITHIN_LIMIT));
        boolean filterByType = typeId != null && typeId > 0;
        double centerX = (minX + maxX) / 2.0D;
        double centerY = (minY + maxY) / 2.0D;
        double widthMeters = Math.max(100.0D, Math.min(MAX_WITHIN_BOX_METERS,
                calculateHaversineDistance(minX, centerY, maxX, centerY)));
        double heightMeters = Math.max(100.0D, Math.min(MAX_WITHIN_BOX_METERS,
                calculateHaversineDistance(centerX, minY, centerX, maxY)));
        double diagRadiusMeters = Math.min(MAX_WITHIN_BOX_METERS,
                Math.hypot(widthMeters, heightMeters) / 2.0D + 100.0D);

        String geoKey = filterByType ? (RedisConstants.SHOP_GEO_KEY + typeId) : RedisConstants.SHOP_GEO_ALL_KEY;
        GeoResults<RedisGeoCommands.GeoLocation<String>> geoResults = searchGeoWithinBoxOrRadius(
                geoKey, centerX, centerY, widthMeters, heightMeters, diagRadiusMeters);

        List<Shop> shops;
        if (geoResults != null && geoResults.getContent() != null && !geoResults.getContent().isEmpty()) {
            List<Long> ids = new ArrayList<>(geoResults.getContent().size());
            Map<Long, Double> distanceMap = new HashMap<>(geoResults.getContent().size());
            for (GeoResult<RedisGeoCommands.GeoLocation<String>> r : geoResults.getContent()) {
                if (r == null || r.getContent() == null || StrUtil.isBlank(r.getContent().getName())) {
                    continue;
                }
                try {
                    Long sid = Long.valueOf(r.getContent().getName());
                    ids.add(sid);
                    if (r.getDistance() != null) {
                        distanceMap.put(sid, r.getDistance().getValue());
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            if (!ids.isEmpty()) {
                QueryWrapper<Shop> wrapper = new QueryWrapper<Shop>()
                        .in("id", ids)
                        .between("x", minX, maxX)
                        .between("y", minY, maxY);
                if (filterByType) {
                    wrapper.eq("type_id", typeId);
                }
                applyPriceFilter(wrapper, minPrice, maxPrice);
                applyWithinOrder(wrapper, normalizedSortBy, ids);
                shops = list(wrapper);
                if (shops == null) {
                    shops = Collections.emptyList();
                }
                for (Shop shop : shops) {
                    Double dist = distanceMap.get(shop.getId());
                    if (dist != null) {
                        shop.setDistance(dist);
                    } else if (isValidCoordinate(shop.getX(), shop.getY())) {
                        shop.setDistance(calculateHaversineDistance(centerX, centerY, shop.getX(), shop.getY()));
                    }
                }
                if (shops.size() > safeLimit) {
                    shops = new ArrayList<>(shops.subList(0, safeLimit));
                }
                return Result.ok(shops);
            }
        }

        // 兜底数据库视口矩形检索
        QueryWrapper<Shop> dbWrapper = new QueryWrapper<Shop>()
                .between("x", minX, maxX)
                .between("y", minY, maxY);
        if (filterByType) {
            dbWrapper.eq("type_id", typeId);
        }
        applyPriceFilter(dbWrapper, minPrice, maxPrice);
        if (SORT_BY_COMMENTS.equals(normalizedSortBy)) {
            dbWrapper.orderByDesc("comments").orderByAsc("id");
        } else if (SORT_BY_SCORE.equals(normalizedSortBy)) {
            dbWrapper.orderByDesc("score").orderByAsc("id");
        } else {
            dbWrapper.orderByDesc("score").orderByAsc("id");
        }
        Page<Shop> page = page(new Page<>(1, safeLimit), dbWrapper);
        shops = page == null || page.getRecords() == null ? new ArrayList<>() : new ArrayList<>(page.getRecords());
        fillHaversineDistances(shops, centerX, centerY);
        if (StrUtil.isEmpty(normalizedSortBy)) {
            shops.sort(Comparator.comparing(Shop::getDistance, Comparator.nullsLast(Comparator.naturalOrder())));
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

    private GeoResults<RedisGeoCommands.GeoLocation<String>> searchGeoWithinBoxOrRadius(
            String geoKey, double centerX, double centerY,
            double widthMeters, double heightMeters, double diagRadiusMeters) {
        if (stringRedisTemplate == null || stringRedisTemplate.opsForGeo() == null) {
            return null;
        }
        try {
            return stringRedisTemplate.opsForGeo().search(
                    geoKey,
                    GeoReference.fromCoordinate(centerX, centerY),
                    new BoundingBox(widthMeters, heightMeters, RedisGeoCommands.DistanceUnit.METERS),
                    RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs()
                            .includeDistance()
                            .sortAscending()
                            .limit(GEO_CANDIDATE_CAP)
            );
        } catch (Exception byBoxEx) {
            log.debug("GEOSEARCH BYBOX 不可用或执行失败，自动退化为 GEORADIUS 矩形过滤, key={}", geoKey, byBoxEx);
            try {
                return stringRedisTemplate.opsForGeo().radius(
                        geoKey,
                        new Circle(
                                new Point(centerX, centerY),
                                new Distance(diagRadiusMeters, RedisGeoCommands.DistanceUnit.METERS)
                        ),
                        RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
                                .includeDistance()
                                .sortAscending()
                                .limit(GEO_CANDIDATE_CAP)
                );
            } catch (Exception radiusEx) {
                log.warn("GEORADIUS 视口降级查询失败，将回退数据库矩形查询, key={}", geoKey, radiusEx);
                return null;
            }
        }
    }

    private List<Shop> queryNearbyFromDbFallback(Integer typeId, double x, double y, double radiusMeters,
                                                 Long minPrice, Long maxPrice, int from, int pageSize) {
        QueryWrapper<Shop> wrapper = new QueryWrapper<>();
        if (typeId != null && typeId > 0) {
            wrapper.eq("type_id", typeId);
        }
        applyPriceFilter(wrapper, minPrice, maxPrice);
        List<Shop> all = list(wrapper);
        if (all == null || all.isEmpty()) {
            return Collections.emptyList();
        }
        List<Shop> matched = new ArrayList<>();
        for (Shop shop : all) {
            if (shop == null || !isValidCoordinate(shop.getX(), shop.getY())) {
                continue;
            }
            double dist = calculateHaversineDistance(x, y, shop.getX(), shop.getY());
            if (dist <= radiusMeters) {
                shop.setDistance(dist);
                matched.add(shop);
            }
        }
        matched.sort(Comparator.comparing(Shop::getDistance, Comparator.nullsLast(Comparator.naturalOrder())));
        if (matched.size() <= from) {
            return Collections.emptyList();
        }
        return new ArrayList<>(matched.subList(from, Math.min(from + pageSize, matched.size())));
    }

    private void applyWithinOrder(QueryWrapper<Shop> wrapper, String sortBy, List<Long> geoIds) {
        if (SORT_BY_COMMENTS.equals(sortBy)) {
            wrapper.orderByDesc("comments").orderByAsc("id");
        } else if (SORT_BY_SCORE.equals(sortBy)) {
            wrapper.orderByDesc("score").orderByAsc("id");
        } else if (!geoIds.isEmpty()) {
            wrapper.last("ORDER BY FIELD(id," + StrUtil.join(",", geoIds) + ")");
        }
    }

    private String validatePriceRange(Long minPrice, Long maxPrice) {
        if ((minPrice != null && minPrice < 0L) || (maxPrice != null && maxPrice < 0L)) {
            return "价格筛选参数不能为负数";
        }
        if (minPrice != null && maxPrice != null && minPrice > maxPrice) {
            return "最低价格不能高于最高价格";
        }
        return null;
    }

    private void applyPriceFilter(QueryWrapper<Shop> wrapper, Long minPrice, Long maxPrice) {
        if (minPrice != null) {
            wrapper.ge("avg_price", minPrice);
        }
        if (maxPrice != null) {
            wrapper.le("avg_price", maxPrice);
        }
    }

    private Long recordAndCountShopUvSafely(Long shopId, String clientFingerprint) {
        if (shopId == null || stringRedisTemplate == null) {
            return null;
        }
        try {
            HyperLogLogOperations<String, String> hll = stringRedisTemplate.opsForHyperLogLog();
            if (hll == null) {
                return null;
            }
            String uvKey = RedisConstants.UV_SHOP_KEY + shopId;
            UserDTO user = UserHolder.getUser();
            String member = (user != null && user.getId() != null)
                    ? "u:" + user.getId()
                    : "g:" + (StrUtil.isBlank(clientFingerprint) ? "anonymous" : clientFingerprint.trim());
            hll.add(uvKey, member);
            return hll.size(uvKey);
        } catch (Exception e) {
            log.warn("统计商户 HyperLogLog UV 失败，已降级跳过, shopId={}", shopId, e);
            return null;
        }
    }

    private void fillShopFavoriteStateSafely(Shop shop) {
        if (shop == null || shop.getId() == null) {
            return;
        }
        UserDTO user = UserHolder.getUser();
        if (user == null || user.getId() == null || favoriteMapper == null) {
            shop.setIsFavorite(false);
            return;
        }
        try {
            Integer cnt = favoriteMapper.selectCount(new QueryWrapper<Favorite>()
                    .eq("user_id", user.getId())
                    .eq("target_type", Favorite.TYPE_SHOP)
                    .eq("target_id", shop.getId()));
            shop.setIsFavorite(cnt != null && cnt > 0);
        } catch (Exception e) {
            log.warn("查询商户收藏状态失败, shopId={}, userId={}", shop.getId(), user.getId(), e);
            shop.setIsFavorite(false);
        }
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

        if (coordChanged) {
            if (isValidCoordinate(newX, newY)) {
                addShopAllGeoSafely(shopId, newX, newY);
            } else {
                removeShopAllGeoSafely(shopId);
            }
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

    private void addShopAllGeoSafely(Long shopId, Double x, Double y) {
        try {
            stringRedisTemplate.opsForGeo().add(RedisConstants.SHOP_GEO_ALL_KEY, new Point(x, y), shopId.toString());
        } catch (Exception e) {
            log.warn("事务提交后写入全量商户 GEO 索引失败, shopId={}, x={}, y={}", shopId, x, y, e);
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

    private void removeShopAllGeoSafely(Long shopId) {
        try {
            stringRedisTemplate.opsForGeo().remove(RedisConstants.SHOP_GEO_ALL_KEY, shopId.toString());
        } catch (Exception e) {
            log.warn("事务提交后移除全量商户 GEO 索引失败, shopId={}", shopId, e);
        }
    }

    private void fillHaversineDistances(List<Shop> records, double x, double y) {
        if (records == null || records.isEmpty()) {
            return;
        }
        for (Shop shop : records) {
            if (shop != null && isValidCoordinate(shop.getX(), shop.getY())) {
                shop.setDistance(calculateHaversineDistance(x, y, shop.getX(), shop.getY()));
            }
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
