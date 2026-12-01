# 黑马点评（RocketMQ 秒杀版）

这是基于 Java 8、Spring Boot 2.3.12、MyBatis-Plus、MySQL、Redis、Redisson 和
RocketMQ Remoting Java Client 的黑马点评项目。

## 快速启动

1. 启动 MySQL 和 Redis，并准备 `hmdp` 数据库。
2. 已有数据库先执行
   `src/main/resources/db/rocketmq-seckill-migration.sql`；不要直接覆盖已有数据。
3. 启动 RocketMQ 5.5.1 NameServer 和 Broker，默认 NameServer 为 `127.0.0.1:9876`。
4. 检查 `src/main/resources/application.yaml` 中的 MySQL、Redis 和 RocketMQ 配置。
5. 启动应用：

   ```powershell
   mvn spring-boot:run
   ```

秒杀接口仍为：

```text
POST /voucher-order/seckill/{id}
```

## 秒杀消息架构

秒杀请求通过 Redis Lua 原子预占库存和用户资格，先写 MySQL Outbox，再由
RocketMQ 同步 Producer 发送 `hmdp-seckill-order-topic`。Consumer 调用独立的
`VoucherOrderTransactionService` 完成 MySQL 库存扣减和订单创建，并使用 orderId、
数据库唯一索引和幂等 Redis 补偿处理重复消息、发送超时、重试和宕机恢复。

本项目采用“至少一次投递 + 业务幂等 + 补偿恢复”，不宣称严格端到端 Exactly Once。

完整的架构、迁移、Windows 启动、测试和排错步骤见：

