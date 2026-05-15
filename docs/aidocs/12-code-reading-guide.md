# 12. 代码导读：关键成员、中间件调用与算法实现

## 阅读目标

这份文档用于快速读懂当前 Vibe Coding 内容平台的核心代码。重点不是列接口，而是解释：

- 哪些类是业务主线入口。
- 哪些成员变量对应 MySQL、Redis、Kafka、Elasticsearch、MinIO。
- 哪些方法体现了性能、并发、一致性和安全设计。
- 面试或后续 Vibe Coding 续写时，应该优先看哪些代码。

## 全局阅读顺序

建议按下面顺序读源码：

1. `controller/*`：先看 API 入口和请求参数。
2. `service/*`：看业务接口，确认模块边界。
3. `service/imply/*`：看真实业务实现。
4. `entity/*` + `mapper/*`：看 MySQL 表结构对应关系。
5. `repository/WorkRepository`：看 Elasticsearch 查询。
6. `common/event` + `consumer/*`：看 Kafka、Outbox、消费幂等。
7. `common/rate`、`common/security`、`common/interceptor`：看限流、JWT、RBAC。
8. `common/config/*`：看中间件配置和静态资源映射。

## 作品发布与检索

核心类：

- `WorkController`
- `WorkServiceImpl`
- `WorkRepository`
- `WorkMapper`
- `HotRankServiceImpl`
- `DomainEventPublisher`
- `WorkPublishConsumer`

### 关键成员

`WorkServiceImpl` 中比较有价值的成员：

- `WorkMapper workMapper`：操作 MySQL `work` 主表，负责真实业务主数据。
- `UserMapper userMapper`：发布时更新用户作品数，详情返回作者信息。
- `WorkProjectMapper workProjectMapper`：把作品和可体验项目元信息关联起来。
- `WorkRepository workRepository`：操作 Elasticsearch `work_index`，负责列表、搜索和详情 fallback。
- `RedissonClient redissonClient`：发布时使用用户级锁，避免同一用户短时间重复发布。
- `RedisTemplate<String, Object> redisTemplate`：作品详情缓存、点赞收藏状态、浏览量临时计数。
- `DomainEventPublisher domainEventPublisher`：写 Outbox 事件并异步投递 Kafka。
- `HotRankService hotRankService`：把作品统计同步到 Redis ZSet 热榜。

核心 Redis key：

- `work:info:{workId}`：作品详情缓存，TTL 1 小时。
- `work:like:{workId}`：点赞用户集合。
- `work:favorite:{workId}`：收藏用户集合。
- `work:view:{workId}`：浏览量临时累加。
- `work:hot:rank`：热榜 ZSet。

核心 Kafka topic：

- `work-publish-topic`：作品发布后同步 ES 和热榜。

### 发布流程实现

`WorkServiceImpl.publish` 是主线：

1. 构造锁 `lock:user:publish:{userId}`，用 Redisson 避免同一用户并发重复发布。
2. 写 MySQL `work` 表，初始统计字段都置为 0，状态设为已发布。
3. 更新 `user.workCount`。
4. 调用 `domainEventPublisher.saveOutbox` 保存 `WORK_PUBLISHED` 事件。
5. 调用 `syncPublishedWork(workId)` 立即同步一次 ES 和热榜，保证本地开发时即使 Kafka 关闭也可用。

一致性设计的核心是：MySQL 是主数据，ES 和热榜是可重建的派生数据。即使 ES 写失败，也可以通过 Outbox 或补偿任务重新同步。

### 检索流程实现

`WorkServiceImpl.listWorks` 根据查询参数选择不同路径：

- 有 `keyword`：走 `WorkRepository.searchByKeyword`。
- 有 `tag`：走 `WorkRepository.searchByTag`。
- 有 `userId`：走 `findByUserIdAndStatusAndDeleted`。
- `sort=hot`：走 `HotRankServiceImpl.topWorks`。
- 默认：走 `findByStatusAndDeleted` 按创建时间分页。

