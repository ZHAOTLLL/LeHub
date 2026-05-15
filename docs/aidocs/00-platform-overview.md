# 00. 平台总览

## 模块目标

Vibe Coding 内容平台用于发布、浏览、搜索和体验 Vibe Coding 作品。作品可以是普通内容，也可以关联一个可预览或可运行的项目包。

平台当前重点展示后端工程能力：

- Spring Boot REST API
- MySQL 业务主库
- Redis 缓存、集合、ZSet、Lua 原子操作、限流
- Elasticsearch 作品搜索和列表
- Kafka 异步事件与最终一致性
- MinIO 对象存储和预签名 URL
- Actuator / Micrometer 管理监控
- JWT + RBAC 权限控制

## 架构分层

```text
前端静态页面
  -> Spring Boot Controller
  -> Service 业务层
  -> Mapper / Repository / Redis / Kafka / MinIO
  -> MySQL / Elasticsearch / Redis / Kafka / MinIO

项目体验层
  -> work_project 元信息
  -> 静态资源托管 / 种子项目运行实例
  -> iframe 预览或新窗口打开
```

## 主要代码入口

- 启动类：`McpGatewayApplication`
- 配置：`common/config/*`
- Controller：`controller/*`
- Service 接口：`service/*`
- Service 实现：`service/imply/*`
- 实体：`entity/*`
- Mapper：`mapper/*`
- ES Repository：`repository/WorkRepository`
- Kafka Consumer：`consumer/*`
- 通用能力：`common/event`、`common/rate`、`common/security`、`common/interceptor`

如果需要按源码阅读实现细节，优先查看 `12-code-reading-guide.md`。该文档按作品发布、热榜、秒杀、文件上传、项目运行、JWT/RBAC 等主线解释关键成员变量、中间件调用点和核心算法。

## 核心数据流

### 内容发布

```text
POST /api/works
  -> WorkController.publish
  -> WorkServiceImpl.publish
  -> MySQL work
  -> outbox_event
  -> WorkPublishConsumer
  -> Elasticsearch work_index
  -> Redis ZSet hot rank
```

### 作品浏览

```text
GET /api/works/{id}
  -> Redis work:info:{id}
  -> Elasticsearch fallback
  -> 异步浏览量累计
  -> WorkVO
```

### 项目体验

```text
GET /api/works/{id}/preview
  -> InteractionServiceImpl.preview
  -> work_project
  -> ProjectRuntimeServiceImpl.resolvePreviewUrl
  -> previewUrl/openUrl
  -> 前端 iframe 加载
```

### Token 秒杀

```text
POST /api/token-events/{id}/claim
  -> Redis Lua 原子校验库存和用户集合
  -> Kafka token-claim-topic 或本地降级 confirm
  -> TokenClaimConsumer
  -> MySQL token_order + user_token_log
```

## 当前边界

- 用户上传的完整后端项目不会直接在 Spring 进程内运行。
- 种子项目是可信项目，当前由 `ProjectRuntimeServiceImpl` 直接启动本地进程。
- 生产化的项目运行层需要 Docker / Firecracker 沙箱、端口分配、资源配额、健康检查和反向代理。
- Outbox 已入表并可异步发送，但还需要补偿重试调度器和管理端重放能力。
- 分片上传当前先合并到本地临时目录，再上传 MinIO；不是 MinIO 原生 multipart。
