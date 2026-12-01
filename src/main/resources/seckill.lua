-- 1. 参数：优惠券 ID、用户 ID、订单 ID、预占创建时间
local voucherId = ARGV[1]
local userId = ARGV[2]
local orderId = ARGV[3]
local createdAt = ARGV[4]

-- 2. Redis Key
local stockKey = 'seckill:stock:' .. voucherId
local orderKey = 'seckill:order:' .. voucherId
local reservationKey = 'seckill:reservation:' .. orderId

-- 3. 资格校验
local stock = redis.call('get', stockKey)
if (stock == false or tonumber(stock) == nil or tonumber(stock) <= 0) then
    return 1
end

if (redis.call('sismember', orderKey, userId) == 1) then
    return 2
end

-- 防止同一个订单号重复预占
if (redis.call('exists', reservationKey) == 1) then
    return 3
end

-- 4. 原子预扣库存、记录用户资格和订单预占信息
redis.call('incrby', stockKey, -1)
redis.call('sadd', orderKey, userId)
redis.call('hset', reservationKey,
        'orderId', orderId,
        'userId', userId,
        'voucherId', voucherId,
        'status', 'RESERVED',
        'createdAt', createdAt)

-- 当前脚本不再写 Redis Stream；消息由 Java Producer 发送到 RocketMQ。
return 0
