# 18. 面试专题：VibeCoding 示例项目

## 简历对应描述

当前包含一个基于 Agent + RAG 的行业信息整合平台，一个基于 Reactor 网络模型的骗子酒馆，以及基于 Raft 的 KV 存储的游戏数据同步服务项目。

## 需求目标

这一条不是平台基础设施，而是展示平台“能承载真实 Vibe Coding 作品”的能力。三个种子项目分别覆盖：

- Python FastAPI + Agent + RAG + React 全栈应用。
- C++ Reactor/WebSocket/Lua 游戏服务器。
- C++ Raft + KV 存储 + HTTP 桥接的分布式系统学习项目。

它们被放在：

```text
src/main/resources/vibecoding-seed-works/
```

备注：

- 这是 Spring Boot 的资源目录，打包后会进入 classpath。
- 平台通过 `WebConfig` 把这里的资源映射成 `/api/seed-projects/**` 静态访问路径。

平台启动后会写入三条作品，并关联到 `work_project`。

## 三个种子项目

### LeStok 股票研究 Copilot

路径：

```text
src/main/resources/vibecoding-seed-works/LeStok
```

技术点：

- FastAPI 后端。
- React/Vite 前端。
- Agent workflow。
- RAG / knowledge memory。
- 股票研究、筛选、持仓、系统状态页面。

平台里对应作品：

```text
workId = 10101
projectKey = lestok
runtimeType = FASTAPI_FULLSTACK
```

备注：

- `workId` 对应 `work` 表里的作品 ID。
- `projectKey` 对应 `work_project.project_key`，运行服务靠它识别具体项目。
- `runtimeType` 说明这是一个“FastAPI 后端 + 前端”的全栈项目。

后端入口示例：

```text
LeStok/backend/app/main.py
```

备注：这是 FastAPI 应用入口，`uvicorn app.main:app` 运行的就是这个文件里的 `app` 对象。

前端入口示例：

```text
LeStok/frontend/src/App.tsx
```

备注：这是 React 前端主组件，页面路由、布局和核心交互通常从这里开始看。

### Groundnet 游戏服务器 Demo

路径：

```text
src/main/resources/vibecoding-seed-works/MyGame-main
```

技术点：

- C++17。
- Lua 脚本服务。
- WebSocket / HTTP 服务。
- Protobuf 协议。
- 类 Skynet 的 actor/service 思路。
- 前端网页可进入游戏体验。

平台里对应作品：

```text
workId = 10102
projectKey = groundnet
runtimeType = CPP_FULLSTACK
```

备注：

- `groundnet` 是 C++ 游戏服务器种子项目的唯一 key。
- `CPP_FULLSTACK` 表示它不是单纯静态网页，而是 C++ 后端加网页前端。

核心代码入口：

```text
MyGame-main/src/main.cpp
MyGame-main/src/net/http_ws_server.cpp
MyGame-main/lua/bootstrap.lua
MyGame-main/lua/service/lobby.lua
MyGame-main/web/index.html
```

备注：

- `src/main.cpp`：C++ 程序入口。
- `http_ws_server.cpp`：HTTP/WebSocket 网络服务实现。
- `bootstrap.lua`：Lua 服务启动入口。
- `lobby.lua`：大厅业务逻辑。
- `web/index.html`：浏览器体验入口。

### Raft 大战场档案账本

路径：

```text
src/main/resources/vibecoding-seed-works/MyGameKvDev
```

技术点：

- C++ Raft。
- KV 存储。
- RPC。
- HTTP bridge。
- 前端沙盘地图和档案账本。
- 游戏数据同步与一致性展示。

平台里对应作品：

```text
workId = 10103
projectKey = raft-battlefield-ledger
runtimeType = CPP_FULLSTACK
```

备注：

- 这个项目也是 C++ 全栈体验项目。
- `projectKey` 较长，是为了语义清楚：Raft 大战场档案账本。

核心代码入口：

```text
MyGameKvDev/src/raftCore/raft.cpp
MyGameKvDev/src/raftCore/kvServer.cpp
MyGameKvDev/http_bridge/main.cpp
MyGameKvDev/frontend/index.html
```

备注：

- `raft.cpp`：Raft 共识核心逻辑。
- `kvServer.cpp`：基于 Raft 的 KV 服务。
- `http_bridge/main.cpp`：把内部 RPC/KV 能力包装成浏览器可访问的 HTTP 服务。
- `frontend/index.html`：前端体验入口。

## 平台如何加载这三个项目

`ElasticsearchSeedConfig` 写入作品：

