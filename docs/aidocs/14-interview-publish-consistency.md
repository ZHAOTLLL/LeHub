# 14. 面试专题：发布一致性设计

## 简历对应描述

作品发布采用 MySQL 事务 + Outbox 事件表 + Kafka 异步消费方案，同步作品数据到 ES 索引，并通过消费幂等表避免重复消费，保证搜索数据最终一致。

## 需求目标

作品发布后，主库写入和搜索索引同步不是一个强事务。MySQL 和 Elasticsearch 不能放进同一个本地事务里，所以这里的目标是：

- MySQL 写入必须可靠。
- ES 索引允许短暂延迟。
- 消息投递失败可以重试。
- Kafka 重复投递不能导致重复处理。
- 系统在 Kafka 关闭时仍能本地演示。

## 核心代码路径

- `WorkServiceImpl.publish`
- `DomainEventPublisher`
- `OutboxEvent`
- `OutboxEventMapper`
- `WorkPublishConsumer`
- `EventDeduplicator`
- `ProcessedEvent`
- `ProcessedEventMapper`

## 为什么需要 Outbox

如果发布作品时直接这样写：

```text
写 MySQL -> 发 Kafka -> 返回成功
```

会有一个问题：MySQL 事务提交成功了，但 Kafka 发送失败，搜索索引就永远不会同步。

如果改成：

```text
发 Kafka -> 写 MySQL
```

又会出现 Kafka 发出去了，但 MySQL 写失败，消费者拿到一个不存在的作品。

Outbox 模式的核心是：业务数据和事件数据都先写进同一个 MySQL 事务。只要事务提交，事件就不会丢。后面再异步把 Outbox 表里的事件投递到 Kafka。

## Outbox 事件结构

`OutboxEvent` 主要字段：

```java
public class OutboxEvent extends BaseEntity {
    private String eventType;      // 事件类型，例如 WORK_PUBLISHED，表示发生了什么业务动作
    private String aggregateType;  // 聚合类型，例如 WORK，表示这是谁的事件
    private Long aggregateId;      // 聚合 ID，例如 workId，用来定位具体作品
    private String topic;          // Kafka topic，后续要投递到哪个消息队列
    private String eventKey;       // 消息 key，也是消费幂等用的唯一业务标识
    private String payload;        // JSON 格式的事件内容，例如 {"workId":1,"userId":2}
    private String status;         // NEW/SENT/FAILED，表示事件投递状态
    private Integer retryCount;    // 发送失败次数，后续补偿任务可以根据它限流或告警
    private String lastError;      // 最近一次发送失败的错误信息
}
```

代码备注：

- Outbox 表不是业务主表，而是“待发送消息表”。
- 它解决的是“数据库写成功但 Kafka 发送失败”的问题。
- `eventKey` 要尽量稳定，例如 `work-publish-{workId}`，这样重复消息可以被识别出来。

字段解释：

- `eventType`：业务事件，例如 `WORK_PUBLISHED`。
- `aggregateType`：聚合类型，例如 `WORK`。
- `aggregateId`：业务主键。
- `topic`：Kafka topic。
- `eventKey`：消息 key，也是消费幂等 key。
- `payload`：事件内容 JSON。
- `status`：`NEW`、`SENT`、`FAILED`。
- `retryCount/lastError`：失败重试信息。

## 保存 Outbox 事件

发布作品时调用：

```java
domainEventPublisher.saveOutbox(
        "WORK_PUBLISHED",                         // 事件类型：作品发布
        "WORK",                                   // 聚合类型：作品
        work.getId(),                             // 聚合 ID：当前作品 ID
        TOPIC_WORK_PUBLISH,                       // Kafka topic：作品发布事件 topic
        "work-publish-" + work.getId(),           // 幂等 key：同一个作品发布事件 key 固定
        Map.of("workId", work.getId(), "userId", userId) // 事件内容：消费者靠 workId 回查 MySQL
);
```

代码备注：

- 这行代码通常放在发布作品的事务里，和 `workMapper.insert(work)` 一起成功或一起回滚。
- payload 只放必要字段，不直接放完整作品对象，是为了让消费者以 MySQL 最新数据为准。

`saveOutbox` 实现：

