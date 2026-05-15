# Vibe Coding 后端接口清单

更新时间：2026-05-14

当前结论：后端接口已从 Demo 直写链路升级到一版更真实的工程实现。前端已真实调用作品列表、搜索、详情、热榜、推荐、发布、修改、删除、注册、登录、评论、点赞收藏、作者主页、个人资料、文件上传、项目上传、Token 秒杀、管理员监控、AI 扩展和 Agent 任务。当前新增了 Redis Lua 秒杀预扣、Kafka/Outbox 异步事件、Redis ZSet 热榜、RBAC 管理员强校验、Micrometer/Actuator 指标接口、评论分页与限流、文件分片上传/秒传/预签名 URL 等能力。

状态说明：

- `✅ 后端可用`：后端已实现，可直接给前端接入。
- `🟢 前端已接入`：前端已经真实调用该后端接口。
- `🟡 待前端接入`：后端可用，但当前前端仍可能使用模拟数据或未调用。

## 1. 当前前端真实调用情况

- `🟢 前端已接入` 首页作品流：调用 `GET /api/works`。
  - 实现细节：`WorkController#listWorks` 调用 `WorkServiceImpl#listWorks`，使用 Spring Data Elasticsearch 的 `WorkRepository` 查询 `work_index`，支持分页、标签、关键词和排序。
- `🟢 前端已接入` 搜索页：调用 `GET /api/works?keyword=xxx`，标签筛选调用 `GET /api/works?tag=xxx`。
  - 实现细节：关键词使用 `WorkRepository#searchByKeyword` 的 ES `match` 查询，标签使用 `searchByTag`。
- `🟢 前端已接入` 登录弹窗：可改用 `POST /api/auth/login`，不需要继续临时复用注册接口。
  - 实现细节：`AuthController#login` 调用 `AuthServiceImpl#login`，用 `BCrypt.checkpw` 校验密码，用 `jjwt` 签发 Bearer Token。
- `🟢 前端已接入` 发布页：调用 `POST /api/files/upload` 和 `POST /api/works`。
  - 实现细节：作品发布使用 Redisson 用户级锁、MySQL 事务落库、Outbox 事件保存；Kafka 开启时异步消费同步 ES 和热榜，关闭时本地降级同步。
- `🟢 前端已接入` 作品详情：调用 `GET /api/works/{id}`。
  - 实现细节：详情优先读 Redis 缓存，未命中读 ES，并异步累计浏览量。
- `🟢 前端已接入` 评论区：后端已提供评论分页列表、发布、删除接口。
  - 实现细节：评论落 `work_comment` 表，支持分页查询、限流、短窗口重复评论拦截；发布和删除会同步更新作品计数并回写 Redis ZSet 热榜。
- `🟢 前端已接入` 热榜：调用 `GET /api/works/hot`。
  - 实现细节：当前以 Redis ZSet `work:hot:rank` 作为热榜主排序层，点赞、收藏、评论、分享、浏览回写后同步刷新分值。
- `🟢 前端已接入` 推荐作品：调用 `GET /api/works/recommend`，首页侧栏可刷新展示。
  - 实现细节：当前后端按最新作品返回，后续可替换为 `/api/ai/recommend` 的规则/模型推荐。
- `🟢 前端已接入` 作品管理：作者可在详情弹窗调用 `PUT /api/works/{id}` 和 `DELETE /api/works/{id}`。
  - 实现细节：`WorkServiceImpl#updateWork/deleteWork` 校验 `userId` 作者身份，更新 MySQL 后同步 ES，并清理 Redis 详情缓存。
- `🟢 前端已接入` 文件验证台：发布页侧栏调用 `POST /api/files/upload`、`GET /api/files/{id}`、`GET /api/files/{id}/url`、`GET /api/files/{id}/presigned-url`、`POST /api/files/{id}/thumbnail`。
  - 实现细节：`FileController` 调用 `FileService`，文件元信息落 `file_info` 表，支持 SHA-256 秒传、预签名 URL 和异步缩略图字段回填。
- `🟢 前端已接入` 可体验项目上传：发布页可上传完整 ZIP 项目包，调用 `POST /api/projects/upload`，上传后创建作品并生成预览入口。
  - 实现细节：项目包解压到 `data/vibecoding-projects/{projectKey}`，元信息落 `work_project` 表，静态入口通过 `/api/project-assets/{projectKey}/...` 访问。