`WorkRepository` 使用 Spring Data Elasticsearch：

- `searchByKeyword` 用 bool 查询，同时 match `title`、`content`、`tags`。
- `searchByTag` 用 `match tags`，同时强制 `status=1`、`deleted=0`。
- 普通列表和作者作品列表使用方法名派生查询。

### 详情缓存实现

`getWorkById` 先读 Redis `work:info:{id}`：

1. 命中则直接组装 `WorkVO`。
2. 未命中则读 ES。
3. 读到可见作品后写 Redis，TTL 1 小时。
4. 调用 `incrementViewCount` 异步累计浏览量。
5. `toWorkVO` 补作者信息、点赞状态、收藏状态和项目预览入口。

## 热榜算法

核心类：`HotRankServiceImpl`

热榜不是再查 ES 排序，而是维护 Redis ZSet：

- key：`work:hot:rank`
- member：`workId`
- score：综合热度分

评分函数：

```text
score =
  likeCount * 5
  + favoriteCount * 4
  + commentCount * 3
  + shareCount * 6
  + log10(viewCount + 1) * 2
```

设计意图：

- 分享权重最高，因为分享代表更强传播。
- 点赞、收藏、评论分别体现轻互动、保存意愿和讨论热度。
- 浏览量用 `log10(view + 1)`，避免纯点击量把其他互动完全压掉。

同步时机：

- 发布作品后 `syncWork`。
- 点赞、收藏、评论、分享后 `saveWorkCounter` 调用 `hotRankService.syncWork`。
- 删除作品后 `removeWork`。

查询热榜时，`topWorks` 使用 `reverseRange` 按分数倒序取分页区间，然后回查 MySQL 组装 `WorkVO`。

## 点赞、收藏、评论与限流

核心类：

- `InteractionServiceImpl`
- `RedisRateLimiter`

### 幂等设计

点赞和收藏使用 Redis Set：

- 点赞：`SADD work:like:{workId} userId`
- 取消点赞：`SREM work:like:{workId} userId`
- 收藏：`SADD work:favorite:{workId} userId`
- 取消收藏：`SREM work:favorite:{workId} userId`

`SADD` 只有第一次加入返回新增数量，所以重复点赞不会重复加计数。`SREM` 只有真的移除时才扣计数。

计数落库逻辑集中在 `saveWorkCounter`：

1. 更新 MySQL `work` 统计字段。
2. 保存 ES 文档。
3. 同步 Redis ZSet 热榜。
4. 删除 `work:info:{id}` 详情缓存。

### 评论防重复

`addComment` 使用：

```text
comment:dedupe:{userId}:{workId}:{contentHash}
```

通过 `setIfAbsent` 设置 30 秒短期去重，避免用户连点提交相同评论。

### 限流实现

`RedisRateLimiter.acquire` 是固定窗口计数器：

1. `INCR key`
2. 第一次计数时设置过期时间。
3. 超过阈值就抛异常。

当前用法：

- 点赞：同一用户同一作品 10 秒 10 次。
- 收藏：同一用户同一作品 10 秒 10 次。
- 评论：同一用户 1 分钟 10 次。
- 分享：同一作品 1 分钟 300 次。
- Token 秒杀：同一用户同一活动 10 秒 3 次。

这是简单、易解释的限流方案。生产上可升级为滑动窗口或令牌桶 Lua 脚本。

## Token 秒杀

核心类：

- `TokenEventController`
- `TokenEventServiceImpl`
- `TokenClaimConsumer`
- `TokenOrderMapper`
- `UserTokenLogMapper`

### 关键成员

`TokenEventServiceImpl` 中的关键成员：

