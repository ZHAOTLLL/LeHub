# Vibe Coding Plan 2.0：可运行项目托管方案

更新时间：2026-05-14

## 1. 目标

当前平台已经能把完整项目包保存为作品，并为静态入口生成预览地址。Plan 2.0 的目标是让作品变成真正“可运行、可体验、可管理”的项目托管单元：

- 默认种子项目启动后自动预热，用户点开即可体验。
- 用户上传项目支持构建、部署、启动、休眠、唤醒。
- 平台能控制资源，不会因为项目变多而拖垮服务器。
- 后续可以从本机进程演进到 Docker，再演进到多节点调度。
- 商业化上支持“付费常驻”：用户可以购买常驻运行额度，让自己的项目跳过冷启动并获得更高资源配额。

## 2. 重要性排序

### P0：先解决能不能安全跑

上传项目本质是“让别人提交代码到你的服务器运行”，风险比图片上传高很多。第一优先级不是体验，而是隔离。

必须做：

- 用户上传项目默认不直接在 Spring Boot 进程里执行。
- 每个项目独立工作目录、独立端口、独立环境变量。
- 优先使用 Docker 容器限制 CPU、内存、磁盘、网络。
- 日志脱敏，不能把 `.env`、API Key、数据库密码暴露给普通访客。
- 运行前做包大小、文件数、入口、危险文件的基础校验。

默认种子项目当前已经可以先走本地进程预热，因为它们是可信代码；用户上传项目必须走沙箱。下一步更推荐把这三个种子项目也 Docker 化，保证演示环境和未来用户项目的运行模型一致。

### P1：启动体验

你提出“启动后就把已经上传的运行”，方向对，但不能全量常驻。

建议策略：

- 种子项目：启动后自动预热。
- 管理员 Pin 的项目：常驻运行。
- 付费常驻项目：常驻运行，但受套餐的 CPU、内存、时长和并发限制。
- 热门项目：按最近访问、点赞、收藏、首页曝光自动预热。
- 普通项目：首次访问唤醒，空闲后休眠。
- 失败项目：不反复重启，进入冷却期。

这样用户体验会像“热门项目秒开，冷门项目稍等几秒”，服务器压力也可控。

### P2：运行生命周期

每个项目需要明确状态机：

```text
UPLOADED -> BUILDING -> READY -> STARTING -> RUNNING -> SLEEPING
                         |          |           |
                         v          v           v
                       FAILED     FAILED      STOPPED
```

关键数据：

- 上传包路径
- 构建产物路径或镜像名
- 运行命令
- 健康检查路径
- 暴露端口
- 代理 URL
- 最近访问时间
- CPU/内存/磁盘限制
- 启动失败原因

### P3：资源调度

项目很多时，真正需要的是预算系统。

建议第一版只做单机预算：

- 最大同时运行项目数，例如 5 个。
- 最大常驻项目数，例如 3 个。
- 单项目内存限制，例如 512MB。
- 单项目 CPU 限制，例如 0.5 core。
- 空闲休眠时间，例如 10 分钟。
- 启动队列并发，例如最多同时启动 1-2 个。

淘汰策略：

- 种子项目和管理员 Pin 项目优先保留。
- 其次保留最近访问项目。
- 再看热度分：浏览、点赞、收藏、评论。
- 资源占用异常的项目优先停止。

### P4：上传协议标准化

自动探测能覆盖 Demo，但长期一定要有项目清单。

建议支持 `vibe-project.yml`：

```yaml
name: lestok
runtime: docker
build:
  command: docker build -t lestok .
services:
  - name: backend
    command: uvicorn app.main:app --host 0.0.0.0 --port 8000
    port: 8000
    health: /api/v1/health
  - name: frontend
    command: npm run preview -- --host 0.0.0.0 --port 5173
    port: 5173
entry:
  service: frontend
  path: /
resources:
  cpu: 0.5
  memory: 512m
  idleTimeoutSeconds: 600
```

没有清单时再自动探测：

- `package.json`：Node 前端
- `backend/requirements.txt`：Python/FastAPI
- `CMakeLists.txt`：C++ 项目
- `Dockerfile` 或 `docker-compose.yml`：容器项目
- `dist/index.html`、`web/index.html`：静态项目

### P5：付费常驻与配额

付费系统不要一开始做复杂计费，先做“套餐 + 常驻额度”。

建议权益：

- 免费用户：静态项目不限量或限总容量；后端项目只能冷启动或仅保存配置。
- Pro 用户：允许 1 个项目常驻，资源较低。
- Team 用户：允许多个项目常驻，支持更长日志保留和更高构建额度。
- 管理员精选 / TopN：平台补贴常驻，不向作者扣额度。

常驻判断优先级：

1. 管理员精选
2. 默认种子项目
3. 付费常驻项目
4. TopN 热门项目
5. 普通冷启动项目

## 3. 默认种子项目策略

### LeStok

运行方式：

- 后端：FastAPI，默认端口 18001
- 前端：当前已有 Vite dist，平台用 `python3 -m http.server 18011 --bind 127.0.0.1 -d dist` 托管；前端 API 指向 `http://127.0.0.1:18001/api/v1`

当前处理：

- Spring Boot 启动后通过 `ProjectRuntimeServiceImpl` 尝试启动 LeStok FastAPI 和静态前端。
- 后端运行端口 `18001`，体验入口端口 `18011`。
- 预览接口会返回真实运行 URL。