- `🟢 前端已接入` Token 秒杀：后端已提供活动、领取、订单、余额接口。
  - 实现细节：`TokenEventServiceImpl` 使用 Redis Lua 原子预扣库存和去重集合，Kafka 开启时异步创建订单；`processed_event` 防重复消费，订单状态支持 `PROCESSING` 轮询到 `SUCCESS`。
- `🟢 前端已接入` 管理员监控：后端已提供总览、流量、Actuator、Kafka、Redis、MySQL、审核和日志接口。
  - 实现细节：`AdminController` 已做 RBAC 管理员强校验；`AdminServiceImpl` 聚合 Mapper、RedisConnectionFactory、Micrometer `MeterRegistry`、Actuator `HealthEndpoint` 和 ES/DB 状态。
- `🟢 前端已接入` 项目学习手册：访问 `/api/manuals/project-handbook.html` 查看静态 HTML 项目手册。
  - 实现细节：手册覆盖系统架构、模块拆解、请求链路、数据存储、种子项目运行、性能升级路线和当前缺口。

## 2. 认证与用户

- `🟢 前端已接入` `POST /api/auth/login` 用户登录，返回 token 和用户信息。
  - 实现细节：新增 `AuthController#login`、`AuthServiceImpl#login`、`AuthLoginDTO`、`AuthLoginVO`；密码用 Hutool `BCrypt` 校验，Token 用 `jjwt` HS256 签发。
- `🟢 前端已接入` `POST /api/auth/logout` 退出登录。
  - 实现细节：`AuthServiceImpl#logout` 将 Bearer Token 写入 Redis 黑名单 `auth:token:blacklist:*`，`JwtInterceptor` 解析前检查黑名单。
- `🟢 前端已接入` `GET /api/auth/me` 获取当前登录用户。
  - 实现细节：`JwtInterceptor` 解析 JWT 后写入 request attribute `userId`，并通过 `RbacService` 装配 `USER`/`ADMIN` 角色集合；接口也兼容临时请求头 `userId`。
- `🟢 前端已接入` `POST /api/user/register` 用户注册。
  - 实现细节：`UserController#register` 调用 `UserServiceImpl#register`，Redisson 锁防重复提交，MyBatis-Plus 写 `user` 表，密码 BCrypt 加密。
- `🟢 前端已接入` `GET /api/user/{id}` 获取用户资料。
  - 实现细节：`UserServiceImpl#getUserById` 优先读 Redis `user:info:{id}`，未命中读 MySQL。
- `🟢 前端已接入` `GET /api/users/{id}` 复数用户资料路径。
  - 实现细节：新增 `UsersController#getUser` 作为规范复数路径，复用 `UserService#getUserById`。
- `🟢 前端已接入` `PUT /api/users/me` 修改个人资料。
  - 实现细节：`UsersController#updateMe` 调用 `UserRelationServiceImpl#updateMe`，支持更新昵称、头像、简介、邮箱、手机号。
- `🟢 前端已接入` `POST /api/users/{id}/follow` 关注用户。
  - 实现细节：新增 `user_follow` 表、`UserFollow` 实体、`UserFollowMapper`；`follow` 方法写关注关系并更新双方关注数/粉丝数。
- `🟢 前端已接入` `DELETE /api/users/{id}/follow` 取消关注。
  - 实现细节：`UserRelationServiceImpl#unfollow` 逻辑删除关注关系，并回退双方计数。
- `🟢 前端已接入` `GET /api/users/{id}/works` 用户作品列表。
  - 实现细节：`UsersController#works` 复用 `WorkService#listWorks`，内部通过 `WorkQueryDTO.userId` 查询 ES。
- `🟢 前端已接入` `GET /api/users/{id}/followers` 粉丝列表。
  - 实现细节：`UserRelationServiceImpl#followers` 查询 `user_follow.follow_user_id`，再批量装配用户资料并清空密码。
- `🟢 前端已接入` `GET /api/users/{id}/following` 关注列表。
  - 实现细节：`UserRelationServiceImpl#following` 查询 `user_follow.user_id`，返回被关注用户列表。

## 3. 作品系统

- `🟢 前端已接入` `POST /api/works` 发布作品，要求请求头 `userId`。
  - 实现细节：`@PostMapping` + `@Valid @RequestBody WorkPublishDTO`；MySQL 事务写 `work` 和 `outbox_event`，Kafka 开启时异步消费同步 ES 和热榜，关闭时本地立即补偿。
