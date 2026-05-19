# 19. 面试专题：项目难点与真实性准备

## 项目定位

这个项目不是纯静态 Demo，而是一个可发布作品、上传项目、运行可信种子项目、接入 AI 能力和承载高并发演示链路的内容平台。

面试时可以把它概括成：

```text
一个面向 Vibe Coding 作品的内容平台，后端用 Spring Boot 承载作品发布、互动、搜索、文件上传、项目上传、代码索引、Token 秒杀和 Agent 辅助审查。
```

## 真实性准备

为了证明项目不是“页面假数据”，准备下面几类证据：

- 数据库表：`work`、`work_project`、`work_comment`、`file_info`、`token_event`、`token_order`、`outbox_event`。
- 真实接口：`/api/works`、`/api/projects/upload`、`/api/projects/{workId}/code-search`、`/api/token-events/current`。
- 真实中间件：MySQL、Redis、Elasticsearch、MinIO、Kafka 可按配置启用。
- 真实运行项目：`LeStok`、`MyGame-main`、`MyGameKvDev` 三个种子项目由 `ProjectRuntimeServiceImpl` 启动或托管。
- 真实压测/修复记录：`docs/performance-test.md`、`docs/performance-result.md` 记录了通过和未通过的场景。

## 核心难点

### 1. 作品主库与 ES 索引一致性

作品详情、更新、删除现在以 MySQL 为准，ES 作为搜索索引。

原因：

- ES 可能因为磁盘水位、索引阻塞或网络异常不可用。
- 写路径不能因为搜索索引异常而让用户点赞、评论、删除失败。

处理方式：

- `WorkServiceImpl` 读详情、更新、删除优先走 `workMapper`。
- 搜索走 ES，失败时回退 MySQL 模糊查询。
- 删除作品时 MySQL 软删、热榜移除、缓存延迟双删，并尽力删除 ES 文档。

### 2. 高并发互动计数

点赞、收藏、评论数不再每次同步 `selectById -> updateById`。

当前方案：

- Redis Set 保存用户是否点赞/收藏。
- Redis Counter 保存 `like/favorite/comment/share` 当前计数。
- Redis Dirty Set 记录需要刷库的作品 ID。
- `WorkInteractionCounterSyncService` 定时批量刷 MySQL 和 ES。
- 缓存使用延迟双删，降低详情缓存短暂脏读。

这样可以减少热点作品行锁竞争，也避免每次互动都同步写 ES。

### 3. 文件上传与封面缩略图

上传图片会写入 `file_info.thumbnail_url`。

当前演示版本复用原图作为缩略图 URL，真实生产可以在 `FileThumbnailService` 里接入图片压缩、裁剪、WebP 转换。

发布作品时前端优先使用 `thumbnailUrl` 作为 `coverUrl`，避免封面直接依赖原始大图。

### 4. 项目上传与源码包兼容

项目 ZIP 可能是两类：

- 已构建产物包：包含 `dist/index.html`、`web/index.html`，可直接预览。
- 源码包：没有入口，需要先上传、索引、审核，再构建。

当前处理：

- 有入口：`work_project.status = READY`。
- 没入口：`work_project.status = NEEDS_BUILD`，仍允许上传，并建立 ES+BM25 代码索引。

### 5. Token 秒杀一致性

秒杀使用 Redis Lua 做原子预扣库存和用户去重。

Kafka 开启时先创建 `PROCESSING` 订单，再异步确认成 `SUCCESS`。如果消息或消费出现异常，定时任务会扫描 `PROCESSING` 订单并补偿确认。

## 面试回答模板

如果被问“这个项目最难的地方是什么”，可以这样回答：

```text
最难的不是页面，而是几条链路的一致性边界。
作品发布和删除要处理 MySQL、ES、Redis 热榜和缓存之间的关系；
点赞收藏评论要避免热点行锁，所以我把同步写库改成 Redis 计数和定时批量刷库；
项目上传要兼容源码包和已构建包，并为代码审查 Agent 建立检索索引；
秒杀链路则用 Redis Lua 保证预扣不超卖，再通过 Kafka/补偿任务保证订单最终落库。
```

## 可现场演示点

- 上传 ZIP 源码包，观察作品创建和 `code-search` 检索结果。
- 删除作品后刷新首页，确认不再出现。
- 上传图片发布作品，确认封面使用 `thumbnailUrl`。
- 连续点赞/收藏，观察 Redis 计数与定时刷库。
- 参与 Token 秒杀，观察 `PROCESSING -> SUCCESS`。

