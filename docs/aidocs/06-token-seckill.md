# 06. Token 秒杀

## 模块目标

实现一个可展示高并发设计的 Token 秒杀活动。核心技术点是 Redis Lua 原子扣库存、Kafka 异步创建订单、防重复消费和订单状态轮询。

## 用户需求

- 用户进入 Token 页面能看到当前活动、库存、倒计时。
- 用户点击领取后，不能重复领取。
- 库存不能超卖。
- 高并发下接口不能压垮 MySQL。
- Kafka 开启时，领取接口快速返回 PROCESSING，前端轮询订单状态。
- Kafka 关闭时，开发环境仍可本地直接完成订单。

## 当前接口

- `GET /api/token-events/current`
- `POST /api/token-events/{id}/claim`
- `GET /api/token-orders/{id}`
- `GET /api/users/me/tokens`

## 主要代码

- `TokenEventController`
- `TokenOrderController`
- `UserTokenController`
- `TokenEventServiceImpl`
- `TokenClaimConsumer`
- `EventDeduplicator`
- `RedisRateLimiter`

## 数据表

- `token_event`
- `token_order`
- `user_token_log`
- `processed_event`

## Redis Key

- `token:event:stock:{eventId}`
- `token:event:users:{eventId}`
- `rate:token:claim:{eventId}:{userId}`

## 秒杀流程

```text
POST /api/token-events/{id}/claim
  -> 校验用户
  -> RedisRateLimiter 限流
  -> 校验活动时间和状态
  -> 查询是否已有订单
  -> syncRedisStock
  -> Redis Lua:
       1. 判断用户是否领取过
       2. 判断库存是否大于 0
       3. DECR 库存
       4. SADD 用户集合
  -> Kafka 开启:
       发送 token-claim-topic
       创建 PROCESSING 订单
  -> Kafka 关闭:
       直接 confirmClaim
```

## Lua 语义

返回值：

- `1`：领取资格成功，已扣 Redis 库存。
- `2`：用户已领取过。
- `0`：库存不足。

这个 Lua 脚本保证库存检查、扣减、用户标记在 Redis 内原子完成。

## 异步订单

Kafka 开启时：

```text
TokenEventServiceImpl.claim
  -> kafkaTemplate.send(token-claim-topic)
  -> createProcessingOrder

TokenClaimConsumer.handle
  -> EventDeduplicator.tryMarkProcessed
  -> TokenEventServiceImpl.confirmClaim
  -> token_order SUCCESS
  -> user_token_log
```

`processed_event` 用于消费幂等，避免同一 Kafka 消息重复创建订单。

## 当前边界

- Redis 扣减成功后，如果 Kafka 长时间失败，需要补偿机制把 Redis 库存和用户集合回滚或补发消息。
- `PROCESSING` 订单需要超时扫描任务。
- 当前订单轮询接口是查订单 ID，没有按 requestId 查询的接口。
- 活动管理接口还不完整，默认活动由后端自动创建。

## AI 续写注意事项

- 不要把库存扣减放到 MySQL 行锁作为主路径，否则秒杀演示点会变弱。
- Redis Lua 成功后，必须保证后续消息至少一次投递或有补偿。
- Kafka 消费端必须幂等。
- 前端领取后应轮询订单状态，不要假设立即成功。

## 后续任务

- 活动创建/编辑/上下线管理端接口。
- requestId 查询订单。
- PROCESSING 超时补偿任务。
- Redis 和 MySQL 库存定期校准。
- Kafka 失败时的本地 outbox 兜底。