- `🟢 前端已接入` `GET /api/works` 作品列表，支持 `page`、`size`、`keyword`、`tag`、`userId`、`sort`。
  - 实现细节：`WorkQueryDTO` 承接查询参数，`WorkRepository` 负责 ES 分页和排序。
- `🟢 前端已接入` `GET /api/works/{id}` 作品详情。
  - 实现细节：`WorkServiceImpl#getWorkById` 返回 `WorkVO`，包含作者信息、点赞状态、收藏状态。
- `🟢 前端已接入` `PUT /api/works/{id}` 修改作品，要求请求头 `userId`。
  - 实现细节：作者校验后更新标题、正文、封面、标签，保存 MySQL/ES 并删除 Redis 缓存。
- `🟢 前端已接入` `DELETE /api/works/{id}` 删除作品，要求请求头 `userId`。
  - 实现细节：作者校验后 MySQL 逻辑删除、ES 删除索引、用户作品数递减。
- `🟢 前端已接入` `GET /api/works/hot` 热榜列表。
  - 实现细节：Controller 构造 `sort=hot` 的 `WorkQueryDTO`，服务层优先从 Redis ZSet 读取作品 ID，再回表/回 ES 组装 VO。
- `🟢 前端已接入` `GET /api/works/recommend` 推荐作品列表，当前先按最新作品返回。
  - 实现细节：Controller 构造 `sort=new` 的 `WorkQueryDTO`，后续可切到 `AiService#recommend`。
- `🟢 前端已接入` 搜索当前使用 `GET /api/works?keyword=xxx`。
  - 实现细节：未新增 `/api/search/works`，搜索能力集中在 `WorkRepository#searchByKeyword`。
- `🟢 前端已接入` `GET /api/works/{id}/preview` 获取作品预览页或预览资源信息。
  - 实现细节：`InteractionServiceImpl#preview` 返回 `PreviewVO`；内置两个真实静态作品页 `/api/works/async-pipeline.html` 和 `/api/works/masonry-studio.html`，其他作品返回元信息。

## 4. 互动系统

- `🟢 前端已接入` `POST /api/works/{id}/like` 点赞作品。
  - 实现细节：`WorkController#like` 调用 `InteractionServiceImpl#like`，Redis Set `work:like:{id}` 防重复，并增加 Redis 限流，计数同步 MySQL/ES/ZSet 热榜。
- `🟢 前端已接入` `DELETE /api/works/{id}/like` 取消点赞。
  - 实现细节：从 Redis Set 移除用户 ID，计数最低回退到 0，并清理作品详情缓存。
- `🟢 前端已接入` `POST /api/works/{id}/favorite` 收藏作品。
  - 实现细节：Redis Set `work:favorite:{id}` 保存收藏关系，配合限流与幂等控制，`favoriteCount` 同步到 MySQL/ES/ZSet。
- `🟢 前端已接入` `DELETE /api/works/{id}/favorite` 取消收藏。
  - 实现细节：`InteractionServiceImpl#unfavorite` 删除 Redis 成员并回写计数。
- `🟢 前端已接入` `POST /api/works/{id}/share` 分享计数。
  - 实现细节：`InteractionServiceImpl#share` 增加 `shareCount`，更新 ES 和 MySQL 中的作品统计。
- `🟢 前端已接入` `GET /api/works/{id}/comments` 评论列表。
  - 实现细节：新增 `page`、`size` 参数，分页查询 `work_comment` 并按 `create_time` 倒序返回。
- `🟢 前端已接入` `POST /api/works/{id}/comments` 发表评论。
  - 实现细节：`@Valid @RequestBody CommentCreateDTO` 校验非空内容，保存评论时冗余作者昵称和头像，增加用户级限流和 30 秒短窗口重复内容去重。
- `🟢 前端已接入` `DELETE /api/comments/{id}` 删除评论。
  - 实现细节：`CommentController#deleteComment` 调用 `InteractionServiceImpl#deleteComment`，评论作者或管理员可删，采用逻辑删除。

## 5. 文件系统