- `StringRedisTemplate stringRedisTemplate`：执行 Lua 脚本，保证字符串 key 的原子操作。
- `RedisTemplate<String, Object> redisTemplate`：读取库存、写活动库存缓存。
- `KafkaTemplate<String, String> kafkaTemplate`：发送异步创建订单消息。
- `RedissonClient redissonClient`：创建 `PROCESSING` 订单时加锁。
- `RedisRateLimiter rateLimiter`：秒杀接口防刷。
- `TokenEventMapper`、`TokenOrderMapper`、`UserTokenLogMapper`：活动、订单、余额流水的 MySQL 持久化。

核心 Redis key：

- `token:event:stock:{eventId}`：活动库存。
- `token:event:users:{eventId}`：已领取用户集合。

核心 Kafka topic：

- `token-claim-topic`

### Lua 原子扣库存

`CLAIM_SCRIPT` 做三件事，并保证原子性：

1. `SISMEMBER` 判断用户是否已经领取。
2. `GET` 库存并判断是否大于 0。
3. `DECR` 扣库存，`SADD` 标记用户已领取。

返回值：

- `2`：用户已经领取。
- `0`：库存不足。
- `1`：扣库存成功。

这个脚本解决两个问题：

- 不超卖：库存检查和扣减在 Redis 单线程 Lua 中完成。
- 不重复领取：用户集合写入和库存扣减在同一个脚本内完成。

### 异步订单流程

`claim` 的主线：

1. 校验用户、活动时间、活动状态。
2. 查询 MySQL 是否已有订单，有则直接返回。
3. 初始化 Redis 库存。
4. 执行 Lua。
5. 如果 Kafka 开启，发送 `TokenClaimMessage` 到 `token-claim-topic`，并先创建 `PROCESSING` 订单。
6. 如果 Kafka 关闭，直接调用 `confirmClaim` 本地完成订单。

`TokenClaimConsumer` 消费消息后：

1. 使用 `EventDeduplicator.tryMarkProcessed` 做消费幂等。
2. 解析 `TokenClaimMessage`。
3. 调用 `tokenEventService.confirmClaim` 创建成功订单和 token 流水。

`confirmClaim` 是事务方法，会同时写：

- `token_order`
- `user_token_log`
- 活动剩余库存

## Kafka、Outbox 与消费幂等

核心类：

- `DomainEventPublisher`
- `EventDeduplicator`
- `WorkPublishConsumer`
- `TokenClaimConsumer`

### Outbox 发布

`DomainEventPublisher.saveOutbox` 负责保存事件：

- `eventType`：业务事件类型，例如 `WORK_PUBLISHED`。
- `aggregateType`：聚合类型，例如 `WORK`。
- `aggregateId`：聚合 ID。
- `topic`：Kafka topic。
- `eventKey`：消息 key，用于幂等。
- `payload`：JSON 字符串。
- `status`：Kafka 开启时为 `NEW`，关闭时为 `SENT`。

Kafka 开启时，`publishPendingAsync` 会查询 `NEW` 和 `FAILED` 事件，每次最多 50 条，发送成功后改为 `SENT`，失败则改为 `FAILED` 并增加 `retryCount`。

### 消费幂等

`EventDeduplicator.tryMarkProcessed` 使用 `processed_event` 表：

1. 按 `eventKey + consumerGroup` 查询是否处理过。
2. 没有则插入一条处理记录。
3. 如果唯一索引冲突，捕获 `DuplicateKeyException`，返回 false。

这样即使 Kafka 重复投递，同一个消费者组也只执行一次核心业务。

## 文件上传、秒传、分片与 MinIO

核心类：

- `FileController`
- `FileServiceImpl`
- `MinIOConfig`
- `FileMapper`
- `FileUploadTaskMapper`

### 关键成员

`FileServiceImpl` 中的关键成员：

- `MinioClient minioClient`：调用 MinIO SDK 上传对象、创建 bucket、生成预签名 URL。
- `FileMapper fileMapper`：保存 `file_info` 元信息。
- `FileUploadTaskMapper fileUploadTaskMapper`：保存分片上传任务。
- `bucketName`：从 `app.minio.bucket` 读取。
- `CHUNK_ROOT`：本地分片临时目录，默认 `data/file-upload-chunks`。

