# 07. 管理员监控与可观测性

## 模块目标

提供管理员后台能力：平台总览、流量指标、Kafka/Redis/MySQL 状态、作品审核、运行实例列表、系统日志。

## 用户需求

- 管理员能看到用户数、作品数、文件数、待审核数。
- 管理员能看到接口流量和 JVM/HTTP 指标。
- 管理员能检查 Kafka、Redis、MySQL 状态。
- 管理员能审核作品。
- 管理员能查看项目运行实例。
- 所有管理员接口都必须后端强校验 ADMIN。

## 当前接口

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

## 主要代码

- `AdminController`
- `AdminServiceImpl`
- `RbacService`
- `ProjectRuntimeServiceImpl`
- `application.yml` management 配置

## 权限模型

`AdminController` 每个接口都调用：

```java
requireAdmin(userId)
```

内部执行：

```java
rbacService.requireRole(userId, "ADMIN")
```

管理员角色来自 `user_role` 表。

## Actuator / Micrometer

`application.yml` 暴露：

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
```

管理端可以读取：

- JVM 内存
- HTTP 请求指标
- 数据库连接池指标
- Prometheus 格式指标

## Redis 指标

`AdminServiceImpl#redisMetrics` 通过 `RedisConnectionFactory` 执行：

- `PING`
- `DBSIZE`
- `INFO stats`

同时读取热榜 ZSet 大小：

```text
work:hot:rank
```

## MySQL 指标

当前主要统计业务表行数和连接摘要。慢查询信息目前是说明字段，后续可接：

- `performance_schema`
- 数据库连接池 metrics
- 慢 SQL 日志采集

## Kafka 指标

当前读取配置状态：

- `app.kafka.enabled`
- `spring.kafka.bootstrap-servers`
- 约定 topic 和 consumer group

后续可以接 Kafka AdminClient 查询 topic、consumer lag。

## 审核流程

待审核作品查询 MySQL：

```text
work.status = 0
```

审核通过：

```text
status = 1
同步 MySQL / ES
```

审核拒绝：

```text
status = 2
同步 MySQL / ES
```

## AI 续写注意事项

- 新增管理接口必须强制 ADMIN 校验。
- 监控接口不要只返回假数据；优先从 Actuator、Redis、MySQL、Kafka AdminClient 获取。
- 审核状态改变后必须同步 ES，否则前端列表可能仍可搜到旧状态。

## 后续任务

- Kafka consumer lag 监控。
- Outbox 管理台：失败事件列表、手动重放。
- 慢 SQL 面板。
- 审计日志表。
- 项目运行实例 kill/rebalance/pin-runtime 接口。

