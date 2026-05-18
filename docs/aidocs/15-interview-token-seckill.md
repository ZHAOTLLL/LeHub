# 15. 面试专题：Token 秒杀模块

## 简历对应描述

使用 Redis Lua 脚本完成库存校验、扣减和用户领取标记的原子操作，结合 Kafka 异步创建订单、唯一索引和订单状态轮询，避免超卖和重复领取。

## 需求目标

Token 秒杀模拟高并发领取场景，重点解决：

- 高并发下不能超卖。
- 同一用户不能重复领取。
- 接口不能同步阻塞在数据库写订单上。
- 用户提交后可以轮询订单状态。
- Kafka 重复消费不能产生重复订单。

## 核心代码路径

- `TokenEventController`
- `TokenEventServiceImpl`
- `TokenClaimConsumer`
- `TokenOrderController`
- `TokenEvent`
- `TokenOrder`
- `UserTokenLog`
- `RedisRateLimiter`

## Redis Key 设计

```text
token:event:stock:{eventId}
token:event:users:{eventId}
```

含义：

- `token:event:stock:{eventId}`：活动剩余库存。
- `token:event:users:{eventId}`：已经领取过的用户集合。

这两个 key 会被 Lua 脚本同时操作，保证库存和用户标记一致。

## Lua 原子脚本

核心脚本在 `TokenEventServiceImpl`：

```java
private static final DefaultRedisScript<Long> CLAIM_SCRIPT = new DefaultRedisScript<>("""
        -- KEYS[1] = token:event:stock:{eventId}，库存 key
        -- KEYS[2] = token:event:users:{eventId}，已领取用户集合 key
        -- ARGV[1] = 当前领取用户 userId

        -- 1. 如果用户已经在领取集合里，说明重复领取，返回 2。
        if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
            return 2
        end
        -- 2. 读取库存；如果 key 不存在，用 -1 表示不可领取。
        local stock = tonumber(redis.call('GET', KEYS[1]) or '-1')
        -- 3. 库存小于等于 0，返回 0，表示库存不足。
        if stock <= 0 then
            return 0
        end
        -- 4. 扣库存。
        redis.call('DECR', KEYS[1])
        -- 5. 把用户写入已领取集合，防止重复领取。
        redis.call('SADD', KEYS[2], ARGV[1])
        -- 6. 返回 1，表示扣减成功。
        return 1
        """, Long.class);
```

代码备注：

- Lua 脚本在 Redis 内部一次性执行，中途不会被其他请求插队。
- 先判断用户是否领取，再判断库存，最后扣库存和写用户集合，这个顺序能同时防重复和防超卖。
- `KEYS` 是 Redis key，`ARGV` 是普通参数，这是 Redis Lua 的惯用写法。

返回值：

- `2`：用户已经领取。
- `0`：库存不足。
- `1`：扣减成功。

为什么用 Lua：

- 如果用 Java 分开执行 `GET`、`DECR`、`SADD`，并发下会有竞态。
- Redis 执行 Lua 是原子的，中间不会插入其他命令。
- 库存检查、扣库存、用户去重必须是一个不可拆分的操作。

## 秒杀主流程

`claim` 方法简化后如下：

```java
public TokenOrder claim(Long userId, Long eventId) {
    // 1. 限流：同一用户同一活动 10 秒最多点 3 次，防止刷接口。
    rateLimiter.acquire("rate:token:claim:" + eventId + ":" + userId,
            3, Duration.ofSeconds(10), "操作太频繁，请稍后再试");

    // 2. 从 MySQL 查活动，校验活动是否存在、是否开始、是否结束。
    TokenEvent event = tokenEventMapper.selectById(eventId);
    validateEvent(event);

    // 3. 先查 MySQL 是否已有订单；有就直接返回，保证接口幂等。
    TokenOrder existing = tokenOrderMapper.selectOne(
            new LambdaQueryWrapper<TokenOrder>()
                    .eq(TokenOrder::getEventId, eventId)
                    .eq(TokenOrder::getUserId, userId)
                    .eq(TokenOrder::getDeleted, 0));
    if (existing != null) {
        return existing;
    }

    // 4. 如果 Redis 没有库存 key，就从 MySQL 活动库存初始化。
    syncRedisStock(event);
    // 5. requestId 是本次领取请求的唯一编号，也会作为 Kafka 消息 key。
    String requestId = "TKREQ" + eventId + "-" + userId + "-" + UUID.randomUUID();

    // 6. 执行 Redis Lua：原子完成查重、查库存、扣库存、标记用户。
    Long result = stringRedisTemplate.execute(
            CLAIM_SCRIPT,
            List.of(EVENT_STOCK_PREFIX + eventId, EVENT_USER_SET_PREFIX + eventId),
            String.valueOf(userId));

    if (Long.valueOf(2).equals(result)) {
        // 7. 用户已经领取过：返回已有订单或 PROCESSING 状态。
        return processingOrExistingOrder(event, userId);
    }
    if (!Long.valueOf(1).equals(result)) {
        // 8. result=0 或其他异常值，都认为库存不足。
        throw new RuntimeException("库存不足");
    }

    // 9. 扣库存成功后，组装异步创建订单的消息。
    TokenClaimMessage message = new TokenClaimMessage(
            requestId, eventId, userId, event.getTokenAmount());

    if (kafkaEnabled) {
        // 10. Kafka 开启：发消息，让消费者异步写订单。
        kafkaTemplate.send(TOPIC_TOKEN_CLAIM, requestId, JSON.toJSONString(message));
        // 11. 先返回 PROCESSING 订单，前端可以轮询状态。
        return createProcessingOrder(message);
    }
    // 12. Kafka 关闭：本地直接创建成功订单，方便开发环境运行。
    return confirmClaim(message);
}
```

