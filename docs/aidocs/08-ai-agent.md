# 08. AI 扩展与 Agent 任务

## 模块目标

提供轻量 AI 辅助能力，用于推荐作品、生成标签、生成摘要和创建 Agent 任务。

当前实现偏规则和本地逻辑，适合先展示产品链路；后续可以接真实 LLM、向量检索和异步任务队列。

## 用户需求

- 发布作品时，系统可以根据标题和正文推荐标签。
- 发布作品时，系统可以生成摘要。
- 首页或详情页可以基于兴趣推荐作品。
- 用户可以创建 Agent 任务并查询任务状态。

## 当前接口

- `POST /api/ai/recommend`
- `POST /api/ai/tags`
- `POST /api/ai/summary`
- `POST /api/agents/tasks`
- `GET /api/agents/tasks/{id}`

## 主要代码

- `AiController`
- `AiServiceImpl`
- `AgentTaskController`
- `WorkRepository`
- `RedisTemplate`

## 当前实现

### AI 推荐

`AiServiceImpl#recommend` 当前复用作品搜索和热度排序逻辑，根据关键词、标签、统计字段返回作品。

### 标签生成

`AiServiceImpl#tags` 使用规则关键词提取：

- Redis
- Kafka
- Elasticsearch / ES
- MinIO
- Spring Boot
- AI
- Agent
- 前端
- 后端

最多返回 5 个候选标签。

### 摘要生成

`AiServiceImpl#summary` 当前使用本地规则截断正文，返回摘要文本和算法说明。

### Agent 任务

`AgentTaskController#create` 把任务写入 Redis：

```text
agent:task:{id}
```

字段包含：

- id
- title
- instruction
- type
- status
- result

当前任务多为模拟或本地即时完成。

## 当前边界

- 没有真正调用外部 LLM。
- 没有向量数据库。
- Agent 任务没有持久化到 MySQL。
- 没有任务队列和后台 worker。
- 没有任务日志、步骤、失败重试。

## AI 续写注意事项

- 接真实 LLM 时，密钥不能写进代码或文档示例，要走环境变量。
- 生成标签和摘要需要保留本地 fallback，避免模型不可用时发布页失效。
- Agent 任务如果变成长任务，应改成异步队列，不要阻塞 HTTP 请求。

## 后续任务

- 接入 OpenAI / Ark / 本地模型配置。
- Agent 任务入 MySQL。
- Agent 任务 Kafka 队列。
- 任务执行日志和步骤流。
- 向量检索：作品内容 embedding、相似作品推荐。