```java
work(10101L, "LeStok 股票研究 Copilot",
        // content：作品简介，会展示在作品详情和搜索结果里。
        "Python FastAPI、LangGraph Agent 和 React 组成的股票研究全栈 Demo...",
        // tags：作品标签，进入 ES，支持标签筛选。
        "FastAPI,AI Agent,React,全栈项目", "chen", ...);

work(10102L, "Groundnet 游戏服务器 Demo",
        "C++17、Lua、WebSocket 和 Protobuf 实现的轻量游戏服务器框架...",
        "C++,Lua,WebSocket,游戏服务器", "lin", ...);

work(10103L, "Raft 大战场档案账本",
        "C++ Raft + KV 分布式存储学习项目...",
        "C++,Raft,KV存储,分布式系统", "noah", ...);
```

代码备注：

- `work(...)` 会创建或刷新 `work` 表和 ES 里的作品展示数据。
- `"chen"`、`"lin"`、`"noah"` 是默认种子用户用户名，代码会查对应用户 ID。
- `10101L/10102L/10103L` 是固定 ID，方便和 `work_project` 表稳定关联。

然后写入项目元信息：

```java
upsertSeedProject(10101L, "lestok", "LeStok 股票研究 Copilot", "FASTAPI_FULLSTACK", ...);
// 参数含义：workId、projectKey、项目名、运行类型、入口路径、预览地址、启动命令、端口等。

upsertSeedProject(10102L, "groundnet", "Groundnet 游戏服务器 Demo", "CPP_FULLSTACK", ...);
// groundnet 是 C++ 游戏服务器，平台把它当可运行项目处理。

upsertSeedProject(10103L, "raft-battlefield-ledger", "Raft 大战场档案账本", "CPP_FULLSTACK", ...);
// raft-battlefield-ledger 是 C++ Raft 项目，后续由运行服务按 projectKey 找启动命令。
```

代码备注：

- `work(...)` 负责作品卡片和搜索。
- `upsertSeedProject(...)` 负责项目预览和运行元信息。
- 两者通过同一个 `workId` 关联起来。

这样首页作品流能看到它们，详情页也能查到对应的项目预览入口。

## 运行服务如何识别它们

`ProjectRuntimeServiceImpl.specFor` 根据 `projectKey` 匹配：

```java
if ("lestok".equals(key)) {
    // LeStok 对外访问前端端口 18011。
    return new SeedRuntimeSpec(18011, publicUrl(18011), 30, ...);
}
if ("groundnet".equals(key)) {
    // Groundnet C++ 服务直接对外暴露 8765。
    return new SeedRuntimeSpec(8765, publicUrl(8765), 10, ...);
}
if ("raft-battlefield-ledger".equals(key)) {
    // Raft HTTP bridge 对外暴露 18003。
    return new SeedRuntimeSpec(18003, publicUrl(18003), 60, ...);
}
```

代码备注：

- `key` 就是 `work_project.project_key`。
- `SeedRuntimeSpec` 可以理解为“这个项目怎么启动、启动后哪个 URL 给用户访问”。

这说明平台不是只展示静态截图，而是能根据项目 key 找到真实启动命令和 URL。

## LeStok 启动示例

```java
new SeedRuntimeSpec(18011, publicUrl(18011), 30,
        List.of(
            // 第一个进程：启动 FastAPI 后端。
            new ProcessCommand("LeStok/backend", ".env",
                    List.of(python, "-m", "uvicorn", "app.main:app",
                            "--host", bindHost, "--port", "18001"), 1),
            // 第二个进程：用 Python 静态服务器托管前端 dist。
            new ProcessCommand("LeStok/frontend", null,
                    List.of("python3", "-m", "http.server", "18011",
                            "--bind", bindHost, "-d", "dist"), 0)
        ));
```

代码备注：

- `18001` 是后端 API 端口，`18011` 是用户打开的前端页面端口。
- `waitAfterSeconds=1` 表示后端启动后稍微等一下再启动前端。
- `.env` 用来加载 LeStok 后端需要的环境变量。

含义：

- 先启动 FastAPI 后端，端口 `18001`。
- 再启动前端静态服务，端口 `18011`。
- 对外返回 `http://{publicHost}:18011/`。

## Groundnet 启动示例

```java
new SeedRuntimeSpec(8765, publicUrl(8765), 10,
        List.of(new ProcessCommand("MyGame-main", ".env.local",
                List.of("./build/groundnet", "lua", "web"), 0)));
```

代码备注：