- `🟢 前端已接入` `POST /api/files/upload` 上传封面、图片或作品资源。
  - 实现细节：`FileController#upload` 使用 `@RequestParam MultipartFile file` 接收文件，服务层计算 SHA-256，命中则秒传复用，未命中则上传 MinIO 并保存 `file_info`。
- `🟢 前端已接入` `GET /api/files/{id}` 获取文件元信息。
  - 实现细节：`FileController#getFileInfo` 根据 ID 查询 `FileInfo`。
- `🟢 前端已接入` `GET /api/files/{id}/url` 获取文件访问 URL。
  - 实现细节：`FileController#getFileUrl` 返回文件可访问地址。
- `✅ 后端可用` `GET /api/files/{id}/presigned-url` 获取 MinIO 预签名 URL。
  - 实现细节：通过 `MinioClient#getPresignedObjectUrl` 生成 30 分钟有效期下载地址。
- `🟢 前端已接入` `POST /api/files/{id}/thumbnail` 生成缩略图。
  - 实现细节：`FileController#createThumbnail` 异步回填 `thumbnailUrl`；当前图片文件先直接复用原图。
- `✅ 后端可用` `POST /api/files/multipart/init` 初始化分片上传。
  - 实现细节：创建 `file_upload_task`，计算总分片；若 `sha256` 已存在则直接返回秒传结果。
- `✅ 后端可用` `POST /api/files/multipart/{uploadId}/chunks/{chunkIndex}` 上传单个分片。
  - 实现细节：分片先落本地临时目录 `data/file-upload-chunks/{uploadId}`，待全部完成后合并。
- `✅ 后端可用` `POST /api/files/multipart/{uploadId}/complete` 完成分片上传。
  - 实现细节：合并分片、做 SHA-256 校验、上传 MinIO、写入 `file_info`、异步生成缩略图。

## 5.1 可运行项目系统

- `🟢 前端已接入` 系统启动加载三个默认项目作品。
  - 实现细节：`ElasticsearchSeedConfig` 新增 LeStok、Groundnet、Raft 大战场档案账本三条作品种子，并写入 `work_project` 项目元信息；静态资源通过 `/api/seed-projects/**` 暴露。
- `🟢 前端已接入` `GET /api/works/{id}/preview` 获取项目体验入口。
  - 实现细节：`InteractionServiceImpl#preview` 优先读取 `work_project`；种子项目会调用 `ProjectRuntimeService#resolvePreviewUrl` 预热运行实例并返回真实运行地址。LeStok 体验入口为 `18011` 前端，后端为 `18001`；Raft 桥入口为 `18003`，启动后再触发世界初始化。
- `🟢 前端已接入` `POST /api/projects/upload` 上传完整 ZIP 项目包。
  - 请求参数：`title`、`summary`、`tags`、`file`。当前支持 ZIP，入口探测顺序包含 `dist/index.html`、`build/index.html`、`index.html`、`frontend/dist/index.html`、`frontend/index.html`、`web/index.html`。
  - 实现细节：上传后自动创建作品，识别 `STATIC`、`NODE_FRONTEND`、`FASTAPI_FULLSTACK`、`CPP_FULLSTACK` 类型，并保存后端/前端运行命令提示。
- `✅ 后端可用` `POST /api/projects/{workId}/runtime/start` 启动可信种子项目运行实例。
  - 实现细节：当前仅允许 `sourceType=SEED` 的项目自动运行；用户上传项目暂不在服务端自动执行。
- `✅ 后端可用` `POST /api/projects/{workId}/runtime/stop` 停止项目运行实例。
  - 实现细节：停止 `ProjectRuntimeServiceImpl` 管理的子进程，释放当前运行句柄。
- `✅ 后端可用` `GET /api/projects/{workId}/runtime/status` 查询项目运行状态。
  - 实现细节：返回 `RUNNING`、`STARTING`、`STOPPED`、`FAILED`，包含端口、URL、日志文件路径和 Pin 状态。
- `✅ 后端可用` `GET /api/projects/{workId}/runtime/url` 获取项目体验 URL。
  - 实现细节：对种子项目会确保运行后返回真实 URL；静态或上传项目返回已保存入口。
- `✅ 后端可用` `GET /api/admin/project-runtimes` 管理端查看项目运行实例。
  - 实现细节：聚合三个默认种子项目运行状态、端口、URL、日志路径和常驻标识。

