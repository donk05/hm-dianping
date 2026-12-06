package com.hmdp.config;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Shop;
import com.hmdp.entity.UserSign;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.UserSignMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IFollowService;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IVoucherService;
import com.hmdp.utils.RedisConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BootstrapWarmupRunnerTest {

    private StringRedisTemplate stringRedisTemplate;
    private GeoOperations<String, String> geoOps;
    private ValueOperations<String, String> valueOps;
    private HashOperations<String, Object, Object> hashOps;
    private SetOperations<String, String> setOps;
    private ZSetOperations<String, String> zSetOps;
    private IShopService shopService;
    private IVoucherService voucherService;
    private ISeckillVoucherService seckillVoucherService;
    private VoucherOrderMapper voucherOrderMapper;
    private IBlogService blogService;
    private IFollowService followService;
    private UserSignMapper userSignMapper;
    private BootstrapWarmupRunner runner;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        stringRedisTemplate = mock(StringRedisTemplate.class);
        geoOps = mock(GeoOperations.class);
        valueOps = mock(ValueOperations.class);
        hashOps = mock(HashOperations.class);
        setOps = mock(SetOperations.class);
        zSetOps = mock(ZSetOperations.class);

        when(stringRedisTemplate.opsForGeo()).thenReturn(geoOps);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOps);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOps);
        when(stringRedisTemplate.opsForSet()).thenReturn(setOps);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOps);

        shopService = mock(IShopService.class);
        voucherService = mock(IVoucherService.class);
        seckillVoucherService = mock(ISeckillVoucherService.class);
        voucherOrderMapper = mock(VoucherOrderMapper.class);
        blogService = mock(IBlogService.class);
        followService = mock(IFollowService.class);
        userSignMapper = mock(UserSignMapper.class);

        runner = new BootstrapWarmupRunner();
        ReflectionTestUtils.setField(runner, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(runner, "shopService", shopService);
        ReflectionTestUtils.setField(runner, "voucherService", voucherService);
        ReflectionTestUtils.setField(runner, "seckillVoucherService", seckillVoucherService);
        ReflectionTestUtils.setField(runner, "voucherOrderMapper", voucherOrderMapper);
        ReflectionTestUtils.setField(runner, "blogService", blogService);
        ReflectionTestUtils.setField(runner, "followService", followService);
        ReflectionTestUtils.setField(runner, "userSignMapper", userSignMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void runWarmsUpGeoSeckillHotRankAndFeedsIdempotently() {
        Shop shop = new Shop().setId(1L).setTypeId(1L).setX(120.15D).setY(30.27D);
        when(shopService.list()).thenReturn(Collections.singletonList(shop));

        SeckillVoucher sv = new SeckillVoucher()
                .setVoucherId(10L)
                .setStock(27)
                .setInitStock(100)
                .setBeginTime(LocalDateTime.now().minusHours(1))
                .setEndTime(LocalDateTime.now().plusHours(24));
        when(seckillVoucherService.list()).thenReturn(Collections.singletonList(sv));
        when(voucherService.listByIds(anyCollection()))
                .thenReturn(Collections.singletonList(new Voucher().setId(10L).setStatus(1)));
        when(voucherOrderMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(Collections.singletonList(new VoucherOrder().setId(99L).setVoucherId(10L).setUserId(5L)));

        Blog blog = new Blog().setId(7L).setUserId(2L).setLiked(15).setComments(3).setFavorites(6)
                .setCreateTime(LocalDateTime.now().minusHours(2));
        when(blogService.list()).thenReturn(Collections.singletonList(blog));
        when(followService.list()).thenReturn(Collections.singletonList(new Follow().setUserId(1L).setFollowUserId(2L)));
        LocalDate today = LocalDate.now();
        when(userSignMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(Collections.singletonList(new UserSign().setUserId(1L).setSignDate(today)));

        runner.run(new DefaultApplicationArguments());

        verify(geoOps, times(1)).add(eq(RedisConstants.SHOP_GEO_KEY + 1L), anyList());
        verify(valueOps, times(1)).setIfAbsent(RedisConstants.SECKILL_STOCK_KEY + 10L, "27");
        verify(hashOps, times(1)).putAll(eq(RedisConstants.SECKILL_META_KEY + 10L), anyMap());
        verify(setOps, times(1)).add(RedisConstants.SECKILL_ORDER_KEY + 10L, "5");
        verify(zSetOps, times(1)).add(eq(RedisConstants.BLOG_HOT_KEY), anySet());
        verify(zSetOps, times(1)).add(eq(RedisConstants.FEED_KEY + 1L), anySet());
        verify(valueOps, times(1)).setBit(startsWith(RedisConstants.USER_SIGN_KEY + "1:"), eq((long) (today.getDayOfMonth() - 1)), eq(true));
        verify(stringRedisTemplate, times(1)).expire(startsWith(RedisConstants.USER_SIGN_KEY + "1:"), eq(RedisConstants.USER_SIGN_TTL_DAYS), eq(TimeUnit.DAYS));

        assertTrue(BootstrapWarmupRunner.computeHotScore(blog, LocalDateTime.now()) > 0.0D);
    }

    @Test
    void runFailsOpenGracefullyWhenRedisThrows() {
        when(shopService.list()).thenThrow(new RuntimeException("DB offline"));
        when(seckillVoucherService.list()).thenThrow(new RuntimeException("Redis offline"));
        when(blogService.list()).thenThrow(new RuntimeException("Redis offline"));
        when(followService.list()).thenThrow(new RuntimeException("Redis offline"));

        assertDoesNotThrow(() -> runner.run(new DefaultApplicationArguments()));
    }
}