推荐后续：

- 后续把 dist 里的 API 地址改为平台代理地址，例如 `/api/project-proxy/lestok/api/v1`。
- Docker 化：一个容器内跑 FastAPI，静态 dist 由平台或容器 nginx 托管。

### Groundnet

运行方式：

- C++ 服务 `build/groundnet`
- HTTP 和 WebSocket 同端口，默认 8765
- 登录账号不是 `123456`：
  - `小明 / 111111`
  - `李华 / 222222`
  - `Tom / 333333`
  - `Jack / 444444`

当前处理：

- 平台启动后自动启动 `build/groundnet lua web`。
- 当前项目代码内默认监听 `8765`，预览直接打开 `http://127.0.0.1:8765/`。
- 前端和 WebSocket 同源，因此可真实交互。

推荐后续：

- 改造 Groundnet 支持环境变量端口，或用 Docker 端口映射隔离宿主端口。
- Docker 化后可映射到平台代理地址。

### Raft 大战场档案账本

运行方式：

- 先启动 `bin/raftCoreRun -n 3 -f test.conf`
- 再启动 `bin/archive_http_bridge -c test.conf -p 18003`
- 前端由 HTTP 桥直接提供。

当前处理：

- 平台启动时先启动 `raftCoreRun`，等待 20 秒后启动 `archive_http_bridge`。
- HTTP 桥监听 `18003`，平台在端口就绪后再单独触发 `/api/init_world`。
- 平台入口指向 `http://127.0.0.1:18003/`。

推荐后续：

- 启动顺序必须编排，HTTP 桥要等 Raft 集群健康检查通过。
- 如果初始化世界失败，允许用户在页面里重试 `/api/init_world`。
- Docker Compose 化：Raft 节点和 bridge 拆成多个服务，方便资源隔离。

## 4. 单机版本架构

第一阶段不需要 Kubernetes，单机就够：

```text
Spring Boot
  - ProjectRuntimeService
  - RuntimeRegistry
  - PortAllocator
  - ProcessRunner / DockerRunner
  - HealthChecker
  - IdleSweeper
  - ProxyController

MySQL
  - work_project
  - project_deployment
  - project_runtime_instance
  - project_runtime_log

Redis
  - runtime locks
  - hot project scores
  - start queue
```

## 5. 什么时候启动项目

建议组合策略：

- 应用启动：启动种子项目和 Pin 项目。
- 首页加载：不启动，只读作品列表。
- 打开详情：如果未运行，发起唤醒。
- 点击“新窗口体验”：优先保证运行，如果还在启动则显示等待页。
- 定时任务：按热度预热前 N 个项目。
- 空闲清理：超过 idle timeout 的非 Pin 项目自动停止。

## 6. 接口优先级

第一批必须做：

- `POST /api/projects/{id}/runtime/start`
- `POST /api/projects/{id}/runtime/stop`
- `GET /api/projects/{id}/runtime/status`
- `GET /api/projects/{id}/runtime/url`
- `GET /api/admin/project-runtimes`

第二批再做：

- `POST /api/projects/{id}/deploy`
- `GET /api/projects/{id}/deployments/latest`
- `GET /api/projects/{id}/runtime/logs`
- `POST /api/projects/{id}/runtime/wakeup`

第三批做运维能力：

- `POST /api/admin/projects/{id}/pin-runtime`
- `POST /api/admin/project-runtimes/rebalance`
- `POST /api/admin/project-runtimes/{id}/kill`

## 7. 风险清单

- 端口冲突：需要端口池和占用检测。
- 进程泄漏：Spring 退出时要统一清理子进程。
- 死循环/内存爆炸：用户项目必须限制资源。
- 恶意网络访问：容器网络要限制。
- API Key 泄露：上传包内 `.env` 不应直接对外暴露。
- 跨域和 WebSocket：最好通过统一代理变成同源。
- 构建耗时：构建任务必须异步，不能阻塞请求线程。
- 依赖下载慢：需要构建缓存或基础镜像。

## 8. 推荐落地顺序

1. 给三个种子项目做本机进程 Runner 和启动预热。
2. 给 `work_project` 增加运行状态和最近访问时间。
3. 做 `runtime/status`、`runtime/start`、`runtime/stop`。
4. 做空闲休眠和最多运行数量限制。
5. 给用户上传项目接 Docker Runner。
6. 增加 `vibe-project.yml`。
7. 做统一代理和日志查看。
8. 再考虑多机调度。

## 9. 平台后端技术升级路线

为了让这个项目不仅“功能多”，还真的能体现后端能力，建议按下面顺序改造：

1. Token 秒杀：Redis Lua 原子扣库存、Kafka 异步订单、消费者幂等、订单状态轮询。
2. 作品发布：MySQL 本地事务写 `work` + `outbox_event`，Kafka 投递事件，ES 消费后最终一致同步。
3. 热榜：Redis ZSet 作为主排序层，点赞/收藏/浏览/评论增量更新，定时回写统计。
4. 管理员监控：接入 Actuator、Micrometer、JVM/HTTP/Redis/Kafka 指标。
5. 权限：RBAC 表结构和后端拦截器，管理员接口强校验。
6. 互动系统：分页、幂等、限流、防刷。
7. 文件系统：分片上传、秒传、异步缩略图、MinIO 预签名 URL。
8. 项目运行：Docker Runner、付费常驻、TopN 常驻、冷启动队列、空闲回收。
