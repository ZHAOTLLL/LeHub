# 20. 面试专题：代码审查 Agent 与 ES+BM25 检索

## 模块目标

代码审查 Agent 的目标是：用户上传 Vibe Coding 项目后，平台可以自动理解项目结构、检索关键代码、分析构建风险，并为后续自动构建/启动提供依据。

第一版没有直接上向量库，而是使用 Elasticsearch + BM25 做轻量 RAG。

## 为什么先用 ES+BM25

原因有三个：

- 项目已经依赖 Elasticsearch，复用成本低。
- 代码审查经常依赖精确关键词：类名、函数名、文件名、错误日志、依赖名。
- 上传项目后先建轻量索引，可以避免把整个代码仓库塞给大模型，节省 token。

## 索引入口

上传项目走：

```text
POST /api/projects/upload
```

上传成功后：

```text
ProjectServiceImpl.uploadProject
  -> 解压 ZIP
  -> 识别 appRoot / runtimeType
  -> 写入 .env.local / .env / backend/.env 大模型配置
  -> 创建 work 和 work_project
  -> CodeReviewIndexService.indexProject(project)
  -> CodeReviewAgentService.reviewProject(project)
```

代码入口：

```text
src/main/java/com/example/mcpgateway/service/imply/CodeReviewIndexServiceImpl.java
src/main/java/com/example/mcpgateway/service/imply/CodeReviewAgentServiceImpl.java
src/main/java/com/example/mcpgateway/service/imply/ArkLlmClient.java
```

代码审查报告查询：

```text
GET /api/agents/tasks/code-review/{workId}
```

## 索引内容

ES 文档：

```text
ProjectCodeChunk
```

索引名：

```text
project_code_chunk_index
```

主要字段：

- `workId`
- `projectKey`
- `runtimeType`
- `filePath`
- `fileName`
- `extension`
- `language`
- `category`
- `symbols`
- `content`
- `startLine`
- `endLine`

其中 `symbols` 是从代码片段里提取的类名、函数签名、方法定义等摘要。

## 切片策略

第一版按行切片：

- 每片约 80 行。
- 片间保留 12 行 overlap。
- 单文件最大 256KB。
- 最多索引 1200 个文件。

跳过目录：

```text
.git
node_modules
dist
build
target
.venv
__pycache__
coverage
```

这样可以避免依赖目录和构建产物污染检索。

另外，`.env`、`.env.local`、`.env.*` 不进入代码索引。平台会给新上传项目写入本地演示所需的 Ark API 配置，但不会把密钥文件送进 ES 或 Agent 上下文。

## 大模型配置来源

Agent 复用骗子酒馆 Demo 的 Ark API 配置，后端读取顺序是：

```text
app.llm.ark.api-key / ARK_API_KEY / VOLCENGINE_API_KEY
src/main/resources/vibecoding-seed-works/MyGame-main/.env.local
```

模型读取顺序是：

```text
app.llm.ark.model / ARK_MODEL_ID / ARK_DEFAULT_MODEL / ARK_MODEL
```

种子项目构建前会同步 LeStok 的配置：

```text
LeStok/.env.local
LeStok/.env
LeStok/backend/.env
```

用户新上传的项目也会写入：

```text
.env.local
.env
backend/.env
```

这保证骗子酒馆、LeStok、代码审查 Agent 使用同一套本地演示 API 配置。

## 检索接口

```text
GET /api/projects/{workId}/code-search?q=关键词&size=8
```

示例：

```text
GET /api/projects/10101/code-search?q=uvicorn&size=5
GET /api/projects/10103/code-search?q=raft append entries&size=8
GET /api/projects/10102/code-search?q=websocket lobby lua&size=8
```

检索字段权重：

- `fileName^6`
- `filePath^5`
- `symbols^4`
- `category^3`
- `language^2`
- `extension^2`
- `content`

这让“文件名、路径、符号”比普通正文更容易命中。

## Agent 如何使用

Agent 不直接读取整个 ZIP，而是按任务调用检索工具。

### 构建失败分析

输入：

```text
构建日志 + 错误关键词
```

检索：

```text
code-search?q=报错类名 方法名 依赖名
```

输出：

- 失败文件
- 相关代码片段
- 可能原因
- 修复建议

### 安全审查

检索：

```text
code-search?q=.env password secret token exec child_process Runtime
```

关注点：

- 明文密钥
- 危险命令执行
- 外部网络请求
- 任意文件读写

### 项目结构审查

检索：

```text
code-search?q=package.json pom.xml requirements CMakeLists Dockerfile
```

关注点：

- 构建命令
- 启动入口
- 端口配置
- 前后端目录关系

## 和 Function Calling 的关系

代码审查 Agent 后续应拆成几个工具：

```text
detectProjectType(projectKey)
searchProjectCode(workId, query, size)
buildProject(workId)
startProject(workId)
getProjectLogs(workId)
summarizeReview(workId)
```

其中 `searchProjectCode` 就对应当前的 ES+BM25 检索接口。

## 第一版边界

当前没有做：

- embedding 向量召回。
- AST 级代码图谱。
- 自动修复补丁。
- 沙箱执行未信任代码。

当前已经具备：

- 上传源码包后建立代码索引。
- 按关键词召回关键片段。
- 支持 Agent 少量上下文审查。
- 为后续自动构建/启动提供检索基础。

## 面试回答模板

如果被问“为什么做 RAG”，可以这样回答：

```text
代码审查不能把整个项目都塞进大模型，否则 token 成本高，而且上下文噪音很大。
我第一版用 ES+BM25 做轻量 RAG，因为代码问题往往和文件名、类名、函数名、依赖名、错误日志关键词强相关。
上传项目后先切片建索引，Agent 审查时按任务召回相关片段，再结合构建日志生成报告。
后续如果需要更强的语义理解，可以再加 embedding 向量召回，形成 BM25 + Vector 的混合检索。
```