代码备注：

- 最关键的并发控制在第 6 步 Lua，不在 MySQL。
- MySQL 订单查询是幂等兜底，Redis 用户集合是高并发入口的第一道防线。
- Kafka 模式下，接口快速返回，订单真正成功要等消费者处理。

这里的顺序是：

1. 先限流。
2. 校验活动存在、时间范围和状态。
3. 查询 MySQL 是否已有订单，命中则幂等返回。
4. 初始化 Redis 库存。
5. 执行 Lua 原子扣减。
6. Kafka 开启时发送消息，并返回 `PROCESSING` 订单。
7. Kafka 关闭时直接本地确认订单，方便开发演示。

## 异步订单创建

Kafka 消息体：

```java
public record TokenClaimMessage(
        String requestId,   // 本次领取请求 ID，也是 Kafka 消息 key
        Long eventId,       // 活动 ID
        Long userId,        // 领取用户 ID
        Integer tokenAmount // 本次发放多少 token
) {}
```

代码备注：

- 这个 record 是 Kafka 消息体。
- 消费者拿到它以后，就知道“哪个用户在什么活动里领取了多少 token”。

消费者：

```java
@KafkaListener(topics = "token-claim-topic", groupId = GROUP)
public void handle(ConsumerRecord<String, String> record) {
    // Kafka key 优先用 record.key；没有 key 时退化为消息内容。
    String key = record.key() == null ? record.value() : record.key();
    // 消费幂等：同一个 requestId 同一个消费组只处理一次。
    if (!eventDeduplicator.tryMarkProcessed(key, GROUP)) {
        return;
    }
    // 把 JSON 消息反序列化成 Java 对象。
    TokenClaimMessage message = JSON.parseObject(record.value(), TokenClaimMessage.class);
    // 真正写 MySQL 订单和 token 流水。
    tokenEventService.confirmClaim(message);
}
```

代码备注：

- Kafka 可能重复投递，所以必须先幂等再写订单。
- `GROUP` 是消费组名，不同消费组可以独立消费同一条消息。

订单确认：

```java
@Transactional(rollbackFor = Exception.class)
public TokenOrder confirmClaim(TokenClaimMessage message) {
    // 1. 查是否已经有订单，避免重复消费导致重复订单。
    TokenOrder existing = tokenOrderMapper.selectOne(
        new LambdaQueryWrapper<TokenOrder>()
            .eq(TokenOrder::getEventId, message.getEventId())
            .eq(TokenOrder::getUserId, message.getUserId())
            .eq(TokenOrder::getDeleted, 0));
    if (existing != null && "SUCCESS".equals(existing.getStatus())) {
        // 2. 已经成功过，直接返回。
        return existing;
    }

    // 3. 如果已有 PROCESSING 订单，就更新它；否则新建订单。
    TokenOrder order = existing == null ? new TokenOrder() : existing;
    order.setEventId(message.getEventId());
    order.setUserId(message.getUserId());
    order.setRequestId(message.getRequestId());
    order.setOrderNo("TK" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8));
    order.setTokenAmount(message.getTokenAmount());
    order.setStatus("SUCCESS");

    if (order.getId() == null) {
        // 4. 第一次创建订单。
        tokenOrderMapper.insert(order);
    } else {
        // 5. 把 PROCESSING 订单更新为 SUCCESS。
        tokenOrderMapper.updateById(order);
    }

    // 6. 写 token 余额流水，表示用户余额增加。
    UserTokenLog log = new UserTokenLog();
    log.setUserId(message.getUserId());
    log.setChangeAmount(message.getTokenAmount());
    // 7. balance(...) 会汇总历史流水，算出当前余额。
    log.setBalanceAfter(balance(message.getUserId()) + message.getTokenAmount());
    userTokenLogMapper.insert(log);
    return order;
}
```