当前边界：三个默认种子项目是可信代码，当前可由 Spring Boot 启动预热；用户上传项目仍只支持静态入口托管和运行配置保存，不在服务端自动执行后端代码。生产化版本应接 Docker/Firecracker 等沙箱、端口分配、健康检查、日志隔离和反向代理后再开放自动运行。

### 5.2 可运行项目系统 Plan 2.0 待实现接口

目标：把平台从“项目包展示”升级为“项目运行托管”。默认种子项目可随 Spring Boot 启动预热；用户上传项目按热度、资源预算和隔离等级调度运行。

- `🟡 待前端接入` `POST /api/projects/{id}/deploy` 构建/部署项目。
  - 计划实现：创建部署任务，解析 `vibe-project.yml` 或自动探测技术栈，构建镜像/运行目录，写入 `project_deployment` 表。
- `🟡 待前端接入` `GET /api/projects/{id}/deployments/latest` 查询最近一次部署状态。
  - 计划实现：返回 `PENDING`、`BUILDING`、`READY`、`FAILED`、`STOPPED`，包含构建日志摘要、入口 URL 和失败原因。
- `🟡 待前端接入` `POST /api/projects/{id}/runtime/start` 启动项目运行实例。
  - 计划实现：对种子项目可走本地进程；对用户上传项目默认走 Docker 沙箱，分配端口、CPU、内存和超时时间。
- `🟡 待前端接入` `POST /api/projects/{id}/runtime/stop` 停止项目运行实例。
  - 计划实现：释放端口和容器/进程，更新运行状态，保留最近日志。
- `🟡 待前端接入` `GET /api/projects/{id}/runtime/status` 查询运行状态。
  - 计划实现：返回 `STARTING`、`RUNNING`、`SLEEPING`、`STOPPING`、`FAILED`，包含健康检查、最近访问时间、资源使用量和冷启动预计等待时间。
- `🟡 待前端接入` `GET /api/projects/{id}/runtime/logs?tail=200` 查看运行日志。
  - 计划实现：用于作者排障；普通访问者只展示简化错误态，避免泄露环境变量。
- `🟡 待前端接入` `GET /api/projects/{id}/runtime/url` 获取可访问体验 URL。
  - 计划实现：如果实例正在运行，返回网关代理地址；如果休眠，返回启动任务并提示等待。
- `🟡 待前端接入` `POST /api/projects/{id}/runtime/wakeup` 唤醒休眠项目。
  - 计划实现：进入启动队列，按优先级和资源预算调度。
- `🟡 待前端接入` `POST /api/admin/projects/{id}/pin-runtime` 管理员设置常驻运行。
  - 计划实现：默认种子项目或高价值项目可常驻，跳过冷启动。
- `🟡 待前端接入` `GET /api/admin/project-runtimes` 管理端运行实例列表。
  - 计划实现：展示实例、端口、容器 ID、CPU/内存、最近访问、健康状态和成本估算。
- `🟡 待前端接入` `POST /api/admin/project-runtimes/rebalance` 运行实例再平衡。
  - 计划实现：按 LRU、热度、资源占用停止低优先级项目，保留种子和热门项目。
- `🟡 待前端接入` `POST /api/admin/project-runtimes/{id}/kill` 强制终止异常实例。
  - 计划实现：处理死循环、内存暴涨、端口异常占用等情况。

## 6. Token 秒杀活动

- `🟢 前端已接入` `GET /api/token-events/current` 当前活动信息、库存、倒计时。
  - 实现细节：`TokenEventController#current` 调用 `TokenEventServiceImpl#current`；没有活动时自动创建默认种子活动，库存同步到 Redis `token:event:stock:{id}`。
- `🟢 前端已接入` `POST /api/token-events/{id}/claim` 参与秒杀。
  - 实现细节：`TokenEventServiceImpl#claim` 使用 Redis Lua 原子校验库存和重复领取；Kafka 开启时发送 `token-claim-topic` 消息并先返回 `PROCESSING` 订单，消费者幂等落单后更新为 `SUCCESS`。
- `🟢 前端已接入` `GET /api/token-orders/{id}` 查询秒杀订单状态。
  - 实现细节：`TokenOrderController#order` 通过 `TokenOrderMapper#selectById` 查询订单。
- `🟢 前端已接入` `GET /api/users/me/tokens` 查询我的 token 余额和记录。
  - 实现细节：`UserTokenController#tokens` 聚合 `user_token_log`，返回余额和流水列表。