- `workDir="MyGame-main"` 表示在这个目录下执行命令。
- `./build/groundnet` 是 C++ 编译出来的服务程序。
- `"lua", "web"` 是传给程序的启动参数，让它加载 Lua 逻辑和 Web 体验入口。

含义：

- 启动 C++ 编译产物 `groundnet`。
- 参数 `lua web` 表示加载 Lua 服务和 Web 入口。
- 对外端口 `8765`。

## Raft 项目启动示例

```java
new SeedRuntimeSpec(18003, publicUrl(18003), 60,
        List.of(
            // 第一个进程：启动 5 节点 Raft/KV 服务。
            new ProcessCommand("MyGameKvDev", ".env.local",
                    List.of("./bin/raftCoreRun", "-n", "5", "-f", "test.conf"), 20),
            // 第二个进程：启动 HTTP bridge，把内部能力暴露给浏览器。
            new ProcessCommand("MyGameKvDev", ".env.local",
                    List.of("./bin/archive_http_bridge", "-c", "test.conf", "-p", "18003"), 0)
        ));
```

代码备注：

- `-n 5` 表示启动 5 个 Raft 节点。
- `-f test.conf` 表示读取配置文件。
- 等待 20 秒是为了给 Raft 集群选主和初始化留时间。
- `archive_http_bridge` 监听 `18003`，前端通过它访问账本数据。

含义：

- 先启动 5 节点 Raft 集群。
- 等待一段时间让集群选主和初始化。
- 再启动 HTTP bridge，让前端通过 HTTP 体验账本和地图。
- 对外端口 `18003`。

## 和平台能力的关系

这三个项目不是孤立存在，而是用来证明平台支持多种作品形态：

- LeStok 证明平台可以承载 Python + Agent + 前端全栈项目。
- Groundnet 证明平台可以承载 C++ 后端 + WebSocket/Web 前端交互项目。
- Raft 项目证明平台可以承载分布式系统学习项目，并通过 HTTP bridge 暴露体验入口。

平台层面统一用：

- `work` 展示作品卡片。
- `work_project` 保存项目元信息。
- `ProjectRuntimeService` 启动可信运行实例。
- `PreviewVO` 返回体验 URL。

## 面试介绍话术

可以这样说：

> 为了证明平台不是只能发图文，我接入了三个真实 Vibe Coding 作品作为种子项目。LeStok 是 FastAPI + Agent/RAG + React 的股票研究平台，Groundnet 是 C++/Lua/WebSocket 的游戏服务器 Demo，Raft 项目是 C++ Raft + KV 存储 + HTTP bridge 的游戏数据同步服务。平台启动时会把它们写入 `work` 和 `work_project`，详情页预览时根据 `projectKey` 找到对应启动规格，可信项目会由 `ProjectRuntimeService` 预热并返回真实 URL。这样用户从作品卡片点进去，不只是看介绍，而是能进入项目页面交互体验。

## 可能被拷打的问题

### 这三个项目是怎么和平台关联的？

通过 `work` 和 `work_project` 两张表关联。`work` 负责作品展示，`work_project` 保存项目 key、运行类型、入口路径、预览 URL 和启动命令。

### 为什么要放三个不同技术栈的项目？

这是为了展示平台的泛化能力。平台不只服务 Java 项目，也能展示 Python Agent 项目、C++ 游戏服务器、C++ 分布式存储项目。

### 为什么种子项目可以运行，用户上传项目不直接运行？

种子项目是可信代码，启动命令和端口都是平台预先配置好的。用户上传代码不可信，直接运行有安全风险，必须放到 Docker/Runner 沙箱里做资源隔离。

### 如果 GitHub 上不提交构建产物，这些项目怎么运行？

源码仓库只保留源码和必要配置，不提交 `dist`、`build`、`bin` 等产物。目标机器需要根据项目 README 或 Docker 构建流程重新生成运行产物。平台 Docker 演示可以在镜像构建阶段补依赖和编译步骤。

### LeStok 为什么需要前后端两个端口？

它是 FastAPI 后端 + React 前端。后端提供 API，前端提供页面。平台返回前端入口 URL，前端再调用后端 API。

### Raft 项目为什么要 HTTP bridge？

Raft/KV 内部通常是 RPC 或自定义协议，浏览器不能直接调用。HTTP bridge 把内部状态和操作封装成 HTTP 接口，让前端可以可视化体验。

### 这三个项目和简历主项目是不是割裂？

不是。它们是内容平台里的“可运行作品”。平台负责作品发布、检索、预览、运行元信息和体验入口；三个项目是被平台托管和展示的内容样例。
