package com.hmdp.utils;

import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShopBloomFilterTest {

    private RedissonClient redissonClient;
    private RBloomFilter<Long> bloomFilter;
    private ShopMapper shopMapper;
    private ShopBloomFilter shopBloomFilter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redissonClient = mock(RedissonClient.class);
        bloomFilter = mock(RBloomFilter.class);
        shopMapper = mock(ShopMapper.class);
        when(redissonClient.<Long>getBloomFilter(RedisConstants.BLOOM_SHOP_KEY)).thenReturn(bloomFilter);
        shopBloomFilter = new ShopBloomFilter(redissonClient, shopMapper);
    }

    @Test
    void warmUpInitializesFilterLoadsShopIdsAndDelegatesContains() {
        Shop s1 = new Shop().setId(1L);
        Shop s2 = new Shop().setId(2L);
        when(shopMapper.selectList(any())).thenReturn(Arrays.asList(s1, s2));
        when(bloomFilter.contains(1L)).thenReturn(true);
        when(bloomFilter.contains(999L)).thenReturn(false);

        shopBloomFilter.warmUp();

        assertTrue(shopBloomFilter.isReady());
        verify(bloomFilter).tryInit(
                ShopBloomFilter.DEFAULT_EXPECTED_INSERTIONS,
                ShopBloomFilter.DEFAULT_FALSE_PROBABILITY
        );
        verify(bloomFilter).add(1L);
        verify(bloomFilter).add(2L);
        assertTrue(shopBloomFilter.mightContain(1L));
        assertFalse(shopBloomFilter.mightContain(999L));
        assertFalse(shopBloomFilter.mightContain(null));
    }

    @Test
    void warmUpFailureFallsBackToFailOpenWithoutThrowing() {
        when(shopMapper.selectList(any())).thenThrow(new RuntimeException("DB unavailable"));

        shopBloomFilter.warmUp();

        assertFalse(shopBloomFilter.isReady());
        assertTrue(shopBloomFilter.mightContain(123L), "未就绪时必须 Fail-Open 放行");
    }

    @Test
    void mightContainFallsBackToFailOpenOnRedisError() {
        when(shopMapper.selectList(any())).thenReturn(Arrays.asList(new Shop().setId(1L)));
        shopBloomFilter.warmUp();
        when(bloomFilter.contains(1L)).thenThrow(new RuntimeException("Redis timeout"));

        assertTrue(shopBloomFilter.mightContain(1L));
    }

    @Test
    void addSwallowsExceptionAndDoesNotBreakCaller() {
        when(bloomFilter.add(88L)).thenThrow(new RuntimeException("Redis down"));

        shopBloomFilter.add(88L);

        verify(bloomFilter).tryInit(
                ShopBloomFilter.DEFAULT_EXPECTED_INSERTIONS,
                ShopBloomFilter.DEFAULT_FALSE_PROBABILITY
        );
        verify(bloomFilter).add(88L);
    }
}
