# 10. 数据模型与接口地图

## 目的

这篇文档给 AI 快速定位代码入口。后续修改某个功能时，先从这里找到 Controller、Service、表和接口，再打开对应模块文档。

## 数据模型

| 表 | 说明 |
| --- | --- |
| `user` | 用户基础资料、账号、密码、统计 |
| `user_role` | 用户角色，支持 RBAC |
| `user_follow` | 关注关系 |
| `work` | 作品主表 |
| `work_comment` | 作品评论 |
| `work_project` | 作品关联的可体验项目 |
| `file_info` | 文件元信息 |
| `file_upload_task` | 分片上传任务 |
| `token_event` | Token 秒杀活动 |
| `token_order` | 秒杀订单 |
| `user_token_log` | 用户 Token 流水 |
| `outbox_event` | 异步事件 Outbox |
| `processed_event` | Kafka 消费幂等记录 |

## Controller 地图

| Controller | Base Path | 职责 |
| --- | --- | --- |
| `AuthController` | `/auth` | 登录、登出、当前用户 |
| `UserController` | `/user` | 注册、单数用户资料兼容路径 |
| `UsersController` | `/users` | 用户资料、关注、用户作品 |
| `WorkController` | `/works` | 作品、互动、评论入口 |
| `CommentController` | `/comments` | 评论删除 |
| `FileController` | `/files` | 文件上传、分片、URL |
| `ProjectController` | `/projects` | 项目上传、运行实例 |
| `TokenEventController` | `/token-events` | 秒杀活动 |
| `TokenOrderController` | `/token-orders` | 秒杀订单 |
| `UserTokenController` | `/users/me` | 我的 Token 余额 |
| `AdminController` | `/admin` | 管理员监控、审核 |
| `AiController` | `/ai` | AI 推荐、标签、摘要 |
| `AgentTaskController` | `/agents/tasks` | Agent 任务 |

## Service 地图

| Service | 实现类 | 职责 |
| --- | --- | --- |
| `AuthService` | `AuthServiceImpl` | 登录、登出、当前用户 |
| `UserService` | `UserServiceImpl` | 注册、用户资料 |
| `UserRelationService` | `UserRelationServiceImpl` | 关注、资料修改、用户作品 |
| `WorkService` | `WorkServiceImpl` | 作品发布、查询、同步 ES |
| `InteractionService` | `InteractionServiceImpl` | 点赞、收藏、分享、评论、预览 |
| `FileService` | `FileServiceImpl` | 上传、分片、MinIO、缩略图 |
| `ProjectService` | `ProjectServiceImpl` | ZIP 项目上传和元信息 |
| `ProjectRuntimeService` | `ProjectRuntimeServiceImpl` | 种子项目运行实例 |
| `TokenEventService` | `TokenEventServiceImpl` | 秒杀、订单、Token 流水 |
| `AdminService` | `AdminServiceImpl` | 管理监控、审核 |
| `AiService` | `AiServiceImpl` | AI 规则能力 |
| `HotRankService` | `HotRankServiceImpl` | Redis ZSet 热榜 |

## Mapper 地图

| Mapper | 表 |
| --- | --- |
| `UserMapper` | `user` |
| `UserRoleMapper` | `user_role` |
| `UserFollowMapper` | `user_follow` |
| `WorkMapper` | `work` |
| `WorkCommentMapper` | `work_comment` |
| `WorkProjectMapper` | `work_project` |
| `FileMapper` | `file_info` |
| `FileUploadTaskMapper` | `file_upload_task` |
| `TokenEventMapper` | `token_event` |
| `TokenOrderMapper` | `token_order` |
| `UserTokenLogMapper` | `user_token_log` |
| `OutboxEventMapper` | `outbox_event` |
| `ProcessedEventMapper` | `processed_event` |

## API 地图

### 认证用户

- `POST /api/auth/login`
- `POST /api/auth/logout`
- `GET /api/auth/me`
- `POST /api/user/register`
- `GET /api/users/{id}`
- `PUT /api/users/me`
- `POST /api/users/{id}/follow`
- `DELETE /api/users/{id}/follow`

### 作品

- `POST /api/works`
- `GET /api/works`
- `GET /api/works/{id}`
- `PUT /api/works/{id}`
- `DELETE /api/works/{id}`
- `GET /api/works/hot`
- `GET /api/works/recommend`
- `GET /api/works/{id}/preview`

### 互动

- `POST /api/works/{id}/like`
- `DELETE /api/works/{id}/like`
- `POST /api/works/{id}/favorite`
- `DELETE /api/works/{id}/favorite`
- `POST /api/works/{id}/share`
- `GET /api/works/{id}/comments`
- `POST /api/works/{id}/comments`
- `DELETE /api/comments/{id}`

### 文件和项目

- `POST /api/files/upload`
- `POST /api/files/multipart/init`
- `POST /api/files/multipart/{uploadId}/chunks/{chunkIndex}`
- `POST /api/files/multipart/{uploadId}/complete`
- `GET /api/files/{id}`
- `GET /api/files/{id}/url`
- `GET /api/files/{id}/presigned-url`
- `POST /api/projects/upload`
- `GET /api/projects/{workId}/runtime/status`
- `GET /api/projects/{workId}/runtime/url`

### 秒杀

- `GET /api/token-events/current`
- `POST /api/token-events/{id}/claim`
- `GET /api/token-orders/{id}`
- `GET /api/users/me/tokens`

### 管理

- `GET /api/admin/overview`
- `GET /api/admin/metrics/traffic`
- `GET /api/admin/metrics/actuator`
- `GET /api/admin/metrics/kafka`
- `GET /api/admin/metrics/redis`
- `GET /api/admin/metrics/mysql`
- `GET /api/admin/project-runtimes`
- `GET /api/admin/works/pending`
- `POST /api/admin/works/{id}/approve`
- `POST /api/admin/works/{id}/reject`
- `GET /api/admin/logs`

