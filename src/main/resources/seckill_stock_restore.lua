-- 取消订单 / 超时关单专用幂等 Redis 库存回补脚本（严格遵循 F1 规则：只回补库存，不恢复 seckill:order 用户抢购资格）
-- KEYS[1] = seckill:stock:{voucherId}
-- KEYS[2] = seckill:order:rollback:{orderId}
-- ARGV[1] = ttlSeconds (防重标记保留时长)
if (redis.call('setnx', KEYS[2], '1') == 0) then
    return 0
end
redis.call('expire', KEYS[2], tonumber(ARGV[1]))
if (redis.call('exists', KEYS[1]) == 1) then
    redis.call('incrby', KEYS[1], 1)
end
return 1
