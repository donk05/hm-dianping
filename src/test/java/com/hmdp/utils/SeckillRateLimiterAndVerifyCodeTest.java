package com.hmdp.utils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateIntervalUnit;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SeckillRateLimiterAndVerifyCodeTest {

    private RedissonClient redissonClient;
    private RRateLimiter globalRateLimiter;
    private StringRedisTemplate stringRedisTemplate;
    private SeckillRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        redissonClient = mock(RedissonClient.class);
        globalRateLimiter = mock(RRateLimiter.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);

        when(redissonClient.getRateLimiter(RedisConstants.SECKILL_GLOBAL_RATE_KEY))
                .thenReturn(globalRateLimiter);

        rateLimiter = new SeckillRateLimiter();
        ReflectionTestUtils.setField(rateLimiter, "redissonClient", redissonClient);
        ReflectionTestUtils.setField(rateLimiter, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(rateLimiter, "globalPermitsPerSecond", 200L);
        ReflectionTestUtils.setField(rateLimiter, "userPermitsPerSecond", 3L);
        ReflectionTestUtils.setField(rateLimiter, "userWindowSeconds", 1L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquire_usesSingleGlobalRRateLimiterAndLuaFixedWindowPerUser() {
        when(globalRateLimiter.tryAcquire()).thenReturn(true);
        when(stringRedisTemplate.execute(any(RedisScript.class), eq(Collections.singletonList("rate:seckill:user:101")), eq("3"), eq("1")))
                .thenReturn(1L);
        when(stringRedisTemplate.execute(any(RedisScript.class), eq(Collections.singletonList("rate:seckill:user:102")), eq("3"), eq("1")))
                .thenReturn(1L);

        assertEquals(SeckillRateLimiter.Decision.ALLOWED, rateLimiter.tryAcquire(101L));
        assertEquals(SeckillRateLimiter.Decision.ALLOWED, rateLimiter.tryAcquire(102L));

        // 验证 F8 红线：仅初始化一次全局令牌桶，绝不按 userId 创建 RRateLimiter
        verify(redissonClient, times(2)).getRateLimiter(RedisConstants.SECKILL_GLOBAL_RATE_KEY);
        verify(redissonClient, never()).getRateLimiter(contains("101"));
        verify(redissonClient, never()).getRateLimiter(contains("102"));
        verify(globalRateLimiter, times(1)).trySetRate(RateType.OVERALL, 200L, 1L, RateIntervalUnit.SECONDS);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquire_blocksWhenGlobalOrUserLimitExceeded() {
        when(globalRateLimiter.tryAcquire()).thenReturn(false);
        assertEquals(SeckillRateLimiter.Decision.GLOBAL_LIMITED, rateLimiter.tryAcquire(101L));
        verify(stringRedisTemplate, never()).execute(any(RedisScript.class), anyList(), any(), any());

        when(globalRateLimiter.tryAcquire()).thenReturn(true);
        when(stringRedisTemplate.execute(any(RedisScript.class), eq(Collections.singletonList("rate:seckill:user:101")), eq("3"), eq("1")))
                .thenReturn(0L);
        assertEquals(SeckillRateLimiter.Decision.USER_LIMITED, rateLimiter.tryAcquire(101L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void tryAcquire_failsOpenGracefullyWhenRedisThrows() {
        when(globalRateLimiter.tryAcquire()).thenThrow(new RuntimeException("Redis timeout"));
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenThrow(new RuntimeException("Redis timeout"));

        assertEquals(SeckillRateLimiter.Decision.ALLOWED, rateLimiter.tryAcquire(101L));
    }

    @Test
    void orderVerifyCodeUtils_generatesDeterministic8CharHmacAndValidatesNormalizedInput() {
        OrderVerifyCodeUtils utils = new OrderVerifyCodeUtils();
        ReflectionTestUtils.setField(utils, "verifySecret", "unit-test-secret-key");

        String code = utils.generateVerifyCode(667458529484800005L, 1L);
        assertNotNull(code);
        assertEquals(8, code.length());
        assertTrue(code.matches("[0-9A-F]{8}"));

        // 幂等一致且支持大小写/分隔符归一化比对
        assertEquals(code, utils.generateVerifyCode(667458529484800005L, 1L));
        String formatted = code.substring(0, 4).toLowerCase() + " · " + code.substring(4).toLowerCase();
        assertTrue(utils.matches(667458529484800005L, 1L, formatted));

        // 不同用户或订单生成的核销码不同，防越权伪造
        assertFalse(utils.matches(667458529484800005L, 2L, code));
        assertFalse(utils.matches(667458529484800006L, 1L, code));
        assertFalse(utils.matches(667458529484800005L, 1L, "00000000"));
    }

    @Test
    void loginInterceptor_protectsAllPhase2OrderEndpointsFromAnonymousAccess() throws Exception {
        UserHolder.removeUser();
        LoginInterceptor interceptor = new LoginInterceptor();
        String[][] protectedOrderEndpoints = {
                {"GET", "/voucher-order/seckill/result/10001"},
                {"POST", "/voucher-order/ordinary/7"},
                {"GET", "/voucher-order/mine"},
                {"GET", "/voucher-order/10001"},
                {"PUT", "/voucher-order/10001/pay"},
                {"PUT", "/voucher-order/10001/verify"},
                {"PUT", "/voucher-order/10001/cancel"}
        };
        for (String[] endpoint : protectedOrderEndpoints) {
            MockHttpServletRequest req = new MockHttpServletRequest(endpoint[0], endpoint[1]);
            MockHttpServletResponse resp = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(req, resp, new Object()));
            assertEquals(401, resp.getStatus());
        }
    }
}
