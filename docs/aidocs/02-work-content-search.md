# 02. 作品内容、搜索与热榜

## 模块目标

负责作品发布、编辑、删除、列表、搜索、详情、推荐和热榜。

## 用户需求

- 用户可以发布作品。
- 用户可以上传封面后把封面 URL 写入作品。
- 首页可以分页浏览作品。
- 搜索页可以按关键词和标签筛选。
- 作品详情展示作者、统计数据、点赞收藏状态。
- 作者可以修改或删除自己的作品。
- 平台有热榜和推荐列表。

## 当前接口

- `POST /api/works`
- `GET /api/works`
- `GET /api/works/{id}`
- `PUT /api/works/{id}`
- `DELETE /api/works/{id}`
- `GET /api/works/hot`
- `GET /api/works/recommend`
- `GET /api/works/{id}/preview`

## 主要代码

- `WorkController`
- `WorkServiceImpl`
- `WorkRepository`
- `HotRankServiceImpl`
- `WorkPublishConsumer`
- `DomainEventPublisher`
- `ElasticsearchSeedConfig`

## 数据表与索引

- MySQL：`work`
- MySQL：`outbox_event`
- MySQL：`work_project`
- Elasticsearch：`work_index`
- Redis：`work:info:{id}`
- Redis：`work:hot:rank`
- Redis：`work:like:{id}`
- Redis：`work:favorite:{id}`

## 发布流程

```text
WorkController.publish
  -> WorkServiceImpl.publish
  -> Redisson lock:user:publish:{userId}
  -> MySQL insert work
  -> MySQL update user.work_count
  -> save outbox_event
  -> syncPublishedWork
  -> ES save
  -> Redis ZSet hot rank sync
```

当前 `publish` 已标记 `@Transactional`，作品表和 outbox 表属于同一事务边界。

## 查询流程

### 列表

`WorkServiceImpl#listWorks` 根据查询参数分流：

- `keyword`：`WorkRepository#searchByKeyword`
- `tag`：`WorkRepository#searchByTag`
- `userId`：`findByUserIdAndStatusAndDeleted`
- `sort=hot`：`HotRankService#topWorks`
- 默认：`findByStatusAndDeleted`

### 详情

```text
Redis work:info:{id}
  -> miss 后读 Elasticsearch
  -> 命中后缓存 1 小时
  -> 异步增加浏览量
  -> 组装 WorkVO
```

## 热榜

热榜使用 Redis ZSet：

```text
key: work:hot:rank
member: workId
score: 根据点赞、收藏、评论、浏览、分享等字段计算
```

`HotRankServiceImpl#syncWork` 在作品发布、互动统计变化时同步。`topWorks` 从 ZSet 倒序取作品 ID，再查询并组装作品。

## ES 最终一致性

作品发布时会写 outbox 事件。如果 Kafka 开启：

```text
outbox_event NEW
  -> DomainEventPublisher.publishPendingAsync
  -> Kafka work-publish-topic
  -> WorkPublishConsumer
  -> WorkServiceImpl.syncPublishedWork
```

如果 Kafka 关闭，当前开发环境会走本地同步，保证功能可用。

## AI 续写注意事项

- 作品数据的主存储是 MySQL，ES 是查询索引。
- 修改作品后必须清理 `work:info:{id}`。
- 删除作品后必须删除 ES 索引和热榜 ZSet 成员。
- 新增排序字段时，需要同时考虑 ES 排序和 Redis 热榜分数。
- 不要把前端传来的 `userId` 当作作者身份，后续应统一由 JWT 解析。

## 后续任务

- Outbox 定时补偿重放。
- ES 批量重建索引接口。
- 热榜分数衰减机制。
- 推荐列表从“最新”升级到用户行为推荐。
- 作品审核流：发布后进入待审核，审核通过再公开。

