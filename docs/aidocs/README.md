# Vibe Coding AI Docs

这个目录是给后续 Vibe Coding / AI 编程续写使用的模块化文档包。

目标不是替代 `backend-api-list.md`，而是把平台拆成更适合 AI 理解和继续开发的上下文单元。每个文档尽量保持同一种结构：

- 模块目标：这个模块解决什么问题。
- 用户需求：前端或用户期望怎么使用。
- 当前实现：已经落地的 Controller、Service、表、缓存、消息。
- 核心流程：请求从入口到存储、缓存、异步任务的调用链。
- 已知边界：当前还没有做完或生产化不足的地方。
- 后续任务：适合继续交给 Vibe Coding 的增量需求。

## 文档索引

| 文档 | 模块 |
| --- | --- |
| [00-platform-overview.md](00-platform-overview.md) | 平台总览、架构分层、技术栈 |
| [01-auth-user-rbac.md](01-auth-user-rbac.md) | 登录、注册、用户资料、关注、RBAC |
| [02-work-content-search.md](02-work-content-search.md) | 作品发布、列表、详情、搜索、ES 同步 |
| [03-interaction-comments.md](03-interaction-comments.md) | 点赞、收藏、分享、评论、限流、防刷 |
| [04-file-upload-storage.md](04-file-upload-storage.md) | 文件上传、秒传、分片、MinIO、缩略图 |
| [05-project-upload-runtime.md](05-project-upload-runtime.md) | 完整项目上传、项目预览、种子项目运行 |
| [06-token-seckill.md](06-token-seckill.md) | Token 秒杀、Redis Lua、Kafka 异步订单 |
| [07-admin-observability.md](07-admin-observability.md) | 管理员监控、审核、Actuator/Micrometer |
| [08-ai-agent.md](08-ai-agent.md) | AI 标签、摘要、推荐、Agent 任务 |
| [09-async-consistency.md](09-async-consistency.md) | Kafka、Outbox、消费幂等、最终一致性 |
| [10-data-model-and-api-map.md](10-data-model-and-api-map.md) | 数据模型、接口地图、代码入口 |
| [11-vibecoding-next-prompts.md](11-vibecoding-next-prompts.md) | 后续给 Vibe Coding 的开发提示词模板 |
| [12-code-reading-guide.md](12-code-reading-guide.md) | 代码导读、关键成员、中间件调用、算法实现 |
| [13-interview-work-publish-search.md](13-interview-work-publish-search.md) | 面试专题：作品发布与检索 |
| [14-interview-publish-consistency.md](14-interview-publish-consistency.md) | 面试专题：发布一致性设计 |
| [15-interview-token-seckill.md](15-interview-token-seckill.md) | 面试专题：Token 秒杀模块 |
| [16-interview-file-project-upload.md](16-interview-file-project-upload.md) | 面试专题：文件与项目上传 |
| [17-interview-runnable-work-preview.md](17-interview-runnable-work-preview.md) | 面试专题：可运行作品展示 |
| [18-interview-vibecoding-seed-demos.md](18-interview-vibecoding-seed-demos.md) | 面试专题：VibeCoding 示例项目 |
| [19-interview-project-difficulty-authenticity.md](19-interview-project-difficulty-authenticity.md) | 面试专题：项目难点与真实性准备 |
| [20-interview-code-review-agent.md](20-interview-code-review-agent.md) | 面试专题：代码审查 Agent 与 ES+BM25 检索 |

## 推荐使用方式

1. 修改某个模块前，先读对应模块文档和 `10-data-model-and-api-map.md`。
2. 如果涉及异步一致性、Kafka、ES、Redis，额外读 `09-async-consistency.md`。
3. 如果涉及完整项目上传和体验入口，额外读 `05-project-upload-runtime.md`。
4. 如果需要快速理解源码实现，额外读 `12-code-reading-guide.md`。
5. 如果准备面试，优先读 `13` 到 `18` 六份面试专题文档。
6. 给 AI 下任务时，优先提供：
   - 对应模块 md
   - `backend-api-list.md`
   - 相关 Controller / Service / Entity / Mapper
   - 失败日志或期望接口返回示例

## 当前平台定位

Vibe Coding 内容平台不是一个简单作品展示站，而是一个带真实后端能力的内容与项目体验平台：

- 普通作品：标题、内容、封面、标签、评论、点赞、收藏、搜索。
- 可体验项目：静态前端项目可直接托管，可信种子项目可启动真实后端实例。
- 高并发演示点：Token 秒杀、Redis Lua、Kafka 异步订单。
- 一致性演示点：作品发布使用 MySQL 事务 + Outbox + Kafka + ES 最终一致同步。
- 可观测演示点：管理员监控接入 Actuator / Micrometer、Redis、MySQL、Kafka 状态。
- 安全演示点：JWT 登录、Token 黑名单、RBAC 管理员强校验、限流防刷。
