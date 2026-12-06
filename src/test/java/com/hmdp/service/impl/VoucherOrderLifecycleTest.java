package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.config.RocketMQProperties;
import com.hmdp.dto.Result;
import com.hmdp.dto.SeckillResultDTO;
import com.hmdp.dto.UserDTO;
import com.hmdp.dto.VoucherOrderDTO;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.UserInfo;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillVoucherMapper;
import com.hmdp.mapper.UserInfoMapper;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.mq.OrderTimeoutProducer;
import com.hmdp.mq.SeckillOrderDispatchService;
import com.hmdp.mq.SeckillOrderMessage;
import com.hmdp.utils.OrderVerifyCodeUtils;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.SeckillRateLimiter;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VoucherOrderLifecycleTest {

    private StringRedisTemplate stringRedisTemplate;
    private HashOperations<String, Object, Object> hashOps;
    private ValueOperations<String, String> valueOps;
    private RedisIdWorker redisIdWorker;
    private SeckillOrderOutboxService outboxService;
    private SeckillOrderDispatchService dispatchService;
    private VoucherOrderMapper voucherOrderMapper;
    private VoucherMapper voucherMapper;
    private SeckillVoucherMapper seckillVoucherMapper;
    private UserInfoMapper userInfoMapper;
    private OrderStockRestoreService stockRestoreService;
    private VoucherOrderTransactionService transactionService;
    private SeckillRateLimiter rateLimiter;
    private OrderVerifyCodeUtils verifyCodeUtils;
    private OrderTimeoutProducer orderTimeoutProducer;
    private RedissonClient redissonClient;
    private RLock userLock;
    private LocalDateTime fixedNow;
    private VoucherOrderServiceImpl orderService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        stringRedisTemplate = mock(StringRedisTemplate.class);
        hashOps = mock(HashOperations.class);
        valueOps = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOps);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOps);

        redisIdWorker = mock(RedisIdWorker.class);
        outboxService = mock(SeckillOrderOutboxService.class);
        dispatchService = mock(SeckillOrderDispatchService.class);
        voucherOrderMapper = mock(VoucherOrderMapper.class);
        voucherMapper = mock(VoucherMapper.class);
        seckillVoucherMapper = mock(SeckillVoucherMapper.class);
        userInfoMapper = mock(UserInfoMapper.class);
        rateLimiter = mock(SeckillRateLimiter.class);
        orderTimeoutProducer = mock(OrderTimeoutProducer.class);
        redissonClient = mock(RedissonClient.class);
        userLock = mock(RLock.class);
        when(redissonClient.getLock(anyString())).thenReturn(userLock);
        when(rateLimiter.tryAcquire(anyLong())).thenReturn(SeckillRateLimiter.Decision.ALLOWED);

        verifyCodeUtils = new OrderVerifyCodeUtils();
        ReflectionTestUtils.setField(verifyCodeUtils, "verifySecret", "test-hmac-secret");

        stockRestoreService = new OrderStockRestoreService();
        ReflectionTestUtils.setField(stockRestoreService, "stringRedisTemplate", stringRedisTemplate);

        transactionService = new VoucherOrderTransactionService();
        ReflectionTestUtils.setField(transactionService, "voucherOrderMapper", voucherOrderMapper);
        ReflectionTestUtils.setField(transactionService, "seckillVoucherMapper", seckillVoucherMapper);
        ReflectionTestUtils.setField(transactionService, "voucherMapper", voucherMapper);
        ReflectionTestUtils.setField(transactionService, "userInfoMapper", userInfoMapper);
        ReflectionTestUtils.setField(transactionService, "outboxService", outboxService);
        ReflectionTestUtils.setField(transactionService, "orderStockRestoreService", stockRestoreService);

        fixedNow = LocalDateTime.of(2026, 12, 5, 14, 0, 0);
        orderService = new VoucherOrderServiceImpl() {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
        ReflectionTestUtils.setField(orderService, "baseMapper", voucherOrderMapper);
        ReflectionTestUtils.setField(orderService, "stringRedisTemplate", stringRedisTemplate);
        ReflectionTestUtils.setField(orderService, "redisIdWorker", redisIdWorker);
        ReflectionTestUtils.setField(orderService, "outboxService", outboxService);
        ReflectionTestUtils.setField(orderService, "dispatchService", dispatchService);
        ReflectionTestUtils.setField(orderService, "transactionService", transactionService);
        ReflectionTestUtils.setField(orderService, "voucherMapper", voucherMapper);
        ReflectionTestUtils.setField(orderService, "seckillVoucherMapper", seckillVoucherMapper);
        ReflectionTestUtils.setField(orderService, "seckillRateLimiter", rateLimiter);
        ReflectionTestUtils.setField(orderService, "orderVerifyCodeUtils", verifyCodeUtils);
        ReflectionTestUtils.setField(orderService, "orderTimeoutProducer", orderTimeoutProducer);
        ReflectionTestUtils.setField(orderService, "redissonClient", redissonClient);
        ReflectionTestUtils.setField(orderService, "rocketMQProperties", new RocketMQProperties());

        UserDTO loginUser = new UserDTO();
        loginUser.setId(1L);
        loginUser.setNickName("林知夏");
        UserHolder.saveUser(loginUser);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void seckillVoucher_blocksBeforeOutboxOnRateLimitOrInvalidWindowOrOfflineStatus() {
        // 1. 触发用户级限流
        when(rateLimiter.tryAcquire(1L)).thenReturn(SeckillRateLimiter.Decision.USER_LIMITED);
        Result rateBlocked = orderService.seckillVoucher(10L);
        assertFalse(rateBlocked.getSuccess());
        assertEquals("操作过于频繁，请稍后再试", rateBlocked.getErrorMsg());
        verify(outboxService, never()).createPending(any());

        // 2. 尚未开始（读 Redis seckill:meta）
        when(rateLimiter.tryAcquire(1L)).thenReturn(SeckillRateLimiter.Decision.ALLOWED);
        Map<Object, Object> upcomingMeta = new HashMap<>();
        upcomingMeta.put("status", "1");
        upcomingMeta.put("beginTime", String.valueOf(toMillis(fixedNow.plusHours(1))));
        upcomingMeta.put("endTime", String.valueOf(toMillis(fixedNow.plusHours(5))));
        when(hashOps.entries(RedisConstants.SECKILL_META_KEY + 10L)).thenReturn(upcomingMeta);

        Result upcomingRes = orderService.seckillVoucher(10L);
        assertFalse(upcomingRes.getSuccess());
        assertEquals("秒杀尚未开始", upcomingRes.getErrorMsg());
        verify(outboxService, never()).createPending(any());

        // 3. 已经结束
        upcomingMeta.put("beginTime", String.valueOf(toMillis(fixedNow.minusHours(5))));
        upcomingMeta.put("endTime", String.valueOf(toMillis(fixedNow.minusMinutes(1))));
        Result endedRes = orderService.seckillVoucher(10L);
        assertFalse(endedRes.getSuccess());
        assertEquals("秒杀已经结束", endedRes.getErrorMsg());

        // 4. 已下架 status = 2
        upcomingMeta.put("status", "2");
        upcomingMeta.put("endTime", String.valueOf(toMillis(fixedNow.plusHours(5))));
        Result offlineRes = orderService.seckillVoucher(10L);
        assertFalse(offlineRes.getSuccess());
        assertEquals("该礼遇已下架或不可用", offlineRes.getErrorMsg());
        verify(outboxService, never()).createPending(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void seckillVoucher_readsThroughDbWhenMetaMissingAndReturnsStringOrderId() {
        when(hashOps.entries(RedisConstants.SECKILL_META_KEY + 10L)).thenReturn(Collections.emptyMap());
        when(voucherMapper.selectById(10L))
                .thenReturn(new Voucher().setId(10L).setType(1).setStatus(1));
        when(seckillVoucherMapper.selectById(10L))
                .thenReturn(new SeckillVoucher().setVoucherId(10L).setStock(20).setInitStock(50)
                        .setBeginTime(fixedNow.minusHours(1)).setEndTime(fixedNow.plusHours(2)));

        long snowOrderId = 667458529484800099L;
        when(redisIdWorker.nextId("order")).thenReturn(snowOrderId);
        when(outboxService.createPending(any(SeckillOrderMessage.class))).thenReturn(true);
        when(stringRedisTemplate.execute(any(RedisScript.class), eq(Collections.emptyList()),
                eq("10"), eq("1"), eq(String.valueOf(snowOrderId)), anyString()))
                .thenReturn(0L);

        Result res = orderService.seckillVoucher(10L);
        assertTrue(res.getSuccess());
        assertEquals("667458529484800099", res.getData());

        verify(hashOps).putAll(eq(RedisConstants.SECKILL_META_KEY + 10L), anyMap());
        verify(valueOps).setIfAbsent(RedisConstants.SECKILL_STOCK_KEY + 10L, "20");
        verify(outboxService).markReserved(snowOrderId);
        verify(dispatchService).dispatchByOrderId(snowOrderId);
    }

    @Test
    void querySeckillResult_enforcesOwnershipAndResolvesThreeTiersAccurately() {
        // 第一级：订单表命中但属于他人 -> 拒绝越权
        when(voucherOrderMapper.selectById(5001L))
                .thenReturn(new VoucherOrder().setId(5001L).setUserId(999L).setVoucherId(10L).setStatus(1));
        Result forbiddenOrder = orderService.querySeckillResult(5001L);
        assertFalse(forbiddenOrder.getSuccess());
        assertEquals("无权查看该订单", forbiddenOrder.getErrorMsg());

        // 第一级：本人订单已落库 -> CREATED
        when(voucherOrderMapper.selectById(5002L))
                .thenReturn(new VoucherOrder().setId(5002L).setUserId(1L).setVoucherId(10L).setStatus(1));
        SeckillResultDTO created = (SeckillResultDTO) orderService.querySeckillResult(5002L).getData();
        assertEquals(SeckillResultDTO.STATE_CREATED, created.getState());
        assertEquals(1, created.getOrderStatus());

        // 第二级：Outbox SENT -> QUEUING
        when(voucherOrderMapper.selectById(5003L)).thenReturn(null);
        SeckillOrderOutbox sentOutbox = new SeckillOrderOutbox();
        sentOutbox.setOrderId(5003L);
        sentOutbox.setUserId(1L);
        sentOutbox.setVoucherId(10L);
        sentOutbox.setStatus(SeckillOrderOutbox.STATUS_SENT);
        when(outboxService.getByOrderId(5003L)).thenReturn(sentOutbox);
        SeckillResultDTO queuing = (SeckillResultDTO) orderService.querySeckillResult(5003L).getData();
        assertEquals(SeckillResultDTO.STATE_QUEUING, queuing.getState());

        // 第二级：Outbox COMPENSATED -> FAILED + 友好原因
        SeckillOrderOutbox compOutbox = new SeckillOrderOutbox();
        compOutbox.setOrderId(5004L);
        compOutbox.setUserId(1L);
        compOutbox.setVoucherId(10L);
        compOutbox.setStatus(SeckillOrderOutbox.STATUS_COMPENSATED);
        compOutbox.setLastError("database business validation failed: STOCK_NOT_ENOUGH");
        when(outboxService.getByOrderId(5004L)).thenReturn(compOutbox);
        SeckillResultDTO failed = (SeckillResultDTO) orderService.querySeckillResult(5004L).getData();
        assertEquals(SeckillResultDTO.STATE_FAILED, failed.getState());
        assertTrue(failed.getReason().contains("已抢光"));

        // 第三级：Outbox 缺失但 Redis reservation Hash 存在
        when(outboxService.getByOrderId(5005L)).thenReturn(null);
        Map<Object, Object> resHash = new HashMap<>();
        resHash.put("userId", "1");
        resHash.put("voucherId", "10");
        resHash.put("status", "RESERVED");
        when(hashOps.entries(RedisConstants.SECKILL_RESERVATION_KEY + 5005L)).thenReturn(resHash);
        SeckillResultDTO tier3 = (SeckillResultDTO) orderService.querySeckillResult(5005L).getData();
        assertEquals(SeckillResultDTO.STATE_QUEUING, tier3.getState());
    }

    @Test
    @SuppressWarnings("unchecked")
    void claimOrdinaryVoucher_enforcesOnePerUserAndCatchesDuplicateKeyException() throws Exception {
        when(voucherMapper.selectById(7L))
                .thenReturn(new Voucher().setId(7L).setType(0).setStatus(1).setPayValue(7800L));
        when(userLock.tryLock(0, TimeUnit.SECONDS)).thenReturn(true);
        when(userLock.isHeldByCurrentThread()).thenReturn(true);
        when(redisIdWorker.nextId("order")).thenReturn(70001L, 70002L);
        when(voucherOrderMapper.selectCount(any(QueryWrapper.class))).thenReturn(0, 0);
        when(voucherOrderMapper.insert(any(VoucherOrder.class)))
                .thenReturn(1)
                .thenThrow(new DuplicateKeyException("uk_voucher_order_user_voucher"));

        // 首次购买成功
        Result first = orderService.claimOrdinaryVoucher(7L);
        assertTrue(first.getSuccess());
        assertEquals("70001", first.getData());
        verify(orderTimeoutProducer).sendTimeoutCloseSafely(70001L, 1L, 7L);

        // 并发穿过预检触发唯一索引冲突 -> F2 规则友好提示
        Result duplicate = orderService.claimOrdinaryVoucher(7L);
        assertFalse(duplicate.getSuccess());
        assertEquals("已购买过该礼遇", duplicate.getErrorMsg());
    }

    @Test
    @SuppressWarnings("unchecked")
    void fullOrderLifecycle_payGrantsCreditsIdempotentlyAndVerifyAndCancelFollowF1Rule() {
        // 1. 详情与列表返回 8 位核销码与 15m 过期时间
        VoucherOrderDTO detailDto = new VoucherOrderDTO()
                .setId(8001L).setUserId(1L).setVoucherId(1L).setStatus(2)
                .setCreateTime(fixedNow.minusMinutes(3)).setVoucherTitle("隅光手冲");
        when(voucherOrderMapper.queryOrderDetailById(8001L)).thenReturn(detailDto);
        Result detailRes = orderService.queryOrderById(8001L);
        assertTrue(detailRes.getSuccess());
        VoucherOrderDTO actualDetail = (VoucherOrderDTO) detailRes.getData();
        assertEquals(fixedNow.plusMinutes(12), actualDetail.getExpireTime());
        assertNotNull(actualDetail.getVerifyCode());
        assertEquals(8, actualDetail.getVerifyCode().length());

        Page<VoucherOrderDTO> mockPage = new Page<>(1, 10);
        mockPage.setTotal(1L);
        mockPage.setRecords(Collections.singletonList(detailDto));
        when(voucherOrderMapper.queryMyOrders(any(Page.class), eq(1L), isNull())).thenReturn(mockPage);
        Result mineRes = orderService.queryMyOrders(null, 1);
        assertEquals(1L, mineRes.getTotal());
        assertEquals(1, ((List<VoucherOrderDTO>) mineRes.getData()).size());

        // 2. 支付 CAS 1 -> 2 赠送积分，重复支付幂等不重复加积分
        VoucherOrder unpaid = new VoucherOrder().setId(8002L).setUserId(1L).setVoucherId(1L)
                .setStatus(1).setCreateTime(fixedNow.minusMinutes(2));
        VoucherOrder paid = new VoucherOrder().setId(8002L).setUserId(1L).setVoucherId(1L)
                .setStatus(2).setCreateTime(fixedNow.minusMinutes(2));
        when(voucherOrderMapper.selectById(8002L)).thenReturn(unpaid, paid);
        when(voucherMapper.selectById(1L)).thenReturn(new Voucher().setId(1L).setPayValue(6800L));
        when(voucherOrderMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(userInfoMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        assertTrue(orderService.payOrder(8002L, 3).getSuccess());
        assertTrue(orderService.payOrder(8002L, 3).getSuccess()); // 第二次幂等返回 ok
        verify(userInfoMapper, times(1)).update(isNull(), any(UpdateWrapper.class)); // 积分严格只发放一次

        // 3. 模拟核销 CAS 2 -> 3（校验 HMAC 核销码）
        String validCode = verifyCodeUtils.generateVerifyCode(8002L, 1L);
        when(voucherOrderMapper.selectById(8002L)).thenReturn(paid);
        assertFalse(orderService.verifyOrder(8002L, "WRONGCOD").getSuccess());
        when(voucherOrderMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        assertTrue(orderService.verifyOrder(8002L, validCode).getSuccess());

        // 4. 取消订单 CAS 1 -> 4（F1 规则：回补 DB 与 Redis 库存，绝不移除 seckill:order 用户抢购资格）
        VoucherOrder cancelTarget = new VoucherOrder().setId(8003L).setUserId(1L).setVoucherId(1L)
                .setStatus(1).setCreateTime(fixedNow.minusMinutes(1));
        when(voucherOrderMapper.selectById(8003L)).thenReturn(cancelTarget);
        when(voucherOrderMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(seckillVoucherMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), eq("604800"))).thenReturn(1L);

        Result cancelRes = orderService.cancelOrder(8003L);
        assertTrue(cancelRes.getSuccess());
        verify(seckillVoucherMapper).update(isNull(), any(UpdateWrapper.class));
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                eq(java.util.Arrays.asList(
                        RedisConstants.SECKILL_STOCK_KEY + 1L,
                        RedisConstants.SECKILL_ORDER_ROLLBACK_KEY + 8003L
                )),
                eq("604800")
        );
        verify(stringRedisTemplate, never()).opsForSet(); // 绝不触碰 seckill:order 集合
    }

    private long toMillis(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}
