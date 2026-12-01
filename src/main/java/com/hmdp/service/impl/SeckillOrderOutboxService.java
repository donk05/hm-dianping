package com.hmdp.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.entity.SeckillOrderOutbox;
import com.hmdp.mapper.SeckillOrderOutboxMapper;
import com.hmdp.mq.SeckillOrderMessage;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

@Service
public class SeckillOrderOutboxService
        extends ServiceImpl<SeckillOrderOutboxMapper, SeckillOrderOutbox> {

    public boolean createPending(SeckillOrderMessage message) {
        SeckillOrderOutbox outbox = new SeckillOrderOutbox();
        outbox.setOrderId(message.getOrderId());
        outbox.setUserId(message.getUserId());
        outbox.setVoucherId(message.getVoucherId());
        outbox.setStatus(SeckillOrderOutbox.STATUS_CREATED);
        outbox.setRetryCount(0);
        outbox.setNextRetryTime(LocalDateTime.now());
        return save(outbox);
    }

    public SeckillOrderOutbox getByOrderId(Long orderId) {
        return query().eq("order_id", orderId).one();
    }

    public List<SeckillOrderOutbox> findRecoverable(int limit) {
        return query()
                .in("status", Arrays.asList(
                        SeckillOrderOutbox.STATUS_CREATED,
                        SeckillOrderOutbox.STATUS_RESERVED,
                        SeckillOrderOutbox.STATUS_SENDING,
                        SeckillOrderOutbox.STATUS_SENT,
                        SeckillOrderOutbox.STATUS_COMPENSATING
                ))
                .orderByAsc("id")
                .last("LIMIT " + limit)
                .list();
    }

    public boolean markReserved(Long orderId) {
        return updateByOrderId(orderId,
                new int[]{
                        SeckillOrderOutbox.STATUS_CREATED,
                        SeckillOrderOutbox.STATUS_SENDING
                },
                SeckillOrderOutbox.STATUS_RESERVED,
                LocalDateTime.now(),
                null);
    }

    /** 只有一个线程可以把 RESERVED 记录认领为 SENDING。 */
    public boolean tryClaimSending(Long orderId) {
        LocalDateTime now = LocalDateTime.now();
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .eq("status", SeckillOrderOutbox.STATUS_RESERVED)
                        .and(wrapper -> wrapper.isNull("next_retry_time")
                                .or()
                                .le("next_retry_time", now))
                        .set("status", SeckillOrderOutbox.STATUS_SENDING)
                        .set("updated_at", now)
        ) == 1;
    }

    public boolean resetStaleSending(Long orderId, LocalDateTime deadline) {
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .eq("status", SeckillOrderOutbox.STATUS_SENDING)
                        .le("updated_at", deadline)
                        .set("status", SeckillOrderOutbox.STATUS_RESERVED)
                        .set("next_retry_time", LocalDateTime.now())
                        .set("updated_at", LocalDateTime.now())
        ) == 1;
    }

    public boolean markSent(Long orderId) {
        return updateStatus(orderId,
                SeckillOrderOutbox.STATUS_SENDING,
                SeckillOrderOutbox.STATUS_SENT,
                null,
                null);
    }

    /**
     * SENT 记录在消息确认后仍可能因为 Consumer 长时间不可用而没有订单。
     * 超过租约后退回 RESERVED，由恢复任务按 orderId 幂等重发。
     */
    public boolean resetStaleSent(Long orderId, LocalDateTime deadline) {
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .eq("status", SeckillOrderOutbox.STATUS_SENT)
                        .le("updated_at", deadline)
                        .set("status", SeckillOrderOutbox.STATUS_RESERVED)
                        .set("next_retry_time", LocalDateTime.now())
                        .setSql("retry_count = retry_count + 1")
                        .set("last_error", "SENT lease expired; reconcile and resend")
                        .set("updated_at", LocalDateTime.now())
        ) == 1;
    }

    public boolean markRetry(Long orderId, int retryCount,
                             LocalDateTime nextRetryTime, String error) {
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .eq("status", SeckillOrderOutbox.STATUS_SENDING)
                        .set("status", SeckillOrderOutbox.STATUS_RESERVED)
                        .set("retry_count", retryCount)
                        .set("next_retry_time", nextRetryTime)
                        .set("last_error", truncate(error))
                        .set("updated_at", LocalDateTime.now())
        ) == 1;
    }

    public boolean markRejected(Long orderId, String error) {
        return updateStatus(orderId,
                SeckillOrderOutbox.STATUS_CREATED,
                SeckillOrderOutbox.STATUS_REJECTED,
                error,
                null);
    }

    public boolean markCompleted(Long orderId) {
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .notIn("status", Arrays.asList(
                                SeckillOrderOutbox.STATUS_REJECTED,
                                SeckillOrderOutbox.STATUS_COMPENSATED,
                                SeckillOrderOutbox.STATUS_DEAD
                        ))
                        .set("status", SeckillOrderOutbox.STATUS_COMPLETED)
                        .set("next_retry_time", null)
                        .set("updated_at", LocalDateTime.now())
        ) == 1;
    }

    public boolean markCompensated(Long orderId, String error) {
        return updateTerminal(orderId,
                SeckillOrderOutbox.STATUS_COMPENSATED, error);
    }

    public boolean markDead(Long orderId, String error) {
        return updateTerminal(orderId,
                SeckillOrderOutbox.STATUS_DEAD, error);
    }

    public boolean markCompensating(Long orderId, String error) {
        return updateTerminal(orderId,
                SeckillOrderOutbox.STATUS_COMPENSATING, error);
    }

    private boolean updateStatus(Long orderId, int from, int to,
                                 String error, LocalDateTime nextRetryTime) {
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .eq("status", from)
                        .set("status", to)
                        .set("last_error", truncate(error))
                        .set("next_retry_time", nextRetryTime)
                        .set("updated_at", LocalDateTime.now())
        ) == 1;
    }

    private boolean updateTerminal(Long orderId, int status, String error) {
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .notIn("status", Arrays.asList(
                                SeckillOrderOutbox.STATUS_COMPLETED,
                                SeckillOrderOutbox.STATUS_REJECTED,
                                SeckillOrderOutbox.STATUS_COMPENSATED,
                                SeckillOrderOutbox.STATUS_DEAD
                        ))
                        .set("status", status)
                        .set("last_error", truncate(error))
                        .set("next_retry_time", null)
                        .set("updated_at", LocalDateTime.now())
        ) == 1;
    }

    private boolean updateByOrderId(Long orderId, int[] fromStatuses,
                                    int toStatus, LocalDateTime nextRetryTime,
                                    String error) {
        return getBaseMapper().update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SeckillOrderOutbox>()
                        .eq("order_id", orderId)
                        .in("status", Arrays.asList(
                                fromStatuses[0], fromStatuses[1]
                        ))
                        .set("status", toStatus)
                        .set("next_retry_time", nextRetryTime)
                        .set("last_error", truncate(error))
                        .set("updated_at", LocalDateTime.now())
        ) == 1;
    }

    private String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 1000 ? error : error.substring(0, 1000);
    }
}