当前实现：Redis Lua + 去重集合负责预扣，Kafka 开启时异步下单，关闭时本地同步确认；`processed_event` 表处理消费幂等，前端可轮询订单状态。

## 7. 管理员监控

- `🟢 前端已接入` `GET /api/admin/overview` 管理端总览指标。
  - 实现细节：`AdminServiceImpl#overview` 聚合用户数、ES 作品数、文件数、待审核作品数。
- `🟢 前端已接入` `GET /api/admin/metrics/traffic` 请求趋势。
  - 实现细节：`AdminServiceImpl#trafficMetrics` 读取 Micrometer `http.server.requests`、线程池等指标，返回实时流量摘要。
- `✅ 后端可用` `GET /api/admin/metrics/actuator` Actuator / Micrometer 核心指标。
  - 实现细节：聚合 `HealthEndpoint`、JVM 内存、CPU、Tomcat 忙线程等运行时指标。
- `🟢 前端已接入` `GET /api/admin/metrics/kafka` Kafka topic、消费组和配置状态。
  - 实现细节：读取 `app.kafka.enabled` 和 `spring.kafka.bootstrap-servers`，返回当前 topic 约定和消费组。
- `🟢 前端已接入` `GET /api/admin/metrics/redis` Redis 命中率、连接数相关摘要。
  - 实现细节：通过 `RedisConnectionFactory` 执行 `PING`、`DBSIZE`、`INFO stats`，并读取热榜 ZSet 大小。
- `🟢 前端已接入` `GET /api/admin/metrics/mysql` MySQL 连接和慢查询摘要。
  - 实现细节：当前用 MyBatis-Plus Mapper 返回核心业务表行数摘要，慢查询说明字段保留后续接入 `performance_schema`。
- `🟢 前端已接入` `GET /api/admin/works/pending` 待审核作品。
  - 实现细节：`AdminServiceImpl#pendingWorks` 查询 MySQL `work.status=0` 的作品。
- `🟢 前端已接入` `POST /api/admin/works/{id}/approve` 审核通过。
  - 实现细节：`AdminServiceImpl#approveWork` 将作品 `status` 更新为 1，并同步 MySQL/ES。
- `🟢 前端已接入` `POST /api/admin/works/{id}/reject` 审核拒绝。
  - 实现细节：`AdminServiceImpl#rejectWork` 将作品 `status` 更新为 2，并同步 MySQL/ES。
- `🟢 前端已接入` `GET /api/admin/logs` 系统事件日志。
  - 实现细节：当前仍返回本地系统事件结构，字段包含时间、级别和消息；管理员类接口现已走后端 RBAC 强校验。

## 8. AI 扩展

- `🟢 前端已接入` `POST /api/ai/recommend` AI 推荐作品。
  - 实现细节：`AiController#recommend` 调用 `AiServiceImpl#recommend`，当前按关键词和热度复用 ES 搜索结果。
- `🟢 前端已接入` `POST /api/ai/tags` 根据标题和正文生成标签。
  - 实现细节：`AiServiceImpl#tags` 使用规则关键词提取，返回最多 5 个候选标签。
- `🟢 前端已接入` `POST /api/ai/summary` 生成作品摘要。
  - 实现细节：`AiServiceImpl#summary` 使用本地规则截断摘要，返回摘要文本和算法说明。
- `🟢 前端已接入` `POST /api/agents/tasks` 创建 Agent 任务。
  - 实现细节：`AgentTaskController#create` 写 Redis `agent:task:{id}`，保存任务标题、指令、类型、状态和结果。
- `🟢 前端已接入` `GET /api/agents/tasks/{id}` 查询 Agent 任务状态。
  - 实现细节：`AgentTaskController#get` 从 Redis 读取任务，找不到时返回 `NOT_FOUND` 状态。

## 9. 当前前端接入说明

1. 登录弹窗已拆分登录和注册，登录走 `POST /api/auth/login`，注册走 `POST /api/user/register`。
2. 作品详情已接入预览、评论、点赞、收藏、分享、修改和删除。
3. 作者主页已接入用户资料、用户作品、粉丝、关注、关注和取消关注。
4. Token 页面已接入当前活动、领取、订单查询和 Token 余额。
5. 管理员页面已接入总览、指标、审核和日志；发布页已接入 AI 标签、摘要和 Agent 任务。