```java
public void saveOutbox(String eventType, String aggregateType, Long aggregateId,
                       String topic, String eventKey, Object payload) {
    // 1. 先构造一条 Outbox 记录。
    OutboxEvent event = new OutboxEvent();
    event.setEventType(eventType);
    event.setAggregateType(aggregateType);
    event.setAggregateId(aggregateId);
    event.setTopic(topic);
    event.setEventKey(eventKey);
    // 2. payload 转成 JSON 字符串，方便存库和发 Kafka。
    event.setPayload(JSON.toJSONString(payload));
    // 3. Kafka 开启才需要异步发送；关闭时标成 SENT，方便本地演示。
    event.setStatus(kafkaEnabled ? "NEW" : "SENT");
    event.setRetryCount(0);
    // 4. 写入 MySQL outbox_event 表。
    outboxEventMapper.insert(event);
    if (kafkaEnabled) {
        // 5. 异步扫描 NEW/FAILED 事件并投递 Kafka。
        publishPendingAsync();
    }
}
```

代码备注：

- `outboxEventMapper.insert(event)` 是关键，它把“要发的消息”先可靠落到 MySQL。
- `publishPendingAsync()` 是异步发送，不阻塞发布接口太久。

这里有两个设计点：

- Kafka 开启时，状态为 `NEW`，等待异步发送。
- Kafka 关闭时，状态为 `SENT`，方便本地开发不依赖消息队列。

## 异步投递 Kafka

```java
@Async("taskExecutor")
public void publishPendingAsync() {
    if (!kafkaEnabled) {
        // Kafka 没开就不发送，避免本地开发启动失败。
        return;
    }
    List<OutboxEvent> pending = outboxEventMapper.selectList(
        new LambdaQueryWrapper<OutboxEvent>()
            // 只扫描未删除事件。
            .eq(OutboxEvent::getDeleted, 0)
            // NEW 表示没发过，FAILED 表示之前发失败，需要重试。
            .in(OutboxEvent::getStatus, List.of("NEW", "FAILED"))
            // 先发老事件，保持大致顺序。
            .orderByAsc(OutboxEvent::getCreateTime)
            // 每次最多处理 50 条，避免一次扫太多拖垮线程。
            .last("LIMIT 50")
    );
    for (OutboxEvent event : pending) {
        try {
            // send(...).get() 会等待 Kafka broker 返回结果。
            kafkaTemplate.send(event.getTopic(), event.getEventKey(), event.getPayload()).get();
            // Kafka 确认成功后，把事件标记为 SENT。
            event.setStatus("SENT");
            event.setLastError(null);
            outboxEventMapper.updateById(event);
        } catch (Exception e) {
            // 发送失败不删除事件，标记 FAILED，后续可继续重试。
            event.setStatus("FAILED");
            event.setRetryCount((event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1);
            event.setLastError(e.getMessage());
            outboxEventMapper.updateById(event);
        }
    }
}
```

代码备注：

- `.get()` 让代码变成“确认发送成功后再改状态”，可靠性更强。
- 缺点是会等待 Kafka 响应，所以这里放到 `@Async` 线程池里执行。
- `LIMIT 50` 是简单限流，避免积压很多事件时一次性打爆 Kafka。

这里使用 `.get()` 等待发送结果，是为了明确知道 Kafka 是否接收成功，然后更新 Outbox 状态。

## Kafka 消费同步 ES

消费者：

```java
@KafkaListener(topics = "work-publish-topic", groupId = GROUP)
public void handleWorkPublish(ConsumerRecord<String, String> record) {
    try {
        // 先做消费幂等：如果这个 key 已经处理过，就直接返回。
        if (!eventDeduplicator.tryMarkProcessed(record.key(), GROUP)) {
            return;
        }
        // 解析 Kafka 消息内容，拿到 workId。
        Map<String, Object> payload = JSON.parseObject(record.value(), Map.class);
        Long workId = Long.parseLong(String.valueOf(payload.get("workId")));
        // 以 MySQL 为准，把作品同步到 ES 和热榜。
        workService.syncPublishedWork(workId);
    } catch (Exception e) {
        log.error("处理作品发布事件失败", e);
    }
}
```

代码备注：

- `record.key()` 就是发送时传入的 `eventKey`。
- 消费者不直接用 payload 更新 ES，而是拿 `workId` 回查 MySQL，这是为了避免旧消息覆盖新数据。

消费端做两件事：

1. 先用 `eventKey + consumerGroup` 做幂等。
2. 再从 MySQL 读取作品并同步到 ES。

