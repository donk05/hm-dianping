package com.hmdp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillOrderOutboxMapper;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VoucherDropsServiceTest {

    private VoucherMapper voucherMapper;
    private VoucherOrderMapper voucherOrderMapper;
    private SeckillOrderOutboxMapper outboxMapper;
    private ISeckillVoucherService seckillVoucherService;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOps;
    private HashOperations<String, Object, Object> hashOps;
    private VoucherServiceImpl voucherService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        voucherMapper = mock(VoucherMapper.class);
        voucherOrderMapper = mock(VoucherOrderMapper.class);
        outboxMapper = mock(SeckillOrderOutboxMapper.class);
        seckillVoucherService = mock(ISeckillVoucherService.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        hashOps = mock(HashOperations.class);

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOps);
        when(stringRedisTemplate.opsForHash()).thenReturn(hashOps);

        voucherService = new VoucherServiceImpl();
        ReflectionTestUtils.setField(voucherService, "baseMapper", voucherMapper);
        ReflectionTestUtils.setField(voucherService, "voucherOrderMapper", voucherOrderMapper);
        ReflectionTestUtils.setField(voucherService, "seckillOrderOutboxMapper", outboxMapper);
        ReflectionTestUtils.setField(voucherService, "seckillVoucherService", seckillVoucherService);
        ReflectionTestUtils.setField(voucherService, "stringRedisTemplate", stringRedisTemplate);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    @SuppressWarnings("unchecked")
    void queryDrops_filtersLiveUpcomingEndedAndRefreshesStockAndUserClaimStatus() {
        LocalDateTime now = LocalDateTime.now();
        Voucher liveSeckill = new Voucher().setId(1L).setShopId(1L).setTitle("在售秒杀券")
                .setType(1).setStatus(1).setStock(50).setInitStock(100)
                .setBeginTime(now.minusHours(2)).setEndTime(now.plusHours(10));
        Voucher soldOutLiveSeckill = new Voucher().setId(2L).setShopId(3L).setTitle("售罄秒杀券")
                .setType(1).setStatus(1).setStock(10).setInitStock(60)
                .setBeginTime(now.minusHours(3)).setEndTime(now.plusHours(8));
        Voucher upcomingSeckill = new Voucher().setId(3L).setShopId(5L).setTitle("即将开售券")
                .setType(1).setStatus(1).setStock(40).setInitStock(40)
                .setBeginTime(now.plusHours(4)).setEndTime(now.plusHours(48));
        Voucher endedSeckill = new Voucher().setId(4L).setShopId(7L).setTitle("已结束秒杀券")
                .setType(1).setStatus(1).setStock(5).setInitStock(50)
                .setBeginTime(now.minusHours(24)).setEndTime(now.minusHours(1));
        Voucher ordinaryFeatured = new Voucher().setId(7L).setShopId(9L).setTitle("日常百元代金券")
                .setType(0).setStatus(1).setPayValue(7800L).setActualValue(10000L);

        when(voucherMapper.queryAllDropVouchers()).thenReturn(Arrays.asList(
                liveSeckill, soldOutLiveSeckill, upcomingSeckill, endedSeckill, ordinaryFeatured
        ));
        when(valueOps.multiGet(anyList())).thenReturn(Arrays.asList("23", "0", "40", "5"));

        UserDTO user = new UserDTO();
        user.setId(1L);
        UserHolder.saveUser(user);

        VoucherOrder claimedOrder = new VoucherOrder().setId(9001L).setUserId(1L).setVoucherId(1L).setStatus(2);
        when(voucherOrderMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(Collections.singletonList(claimedOrder));
        SeckillOrderOutbox queuingOutbox = new SeckillOrderOutbox();
        queuingOutbox.setOrderId(9002L);
        queuingOutbox.setUserId(1L);
        queuingOutbox.setVoucherId(2L);
        queuingOutbox.setStatus(SeckillOrderOutbox.STATUS_SENT);
        when(outboxMapper.selectList(any(QueryWrapper.class)))
                .thenReturn(Collections.singletonList(queuingOutbox));

        Result liveRes = voucherService.queryDrops("live");
        List<Voucher> liveItems = (List<Voucher>) liveRes.getData();
        // live 包含：有库存秒杀(1L) -> 日常普通券(7L) -> 售罄秒杀(2L)
        assertEquals(3, liveItems.size());
        assertEquals(1L, liveItems.get(0).getId());
        assertEquals(23, liveItems.get(0).getStock());
        assertTrue(liveItems.get(0).getClaimed());
        assertEquals(9001L, liveItems.get(0).getUserOrderId());
        assertEquals(2, liveItems.get(0).getUserOrderStatus());

        assertEquals(7L, liveItems.get(1).getId());
        assertFalse(liveItems.get(1).getClaimed());

        assertEquals(2L, liveItems.get(2).getId());
        assertEquals(0, liveItems.get(2).getStock());
        assertEquals(9002L, liveItems.get(2).getUserOrderId());
        assertEquals(0, liveItems.get(2).getUserOrderStatus()); // 排队中标记

        Result upcomingRes = voucherService.queryDrops("upcoming");
        List<Voucher> upcomingItems = (List<Voucher>) upcomingRes.getData();
        assertEquals(1, upcomingItems.size());
        assertEquals(3L, upcomingItems.get(0).getId());

        Result endedRes = voucherService.queryDrops("ended");
        List<Voucher> endedItems = (List<Voucher>) endedRes.getData();
        assertEquals(1, endedItems.size());
        assertEquals(4L, endedItems.get(0).getId());

        Result allRes = voucherService.queryDrops("all");
        assertEquals(5, ((List<Voucher>) allRes.getData()).size());
    }

    @Test
    void addSeckillVoucher_writesBothStockKeyAndMetaHashToRedis() {
        VoucherServiceImpl spyService = spy(voucherService);
        doAnswer(inv -> {
            Voucher v = inv.getArgument(0);
            v.setId(88L);
            return true;
        }).when(spyService).save(any(Voucher.class));

        Voucher v = new Voucher()
                .setShopId(1L)
                .setTitle("新品限量秒杀")
                .setPayValue(5000L)
                .setActualValue(10000L)
                .setStock(30)
                .setInitStock(30)
                .setBeginTime(LocalDateTime.now())
                .setEndTime(LocalDateTime.now().plusDays(1));

        spyService.addSeckillVoucher(v);

        verify(valueOps).set(RedisConstants.SECKILL_STOCK_KEY + 88L, "30");
        verify(hashOps).putAll(eq(RedisConstants.SECKILL_META_KEY + 88L), anyMap());
    }
}
