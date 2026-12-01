package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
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
        // 1. 判断是否根据坐标查询
        if (x == null || y == null) {
            Page<Shop> page = query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            return Result.ok(page.getRecords());
        }
        // 2. 计算分页参数
        int from = (current - 1) * SystemConstants.DEFAULT_PAGE_SIZE;
        int end = current * SystemConstants.DEFAULT_PAGE_SIZE;
        // 3. 查询 Redis GEO，按照距离排序并分页
        String key = RedisConstants.SHOP_GEO_KEY + typeId;
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo()
                .search(
                        key,
                        GeoReference.fromCoordinate(x, y),
                        new Distance(5000),
                        RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(end)
                );
        // 4. 解析店铺 ID 与距离
        if (results == null) {
            return Result.ok(Collections.emptyList());
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();
        if (list.size() <= from) {
            return Result.ok(Collections.emptyList());
        }
        List<Long> ids = new ArrayList<>(list.size());
        Map<String, Distance> distanceMap = new HashMap<>(list.size());
        list.stream().skip(from).forEach(result -> {
            String shopId = result.getContent().getName();
            ids.add(Long.valueOf(shopId));
            distanceMap.put(shopId, result.getDistance());
        });
        // 5. 根据 ids 按距离顺序批量查询店铺
        String idsStr = StrUtil.join(",", ids);
        List<Shop> shops = query().in("id", ids).last("ORDER BY FIELD(id," + idsStr + ")").list();
        for (Shop shop : shops) {
            Distance distance = distanceMap.get(shop.getId().toString());
            if (distance != null) {
                shop.setDistance(distance.getValue());
            }
        }
        return Result.ok(shops);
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

    private boolean isValidCoordinate(Double x, Double y) {
        if (x == null || y == null) {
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