为什么消费端不直接相信 payload 里的作品数据？因为 payload 可能不是最新的。读取 MySQL 可以保证以主库最终状态为准。

## 消费幂等表

`ProcessedEvent` 保存已经处理过的事件：

```java
public class ProcessedEvent extends BaseEntity {
    private String eventKey;       // Kafka 消息 key，例如 work-publish-10001
    private String consumerGroup;  // 消费组，例如 vibe-coding-work-publish
}
```

代码备注：

- 同一个事件可能被不同消费组处理，所以幂等键不能只有 `eventKey`。
- `eventKey + consumerGroup` 才能表示“某个消费组是否已经处理过这条事件”。

核心代码：

```java
public boolean tryMarkProcessed(String eventKey, String consumerGroup) {
    // 先查是否处理过。
    ProcessedEvent existing = processedEventMapper.selectOne(
        new LambdaQueryWrapper<ProcessedEvent>()
            .eq(ProcessedEvent::getEventKey, eventKey)
            .eq(ProcessedEvent::getConsumerGroup, consumerGroup)
            .eq(ProcessedEvent::getDeleted, 0)
            .last("LIMIT 1")
    );
    if (existing != null) {
        // 查到了，说明重复消息，不能再处理。
        return false;
    }
    // 没查到就插入一条处理记录。
    ProcessedEvent event = new ProcessedEvent();
    event.setEventKey(eventKey);
    event.setConsumerGroup(consumerGroup);
    try {
        // 插入成功，说明当前线程拿到了处理权。
        processedEventMapper.insert(event);
        return true;
    } catch (DuplicateKeyException ignore) {
        // 并发情况下，另一个消费者可能抢先插入了唯一键。
        return false;
    }
}
```

代码备注：

- 真正抗并发的是数据库唯一索引，代码里的先查只是减少普通重复请求。
- 如果两个消费者同时处理同一条消息，只有一个能插入成功。

这里最好在数据库层给 `event_key + consumer_group` 加唯一索引。代码里也捕获了 `DuplicateKeyException`，可以抗并发重复消费。

## 面试介绍话术

可以这样说：

> 作品发布我没有让业务线程直接强依赖 ES。发布时先在 MySQL 事务里写作品主表，同时写一条 Outbox 事件。事务提交后，由异步任务把 Outbox 事件投递到 Kafka，消费者收到 `work-publish-topic` 后再从 MySQL 读取作品并同步到 ES。消费端用 `processed_event` 表记录 `eventKey + consumerGroup`，避免 Kafka 重复投递导致重复消费。这样 MySQL 和 ES 之间是最终一致，主数据不丢，索引失败也可以补偿。

## 可能被拷打的问题

### 为什么不用本地事务同时写 MySQL 和 ES？

MySQL 和 ES 是两个不同存储系统，没有共享本地事务。强行同步写会让发布接口受 ES 可用性影响。更合理的是 MySQL 先成功，ES 通过异步事件最终一致。

### Outbox 和普通发 Kafka 的区别是什么？

普通发 Kafka 可能出现 MySQL 成功但消息发送失败。Outbox 把事件也写入 MySQL，同一个事务提交，保证事件不会丢。后续即使 Kafka 短暂不可用，也能从 Outbox 表重试。

### Kafka 会重复投递，怎么保证幂等？

消费者在处理前先插入 `processed_event`，用 `eventKey + consumerGroup` 作为唯一业务标识。插入成功才处理，插入失败说明处理过，直接跳过。

### 如果消费者处理失败但幂等表已经写了怎么办？

这是当前实现可以优化的点。严格做法是把幂等记录和业务处理放在同一事务，或者幂等表带状态：`PROCESSING/SUCCESS/FAILED`。当前作品同步 ES 是可重试、可覆盖的操作，失败后可以通过 Outbox 或管理端重建索引补偿。

### 为什么消费者要回查 MySQL，而不是直接用消息里的数据？

因为消息可能滞后，作品可能已经被修改或删除。回查 MySQL 可以保证 ES 同步的是当前主库状态。

### Outbox 现在有没有定时补偿？

当前实现是在保存事件后异步扫描 `NEW/FAILED` 并发送，文档里也说明后续可以增加定时补偿调度器和管理端重放能力。面试时可以说当前已经有状态和重试字段，扩展补偿任务比较自然。
