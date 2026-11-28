-- RocketMQ 秒杀改造迁移脚本。
-- 不删除业务数据；执行 ALTER 前请先检查重复数据和索引是否已存在。

-- 1. 先检查当前订单表是否已经存在重复的一人一单数据。
SELECT user_id, voucher_id, COUNT(*) AS duplicate_count
FROM tb_voucher_order
GROUP BY user_id, voucher_id
HAVING COUNT(*) > 1;

-- 只有上面的查询无结果，且下面的索引查询没有返回同名索引后，才执行 ALTER。
SELECT INDEX_NAME
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'tb_voucher_order'
  AND index_name = 'uk_voucher_order_user_voucher';

-- 若上面的重复数据查询无结果、索引查询也无结果，再执行唯一索引变更。
ALTER TABLE tb_voucher_order
    ADD UNIQUE KEY uk_voucher_order_user_voucher (user_id, voucher_id);

-- 2. 可靠消息 Outbox 表。
CREATE TABLE IF NOT EXISTS tb_seckill_order_outbox (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    order_id BIGINT NOT NULL COMMENT '秒杀订单业务 ID，也是 MQ Key',
    user_id BIGINT UNSIGNED NOT NULL COMMENT '用户 ID',
    voucher_id BIGINT UNSIGNED NOT NULL COMMENT '优惠券 ID',
    status TINYINT NOT NULL DEFAULT 0 COMMENT '0创建 1预占 2发送中 3已发送 4完成 5拒绝 6已补偿 7死信 8补偿中',
    retry_count INT NOT NULL DEFAULT 0 COMMENT '发送/恢复重试次数',
    next_retry_time DATETIME NULL COMMENT '下次处理时间',
    last_error VARCHAR(1000) NULL COMMENT '最近一次错误',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_seckill_outbox_order_id (order_id),
    KEY idx_seckill_outbox_status_retry (status, next_retry_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 3. 若唯一索引已经存在，请跳过 ALTER，避免重复执行失败。