### 普通上传

`upload` 流程：

1. `ensureBucket` 确保 bucket 存在。
2. 计算文件 SHA-256。
3. 根据 SHA-256 查 `file_info`，命中则直接返回，实现秒传。
4. 未命中则 `minioClient.putObject` 上传到 MinIO。
5. 保存 `FileInfo`，包含 objectName、contentType、size、sha256、url。
6. 异步调用 `generateThumbnail`。

### 分片上传

分为三步：

1. `initUpload`：创建 `FileUploadTask`，计算分片数；如果 SHA-256 已存在，直接返回秒传命中。
2. `uploadChunk`：把每个分片写到本地 `data/file-upload-chunks/{uploadId}/{index}.part`。
3. `completeUpload`：校验分片完整性，按顺序合并，计算 SHA-256，上传 MinIO，保存 `FileInfo`。

当前实现是服务端本地合并后再上传 MinIO，不是 MinIO 原生 multipart。优点是实现简单，缺点是大文件会占用应用容器磁盘和合并 IO。

### 预签名 URL

`getPresignedUrl` 使用：

```text
minioClient.getPresignedObjectUrl(...)
```

过期时间是 30 分钟。这样前端可以拿到短期访问地址，不需要暴露 MinIO 密钥。

## 完整项目上传与在线体验

核心类：

- `ProjectController`
- `ProjectServiceImpl`
- `ProjectRuntimeServiceImpl`
- `WorkProjectMapper`
- `WebConfig`
- `InteractionServiceImpl.preview`

### ZIP 项目上传

`ProjectServiceImpl` 的重要常量：

- `MAX_PROJECT_BYTES = 200MB`：上传包大小限制。
- `MAX_UNZIPPED_BYTES = 500MB`：解压后大小限制，防止 zip bomb。
- `MAX_ZIP_ENTRIES = 6000`：文件数量限制。
- `ENTRY_CANDIDATES`：入口探测列表，例如 `dist/index.html`、`frontend/dist/index.html`、`web/index.html`。

`unzip` 有两个安全点：

1. `projectRoot.resolve(entry.getName()).normalize()` 后检查 `target.startsWith(projectRoot)`，防止 zip slip 路径穿越。
2. 累计解压大小和文件数，超过阈值直接失败。

上传成功后会：

1. 找到应用根目录。
2. 找到入口 HTML。
3. 调用 `normalizeHtmlEntry` 把 `/assets/` 改成相对路径 `./assets/`。
4. 调用 `detectRuntimeType` 识别类型。
5. 调用 `workService.publish` 创建作品。
6. 写入 `work_project` 项目元信息。

### 运行类型识别

`detectRuntimeType` 规则：

- 有 `backend/requirements.txt`：`FASTAPI_FULLSTACK`
- 有 `CMakeLists.txt`：`CPP_FULLSTACK`
- 有 `package.json` 或 `frontend/package.json`：`NODE_FRONTEND`
- 否则：`STATIC`

`fillRuntimeHints` 会保存后端/前端命令提示，但用户上传项目不会直接在 Spring 进程里自动执行。

### 静态资源映射

`WebConfig.addResourceHandlers`：

- `/project-assets/**` 映射到本地上传目录 `data/vibecoding-projects`。
- `/seed-projects/**` 映射到 classpath 下的种子项目目录。

所以上传项目的 `previewUrl` 最终类似：

```text
/api/project-assets/{projectKey}/dist/index.html
```

### 种子项目运行

`ProjectRuntimeServiceImpl` 只自动运行可信种子项目。

关键成员：

- `handles`：`ConcurrentHashMap<String, RuntimeHandle>`，记录当前运行进程。
- `seedProjectsPath`：种子项目目录。
- `autoStartSeeds`：应用启动时是否预热种子项目。
- `logPath`：运行日志目录。
- `publicHost`：返回给浏览器访问的 host。
- `bindHost`：子进程监听的 host，Docker 中通常是 `0.0.0.0`。

