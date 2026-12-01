package com.hmdp.utils;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 商户 ID 布隆过滤器（基于 Redisson RBloomFilter）。
 * <p>
 * 负责启动预热全量商户 ID、新增商户同步写入以及查询前置拦截。
 * 初始化或运行期发生 Redis/DB 异常时自动降级为 Fail-Open（放行），
 * 由下游短 TTL 空值缓存兜底防穿透，确保不阻断应用启动与正常查询。
 */
@Slf4j
@Component
public class ShopBloomFilter implements ApplicationRunner {

    static final long DEFAULT_EXPECTED_INSERTIONS = 100_000L;
    static final double DEFAULT_FALSE_PROBABILITY = 0.01D;

    private final RedissonClient redissonClient;
    private final ShopMapper shopMapper;
    private volatile boolean ready = false;

    @Autowired
    public ShopBloomFilter(RedissonClient redissonClient, ShopMapper shopMapper) {
        this.redissonClient = redissonClient;
        this.shopMapper = shopMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        warmUp();
    }

    /**
     * 预热现有商户 ID 到布隆过滤器；异常仅告警不抛出。
     */
    public void warmUp() {
        try {
            RBloomFilter<Long> bloomFilter = redissonClient.getBloomFilter(RedisConstants.BLOOM_SHOP_KEY);
            bloomFilter.tryInit(DEFAULT_EXPECTED_INSERTIONS, DEFAULT_FALSE_PROBABILITY);

            List<Shop> shops = shopMapper.selectList(new QueryWrapper<Shop>().select("id"));
            int loaded = 0;
            if (shops != null) {
                for (Shop shop : shops) {
                    if (shop != null && shop.getId() != null) {
                        bloomFilter.add(shop.getId());
                        loaded++;
                    }
                }
            }
            ready = true;
            log.info("商户布隆过滤器预热完成, key={}, count={}", RedisConstants.BLOOM_SHOP_KEY, loaded);
        } catch (Exception e) {
            ready = false;
            log.warn("商户布隆过滤器预热失败，将降级为 Fail-Open 放行模式, key={}",
                    RedisConstants.BLOOM_SHOP_KEY, e);
        }
    }

    /**
     * 判断商户 ID 是否可能存在。
     * 未就绪或 Redis 异常时降级返回 true，由下游短 TTL 空值缓存兜底防穿透。
     */
    public boolean mightContain(Long shopId) {
        if (shopId == null) {
            return false;
        }
        if (!ready) {
            return true;
        }
        try {
            RBloomFilter<Long> bloomFilter = redissonClient.getBloomFilter(RedisConstants.BLOOM_SHOP_KEY);
            return bloomFilter.contains(shopId);
        } catch (Exception e) {
            log.warn("商户布隆过滤器查询异常，降级放行, shopId={}", shopId, e);
            return true;
        }
    }

    /**
     * 将新增/更新的商户 ID 写入布隆过滤器；异常仅告警不影响主业务。
     */
    public void add(Long shopId) {
        if (shopId == null) {
            return;
        }
        try {
            RBloomFilter<Long> bloomFilter = redissonClient.getBloomFilter(RedisConstants.BLOOM_SHOP_KEY);
            if (!ready) {
                bloomFilter.tryInit(DEFAULT_EXPECTED_INSERTIONS, DEFAULT_FALSE_PROBABILITY);
            }
            bloomFilter.add(shopId);
        } catch (Exception e) {
            log.warn("商户布隆过滤器写入异常, shopId={}", shopId, e);
        }
    }

    public boolean isReady() {
        return ready;
    }
}
