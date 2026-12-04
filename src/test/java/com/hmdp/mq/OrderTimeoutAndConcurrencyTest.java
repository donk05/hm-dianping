package com.hmdp.mq;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hmdp.config.RocketMQProperties;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.Voucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillVoucherMapper;
import com.hmdp.mapper.VoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.impl.OrderStockRestoreService;
import com.hmdp.service.impl.SeckillOrderOutboxService;
import com.hmdp.service.impl.VoucherOrderTransactionService;
import com.hmdp.utils.SeckillCompensationUtils;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderTimeoutAndConcurrencyTest {

    private ObjectMapper objectMapper;
    private RocketMQProperties properties;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        properties = new RocketMQProperties();
        properties.setTopic("hmdp-seckill-order-topic");
        properties.setTimeoutTopic("hmdp-seckill-order-topic");
        properties.setTimeoutTag("ORDER_TIMEOUT_CLOSE");
        properties.setOrderPayTimeoutMinutes(15L);
        properties.setSendTimeout(3000);
    }

    @Test
    void orderTimeoutProducer_setsRocketMq5DeliverTimeMsAtPlus15Minutes() throws Exception {
        DefaultMQProducer mqProducer = mock(DefaultMQProducer.class);
        SendResult okResult = mock(SendResult.class);
        when(okResult.getSendStatus()).thenReturn(SendStatus.SEND_OK);
        when(mqProducer.send(any(Message.class), eq(3000L))).thenReturn(okResult);

        long baseEpochMs = 1_765_000_000_000L;
        OrderTimeoutProducer producer = new OrderTimeoutProducer() {
            @Override
            protected long currentTimeMillis() {
                return baseEpochMs;
            }
        };
        ReflectionTestUtils.setField(producer, "mqProducer", mqProducer);
        ReflectionTestUtils.setField(producer, "properties", properties);
        ReflectionTestUtils.setField(producer, "objectMapper", objectMapper);

        producer.sendTimeoutCloseMessage(99001L, 1L, 10L);

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(mqProducer).send(captor.capture(), eq(3000L));
        Message sent = captor.getValue();
        assertEquals("ORDER_TIMEOUT_CLOSE", sent.getTags());
        assertEquals("timeout-99001", sent.getKeys());
        assertEquals(baseEpochMs + TimeUnit.MINUTES.toMillis(15), sent.getDeliverTimeMs());
    }

    @Test
    void seckillOrderConsumer_registers15MinTimeoutAfterCommitAndCompensatesInvalidWindow() throws Exception {
        VoucherOrderTransactionService txService = mock(VoucherOrderTransactionService.class);
        SeckillOrderOutboxService outboxService = mock(SeckillOrderOutboxService.class);
        SeckillCompensationUtils compensationUtils = mock(SeckillCompensationUtils.class);
        OrderTimeoutProducer timeoutProducer = mock(OrderTimeoutProducer.class);
        RedissonClient redissonClient = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock(0, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        SeckillOrderConsumer consumer = new SeckillOrderConsumer();
        ReflectionTestUtils.setField(consumer, "objectMapper", objectMapper);
        ReflectionTestUtils.setField(consumer, "transactionService", txService);
        ReflectionTestUtils.setField(consumer, "outboxService", outboxService);
        ReflectionTestUtils.setField(consumer, "compensationUtils", compensationUtils);
        ReflectionTestUtils.setField(consumer, "orderTimeoutProducer", timeoutProducer);
        ReflectionTestUtils.setField(consumer, "redissonClient", redissonClient);
        ReflectionTestUtils.setField(consumer, "properties", properties);

        SeckillOrderMessage msg = new SeckillOrderMessage();
        msg.setOrderId(30001L);
        msg.setUserId(1L);
        msg.setVoucherId(10L);
        msg.setCreateTime(LocalDateTime.now());

        MessageExt ext = new MessageExt();
        ext.setBody(objectMapper.writeValueAsBytes(msg));

        // 1. CREATED -> 标记 Redis 完成并投递 15min 定时关单
        when(txService.createOrder(any(SeckillOrderMessage.class)))
                .thenReturn(VoucherOrderTransactionService.ConsumeResult.CREATED);
        assertEquals(
                ConsumeConcurrentlyStatus.CONSUME_SUCCESS,
                consumer.consumeMessage(Collections.singletonList(ext), mock(ConsumeConcurrentlyContext.class))
        );
        verify(compensationUtils).markCompleted(any(SeckillOrderMessage.class));
        verify(timeoutProducer).sendTimeoutCloseSafely(30001L, 1L, 10L);

        // 2. VOUCHER_INVALID -> 触发二次校验补偿并释放预占资格
        when(txService.createOrder(any(SeckillOrderMessage.class)))
                .thenReturn(VoucherOrderTransactionService.ConsumeResult.VOUCHER_INVALID);
        assertEquals(
                ConsumeConcurrentlyStatus.CONSUME_SUCCESS,
                consumer.consumeMessage(Collections.singletonList(ext), mock(ConsumeConcurrentlyContext.class))
        );
        verify(compensationUtils).compensate(any(SeckillOrderMessage.class));
        verify(outboxService).markCompensated(eq(30001L), contains("VOUCHER_INVALID"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void timeoutConsumerAndScheduledSweep_closeUnpaidOrdersAndRetryFailedRedisRestores() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        OrderStockRestoreService restoreService = new OrderStockRestoreService();
        ReflectionTestUtils.setField(restoreService, "stringRedisTemplate", redis);

        // 第一次 Redis 异常进入内存待重试队列，第二次恢复正常
        when(redis.execute(any(RedisScript.class), anyList(), eq("604800")))
                .thenThrow(new RuntimeException("Redis blip"))
                .thenReturn(1L);

        assertFalse(restoreService.tryRestoreRedisStock(40001L, 10L));
        assertEquals(1, restoreService.getPendingCount());

        VoucherOrderMapper orderMapper = mock(VoucherOrderMapper.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherOrderTransactionService txService = new VoucherOrderTransactionService();
        ReflectionTestUtils.setField(txService, "voucherOrderMapper", orderMapper);
        ReflectionTestUtils.setField(txService, "seckillVoucherMapper", svMapper);
        ReflectionTestUtils.setField(txService, "orderStockRestoreService", restoreService);

        when(orderMapper.selectList(any(QueryWrapper.class))).thenReturn(Collections.singletonList(
                new VoucherOrder().setId(40002L).setUserId(2L).setVoucherId(10L).setStatus(1)
        ));
        when(orderMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        when(svMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);

        OrderTimeoutRecovery recovery = new OrderTimeoutRecovery();
        ReflectionTestUtils.setField(recovery, "voucherOrderMapper", orderMapper);
        ReflectionTestUtils.setField(recovery, "transactionService", txService);
        ReflectionTestUtils.setField(recovery, "orderStockRestoreService", restoreService);
        ReflectionTestUtils.setField(recovery, "properties", properties);

        int closed = recovery.scanAndCloseExpiredOrders();
        assertEquals(1, closed);
        assertEquals(0, restoreService.getPendingCount()); // 待重试队列已被清空

        // 验证 OrderTimeoutConsumer 消费已支付订单时 CAS 返回 0，不会误回补库存
        reset(svMapper);
        when(orderMapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(0);
        OrderTimeoutConsumer timeoutConsumer = new OrderTimeoutConsumer();
        ReflectionTestUtils.setField(timeoutConsumer, "objectMapper", objectMapper);
        ReflectionTestUtils.setField(timeoutConsumer, "voucherOrderMapper", orderMapper);
        ReflectionTestUtils.setField(timeoutConsumer, "transactionService", txService);

        MessageExt paidTimeoutExt = new MessageExt();
        paidTimeoutExt.setBody(objectMapper.writeValueAsBytes(
                new OrderTimeoutMessage(40003L, 3L, 10L, System.currentTimeMillis())
        ));
        assertEquals(
                ConsumeConcurrentlyStatus.CONSUME_SUCCESS,
                timeoutConsumer.consumeMessage(Collections.singletonList(paidTimeoutExt), mock(ConsumeConcurrentlyContext.class))
        );
        verify(svMapper, never()).update(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void highConcurrencySimulation_guaranteesZeroOversellOnePerUserAndF1CancelRule() throws Exception {
        final int initialStock = 5;
        final AtomicInteger dbStock = new AtomicInteger(initialStock);
        final Set<Long> qualifiedUsersInRedis = ConcurrentHashMap.newKeySet();
        final ConcurrentHashMap<Long, VoucherOrder> dbOrdersByUser = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, VoucherOrder> dbOrdersById = new ConcurrentHashMap<>();
        final AtomicLong idGen = new AtomicLong(90000L);

        VoucherOrderMapper orderMapper = mock(VoucherOrderMapper.class);
        SeckillVoucherMapper svMapper = mock(SeckillVoucherMapper.class);
        VoucherMapper vMapper = mock(VoucherMapper.class);
        SeckillOrderOutboxService outboxService = mock(SeckillOrderOutboxService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);

        LocalDateTime now = LocalDateTime.now();
        when(vMapper.selectById(1L)).thenReturn(new Voucher().setId(1L).setType(1).setStatus(1));
        when(svMapper.selectById(1L)).thenReturn(new SeckillVoucher()
                .setVoucherId(1L).setStock(initialStock).setInitStock(initialStock)
                .setBeginTime(now.minusHours(1)).setEndTime(now.plusHours(1)));
        when(outboxService.markCompleted(anyLong())).thenReturn(true);

        when(orderMapper.selectById(anyLong())).thenAnswer(inv -> dbOrdersById.get(inv.<Long>getArgument(0)));
        when(orderMapper.selectCount(any(QueryWrapper.class))).thenReturn(0);
        when(svMapper.update(isNull(), any(UpdateWrapper.class))).thenAnswer(inv -> {
            UpdateWrapper<SeckillVoucher> uw = inv.getArgument(1);
            String sqlSet = uw.getSqlSet();
            if (sqlSet != null && sqlSet.contains("stock + 1")) {
                dbStock.incrementAndGet();
                return 1;
            }
            while (true) {
                int cur = dbStock.get();
                if (cur <= 0) {
                    return 0;
                }
                if (dbStock.compareAndSet(cur, cur - 1)) {
                    return 1;
                }
            }
        });
        when(orderMapper.insert(any(VoucherOrder.class))).thenAnswer(inv -> {
            VoucherOrder order = inv.getArgument(0);
            VoucherOrder prev = dbOrdersByUser.putIfAbsent(order.getUserId(), order);
            if (prev != null) {
                // 模拟 uk_voucher_order_user_voucher 唯一索引回滚库存
                dbStock.incrementAndGet();
                return 0;
            }
            dbOrdersById.put(order.getId(), order);
            return 1;
        });
        final AtomicLong cancelTargetUserRef = new AtomicLong(-1L);
        when(orderMapper.update(isNull(), any(UpdateWrapper.class))).thenAnswer(inv -> {
            long targetUid = cancelTargetUserRef.get();
            VoucherOrder targetOrder = dbOrdersByUser.get(targetUid);
            if (targetOrder != null && Integer.valueOf(1).equals(targetOrder.getStatus())) {
                targetOrder.setStatus(4);
                return 1;
            }
            return 0;
        });

        OrderStockRestoreService restoreService = new OrderStockRestoreService();
        ReflectionTestUtils.setField(restoreService, "stringRedisTemplate", redis);
        when(redis.execute(any(RedisScript.class), anyList(), eq("604800"))).thenReturn(1L);

        VoucherOrderTransactionService txService = new VoucherOrderTransactionService();
        ReflectionTestUtils.setField(txService, "voucherOrderMapper", orderMapper);
        ReflectionTestUtils.setField(txService, "seckillVoucherMapper", svMapper);
        ReflectionTestUtils.setField(txService, "voucherMapper", vMapper);
        ReflectionTestUtils.setField(txService, "outboxService", outboxService);
        ReflectionTestUtils.setField(txService, "orderStockRestoreService", restoreService);

        // 构造 40 个并发任务：用户 1 恶意连发 10 次 + 用户 2..31 各发 1 次，争抢 5 份库存
        List<Long> requestUsers = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            requestUsers.add(1L);
        }
        for (long uid = 2L; uid <= 31L; uid++) {
            requestUsers.add(uid);
        }

        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneGate = new CountDownLatch(requestUsers.size());
        AtomicInteger createdTotal = new AtomicInteger(0);

        for (Long uid : requestUsers) {
            pool.submit(() -> {
                try {
                    startGate.await();
                    // 模拟同一用户级锁串行 + DB 事务防超卖
                    if (!qualifiedUsersInRedis.add(uid)) {
                        return;
                    }
                    SeckillOrderMessage msg = new SeckillOrderMessage();
                    msg.setOrderId(idGen.incrementAndGet());
                    msg.setUserId(uid);
                    msg.setVoucherId(1L);
                    msg.setCreateTime(now);
                    VoucherOrderTransactionService.ConsumeResult res = txService.createOrder(msg);
                    if (res == VoucherOrderTransactionService.ConsumeResult.CREATED) {
                        createdTotal.incrementAndGet();
                    } else {
                        qualifiedUsersInRedis.remove(uid);
                    }
                } catch (Exception ignored) {
                } finally {
                    doneGate.countDown();
                }
            });
        }

        startGate.countDown();
        assertTrue(doneGate.await(10, TimeUnit.SECONDS));
        pool.shutdown();

        // 核心不变量：零超卖、订单数严格等于 5、一人一单
        assertEquals(5, createdTotal.get());
        assertEquals(0, dbStock.get());
        assertEquals(5, dbOrdersByUser.size());

        // 验证 F1 规则：任取一位抢购成功用户取消未支付订单后，库存回补为 1，但该用户资格不恢复无法再买，新用户 99 可成功买走该回补库存
        VoucherOrder winnerOrder = dbOrdersByUser.values().iterator().next();
        assertNotNull(winnerOrder);
        Long winnerUserId = winnerOrder.getUserId();
        cancelTargetUserRef.set(winnerUserId);
        assertTrue(txService.cancelOrCloseOrder(winnerOrder.getId(), winnerUserId, 1L));
        assertEquals(1, dbStock.get());
        assertTrue(qualifiedUsersInRedis.contains(winnerUserId)); // 抢购资格集合保留已取消用户，禁止二次抢购

        SeckillOrderMessage user99Msg = new SeckillOrderMessage();
        user99Msg.setOrderId(idGen.incrementAndGet());
        user99Msg.setUserId(99L);
        user99Msg.setVoucherId(1L);
        user99Msg.setCreateTime(now);
        assertEquals(VoucherOrderTransactionService.ConsumeResult.CREATED, txService.createOrder(user99Msg));
        assertEquals(0, dbStock.get());
    }
}
