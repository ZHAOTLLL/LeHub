# 09. 异步事件与最终一致性

## 模块目标

统一说明平台里的 Kafka、Outbox、消费幂等、ES 同步、Redis 缓存清理等一致性设计。

## 为什么需要这个模块

内容平台里很多操作不能只写一张表：

- 发布作品后，要写 MySQL、同步 ES、更新热榜。
- 点赞后，要更新 Redis Set、MySQL 计数、ES 计数、详情缓存。
- 秒杀后，要扣 Redis 库存、创建订单、写 Token 流水。
- 文件上传后，要写 MinIO、写 MySQL、生成缩略图。

这些操作跨多个系统，不可能靠单个数据库事务全部包住，所以需要最终一致性设计。

## 当前 Kafka Topic

- `work-publish-topic`
- `token-claim-topic`
- `user-register-topic`

## Outbox 设计

表：`outbox_event`

关键字段：

- `event_type`
- `aggregate_type`
- `aggregate_id`
- `topic`
- `event_key`
- `payload`
- `status`
- `retry_count`
- `last_error`

发布作品时：

```text
MySQL 事务内：
  insert work
  update user.work_count
  insert outbox_event

事务后：
  DomainEventPublisher.publishPendingAsync
  send Kafka
  status -> SENT / FAILED
```

## 消费幂等

表：`processed_event`

唯一键：

```text
event_key + consumer_group
```

消费者处理消息前调用：

```java
eventDeduplicator.tryMarkProcessed(record.key(), GROUP)
```

如果已经处理过，则跳过。

## ES 最终一致性

MySQL 是作品主库，ES 是查询索引。

同步入口：

- 发布作品：`WorkPublishConsumer`
- 修改作品：直接 `syncPublishedWork`
- 审核作品：`AdminServiceImpl`
- 互动计数变化：`InteractionServiceImpl`
- 删除作品：删除 ES 索引

## Redis 一致性

Redis 当前承担：

- 详情缓存：`work:info:{id}`
- 点赞 Set：`work:like:{id}`
- 收藏 Set：`work:favorite:{id}`
- 热榜 ZSet：`work:hot:rank`
- 秒杀库存：`token:event:stock:{id}`
- 秒杀用户 Set：`token:event:users:{id}`
- 限流 key：`rate:*`

写操作注意：

- 作品基础信息变化后删除详情缓存。
- 互动计数变化后删除详情缓存。
- 删除作品后移除热榜成员。
- 秒杀 Redis 扣库存成功后必须保证订单消息可补偿。

## 当前边界

- Outbox 缺少定时补偿任务。
- Kafka 发送失败后只标记 FAILED，没有管理端重试按钮。
- Redis 和 MySQL 的秒杀库存缺少校准任务。
- ES 索引缺少一键重建接口。

## AI 续写注意事项

- 需要高可靠时，不要在事务里直接发 Kafka，应写 Outbox。
- 消费端必须幂等。
- 所有跨系统同步都要考虑失败重试。
- 缓存删除比缓存更新更不容易出错。
- 管理端应能看到异步事件失败状态。

## 后续任务

- `@Scheduled` 定时扫描 `outbox_event status in (NEW, FAILED)`。
- 管理端 Outbox 失败重放接口。
- ES 全量重建接口。
- Redis/MySQL 秒杀库存校准任务。
- 消费死信队列。

