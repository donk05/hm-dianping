-- KEYS[1] = seckill:stock:{voucherId}
-- KEYS[2] = seckill:order:{voucherId}
-- KEYS[3] = seckill:reservation:{orderId}
-- ARGV[1] = userId
-- ARGV[2] = compensateTime
-- ARGV[3] = removeUserQualification，1 表示移除本次资格，0 表示保留已有资格

local status = redis.call('hget', KEYS[3], 'status')

-- 没有预占记录，或已经完成/补偿过，都不能再次增加库存。
if (status == false or status == 'COMPLETED' or status == 'COMPENSATED') then
    return 0
end

local storedUserId = redis.call('hget', KEYS[3], 'userId')
if (storedUserId ~= ARGV[1]) then
    return -1
end

redis.call('incrby', KEYS[1], 1)
if (ARGV[3] == '1') then
    redis.call('srem', KEYS[2], ARGV[1])
else
    -- MySQL 已有该用户订单时，Redis 资格应继续代表已有订单。
    redis.call('sadd', KEYS[2], ARGV[1])
end
redis.call('hset', KEYS[3],
        'status', 'COMPENSATED',
        'compensatedAt', ARGV[2])

return 1