关键内部类型：

- `SeedRuntimeSpec`：端口、URL、启动超时、启动命令列表。
- `ProcessCommand`：工作目录、环境变量文件、命令、启动后等待时间。
- `RuntimeHandle`：进程列表、状态、端口、日志文件、启动时间、最近访问时间。

启动流程：

1. 根据 `workId` 查 `work_project`。
2. 只允许 `sourceType=SEED` 的项目自动运行。
3. `specFor` 根据 `projectKey` 生成启动命令。
4. 如果端口已经可用，视为运行中。
5. 使用 `ProcessBuilder` 启动子进程，把输出追加到日志文件。
6. 轮询端口直到健康或超时。
7. Raft 项目启动后额外调用 `/api/init_world` 初始化世界。

`InteractionServiceImpl.preview` 会先查 `work_project`。如果存在项目元信息，就调用 `projectRuntimeService.resolvePreviewUrl(project)`，返回真实运行 URL 给前端 iframe 或新窗口。

## JWT 与 RBAC

核心类：

- `AuthServiceImpl`
- `JwtInterceptor`
- `RbacService`
- `AdminController`

`JwtInterceptor` 每个请求都会执行：

1. 读取 `Authorization: Bearer xxx`。
2. 检查 Redis 黑名单 `auth:token:blacklist:{token}`。
3. 使用 `jjwt` 解析 token。
4. 把 `userId` 写入 request attribute。
5. 调用 `RbacService.getRoles(userId)` 查询角色。
6. 把当前用户写入 `AuthContext`。
7. 请求结束后 `AuthContext.clear()`，避免线程复用污染。

`RbacService` 的角色来源：

- 正常用户默认有 `USER`。
- `user.status=1` 兼容为 `ADMIN`。
- 额外读取 `user_role` 表，把 `roleCode` 加入角色集合。

管理员强校验通常调用：

```text
rbacService.requireRole(userId, "ADMIN")
```

## 配置与中间件入口

建议重点看：

- `application.yml`：所有中间件连接信息和 `app.*` 自定义配置。
- `RedisConfig`：RedisTemplate 序列化配置。
- `MinIOConfig`：MinioClient 创建。
- `MybatisPlusConfig`：分页插件。
- `MybatisPlusMetaObjectHandler`：自动填充创建/更新时间。
- `TaskPoolConfig`：`@Async("taskExecutor")` 使用的线程池。
- `WebConfig`：JWT 拦截器和项目静态资源映射。

## 面试回答抓手

如果被问“这个项目技术含量在哪里”，可以按这几条展开：

- 作品主数据在 MySQL，搜索读 ES，发布通过 Outbox + Kafka 做最终一致同步。
- 详情页使用 Redis 缓存，互动状态用 Redis Set，热榜用 Redis ZSet。
- 秒杀用 Redis Lua 保证库存扣减和用户领取标记原子性，再用 Kafka 异步创建订单。
- 消费端用 `processed_event` 表做幂等，避免 Kafka 重复投递造成重复写。
- 文件上传接 MinIO，支持 SHA-256 秒传、分片合并、预签名 URL。
- 上传项目包时做 ZIP 大小、文件数、路径穿越校验，并通过入口探测生成可预览作品。
- 可信种子项目通过 `ProjectRuntimeServiceImpl` 预热真实运行实例，用户上传后端项目保留运行元信息，生产环境应迁移到 Docker Runner 沙箱。

## 当前仍可优化的点

- Outbox 缺少定时补偿扫描和管理端重放。
- 浏览量现在每次详情访问都会触发异步同步，后续可以改成批量刷盘。
- 限流是固定窗口，生产上可以升级滑动窗口 Lua 或令牌桶。
- 分片上传不是 MinIO 原生 multipart，大文件场景可优化。
- 用户上传后端项目还没有独立沙箱、资源配额和反向代理。
- `JwtInterceptor` 对黑名单 token 当前是静默跳过解析，严格模式可以直接返回 401。
