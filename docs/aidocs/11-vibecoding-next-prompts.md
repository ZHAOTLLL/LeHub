# 11. 给 Vibe Coding 的后续提示词模板

## 使用原则

给 AI 下任务时，不要只说“优化一下”。最好提供：

- 要改哪个模块。
- 相关文档。
- 相关代码文件。
- 期望接口行为。
- 不允许破坏的现有行为。
- 需要补哪些测试或手动验证。

下面模板可以直接复制后替换变量。

## 模板 1：新增接口

```text
请基于 Vibe Coding 内容平台实现一个新接口。

阅读上下文：
- docs/aidocs/README.md
- docs/aidocs/{模块文档}.md
- docs/aidocs/10-data-model-and-api-map.md
- docs/backend-api-list.md

需求：
- 新接口路径：
- 请求参数：
- 返回结构：
- 权限要求：
- 数据表影响：
- Redis/ES/Kafka 影响：

实现要求：
- 保持现有 Controller/Service/Mapper 分层。
- 管理员接口必须 RBAC 强校验。
- 写操作需要考虑缓存清理和最终一致性。
- 不要破坏已有接口。

完成后请更新：
- docs/backend-api-list.md
- 对应 docs/aidocs 模块文档
```

## 模板 2：修复 Bug

```text
请修复 Vibe Coding 内容平台的一个 Bug。

现象：
- 

复现步骤：
- 

相关日志：
- 

请重点阅读：
- docs/aidocs/{模块文档}.md
- 相关 Controller:
- 相关 Service:
- 相关 Entity/Mapper:

修复要求：
- 先定位根因，再最小范围修改。
- 不要回滚无关代码。
- 如果涉及缓存、ES、Kafka，请说明一致性影响。
- 修复后给出验证命令或接口调用。
```

## 模板 3：把模拟实现升级成真实实现

```text
请把当前模块里的模拟/占位实现升级成真实实现。

模块：
- 

当前占位行为：
- 

目标真实行为：
- 

需要阅读：
- docs/aidocs/{模块文档}.md
- docs/aidocs/09-async-consistency.md
- 相关代码文件：

约束：
- 本地开发环境仍要能降级运行。
- 外部依赖通过 application.yml 和环境变量配置。
- 不要把密钥写入代码。
- 接口返回结构尽量兼容前端。
```

## 模板 4：性能优化

```text
请对 Vibe Coding 内容平台做性能优化。

目标模块：
- 

当前瓶颈：
- 

期望指标：
- 

需要阅读：
- docs/aidocs/00-platform-overview.md
- docs/aidocs/09-async-consistency.md
- docs/aidocs/{模块文档}.md

优化方向可考虑：
- Redis 缓存
- Redis Lua 原子操作
- Kafka 异步化
- MySQL 索引
- ES 查询优化
- 限流和防刷
- 批处理

要求：
- 不要牺牲正确性。
- 说明缓存一致性策略。
- 说明失败回退策略。
```

## 模板 5：项目运行层生产化

```text
请推进 Vibe Coding 项目运行层生产化。

阅读：
- docs/aidocs/05-project-upload-runtime.md
- docs/plan2.0-project-runtime.md
- docs/plan2.0-capacity-and-safety.md
- docs/plan2.0-runtime-interfaces.md

本次只实现：
- 

不要做：
- 

要求：
- 用户上传代码不能直接在 Spring 进程里运行。
- 需要沙箱边界、资源限制、端口管理、健康检查。
- 运行状态要可查询。
- 管理员要能停止异常实例。
- 更新 docs/aidocs/05-project-upload-runtime.md。
```

## 模板 6：文档同步

```text
请根据当前代码同步 Vibe Coding 文档。

需要同步：
- docs/backend-api-list.md
- docs/aidocs/{模块文档}.md
- src/main/resources/static/manuals/project-handbook.html

要求：
- 只写已经实现的能力，不要把计划写成已完成。
- 明确标注当前边界。
- 接口路径、类名、表名必须和代码一致。
```

## 推荐下一批开发任务

1. 项目运行层增加平台代理 `/api/project-proxy/{projectKey}/**`。
2. Outbox 增加定时补偿重放任务。
3. MinIO 原生 multipart upload。
4. 评论增加回复楼中楼和审核状态。
5. 管理端增加 Kafka consumer lag。
6. Token 秒杀增加 requestId 查询订单和 PROCESSING 超时补偿。
7. 用户上传项目增加 Docker 沙箱 PoC。