代码备注：

- 这个方法加了事务，订单和余额流水要么一起成功，要么一起回滚。
- `SUCCESS` 是最终成功态，`PROCESSING` 是异步创建中的中间态。

## 订单状态轮询

用户领取后，接口先返回 `PROCESSING` 或已有订单。前端可以通过：

```text
GET /api/token-orders/{id}
```

轮询订单状态：

- `PROCESSING`：消息已提交，等待消费者确认。
- `SUCCESS`：订单创建成功，token 流水已写入。

这种方式避免秒杀请求一直阻塞等待数据库写入，也更接近真实高并发系统。

## 防刷与降级

防刷：

```java
rateLimiter.acquire("rate:token:claim:" + eventId + ":" + userId,
        3, Duration.ofSeconds(10), "操作太频繁，请稍后再试");
```

代码备注：

- Redis key 里包含 `eventId` 和 `userId`，表示“某个用户对某个活动”的限流。
- `3, Duration.ofSeconds(10)` 表示 10 秒内最多 3 次。

Kafka 降级：

```java
if (kafkaEnabled) {
    // 生产/完整演示模式：异步写订单。
    kafkaTemplate.send(...);
    return createProcessingOrder(message);
}
// 本地开发模式：不依赖 Kafka，直接创建订单。
return confirmClaim(message);
```

代码备注：

- 这个分支让项目在没有 Kafka 的环境也能演示功能。
- 但真正高并发版本应该打开 Kafka，用异步订单削峰。

这样本地开发可以不启 Kafka，生产环境可以打开 Kafka。

## 面试介绍话术

可以这样说：

> Token 秒杀模块我用 Redis Lua 解决超卖和重复领取问题。Lua 脚本里先判断用户集合是否已领取，再判断库存，最后扣库存并写用户集合，这几个操作在 Redis 内原子执行。扣减成功后不直接同步创建订单，而是发 Kafka 消息，由消费者异步写 `token_order` 和 `user_token_log`，前端拿到 `PROCESSING` 订单后轮询状态。消费端用事件幂等表避免重复消费，数据库层也可以加 `eventId + userId` 唯一索引兜底。

## 可能被拷打的问题

### 为什么 Redis 扣库存后，MySQL 订单可能失败怎么办？

这是秒杀系统常见的最终一致问题。当前方案会把扣库存成功的请求发 Kafka，消费者异步补订单。如果订单失败，应通过重试队列或补偿任务处理。生产上还可以记录扣减流水，失败时回补库存或人工补偿。

### 为什么不直接在 MySQL 里扣库存？

高并发下 MySQL 行锁压力大，容易成为瓶颈。Redis 单线程执行 Lua 很快，适合前置削峰和原子扣库存。MySQL 只处理成功请求的订单落库，压力小很多。

### Lua 脚本怎么防止重复领取？

脚本第一步 `SISMEMBER token:event:users:{eventId} userId`，如果已经存在直接返回 2。只有用户不在集合且库存大于 0 时，才会 `DECR` 和 `SADD`。

### Kafka 消息重复消费怎么办？

消费者使用 `EventDeduplicator`，按 `requestId + consumerGroup` 写 `processed_event` 表。写入成功才处理，重复消息直接跳过。

### 如果用户点了多次领取，第二次怎么返回？

先查 MySQL 已有订单，如果存在就直接返回。如果 Lua 返回 2 但订单还没落库，说明扣库存成功后订单还在异步处理中，此时返回一个 `PROCESSING` 状态给前端轮询。

### 库存 Redis 和 MySQL 不一致怎么办？

活动开始时从 MySQL 初始化 Redis 库存，秒杀过程中 Redis 是实时库存源。消费者确认订单时会把 Redis 剩余库存回写 MySQL。生产上可以加定时校准和活动结束后的最终对账。

### 限流为什么用固定窗口？

固定窗口实现简单，适合演示防刷。生产上如果要更平滑，可以改成 Redis Lua 滑动窗口或令牌桶。
