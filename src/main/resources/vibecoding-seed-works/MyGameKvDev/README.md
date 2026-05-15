# KVstorageBaseRaft-cpp

基于 C++ 实现的 **Raft + KV** 分布式存储学习项目，并扩展「大战场档案账本」业务：领土与资源、战斗契约、治理等；提供 **HTTP 账本桥** 与 **沙盘地图** 等联调入口。

## 项目概述

- **共识**：Raft（选主、日志复制、快照与持久化）
- **状态机**：`SkipList<std::string,std::string>`（可替换）
- **RPC**：自研 mprpc + protobuf；节点侧网络使用 **Muduo**（`TcpServer` / `EventLoop`，Linux 下 epoll，多线程 Reactor）
- **批量读**：**`MGet`** RPC — 多键合并为 **一条 Raft 日志**，在 Leader 上一次查表（见 `docs/KvServer-RPC接口说明.md` §2.3）
- **HTTP 桥**：`archive_http_bridge` — `GET/POST` 转 `Get` / `MGet` / `PutAppend` 等（`http_bridge/`）；内置 **`mini_http`** 为阻塞式单线程模型，用于本地联调
- **其他**：`src/fiber/` 为基于 **epoll** 的协程 I/O 调度示例模块，与共识主链路解耦

## 目录结构（摘要）

- `src/raftCore`：Raft、`KvServer`、Apply、快照
- `src/rpc`：`RpcProvider`（Muduo）、消息分发
- `src/raftRpcPro`：protobuf（含 `kvServerRPC.proto`）
- `src/raftClerk`：客户端 stub（`Get` / `MGet` / `PutAppend` …）
- `src/skipList`：跳表状态机存储
- `http_bridge`：HTTP → Raft 的桥与沙盘初始化逻辑
- `frontend`：账本监控页、`map.html` 沙盘、头像配置等
- `docs`：**设计与接口文档**（见下）

## 文档导览（建议先读）

| 文档 | 说明 |
|------|------|
| **[docs/架构与实现导览.md](docs/架构与实现导览.md)** | **总览**：分层、网络模型（Muduo / fiber / HTTP）、MGet 设计、沙盘与持久化要点 |
| [docs/KvServer-RPC接口说明.md](docs/KvServer-RPC接口说明.md) | RPC 方法、字段、HTTP 路径、protoc 重生成命令 |
| [docs/服务启动命令手册.md](docs/服务启动命令手册.md) | 编译、muduo、启动 `raftCoreRun` 与 `archive_http_bridge` |
| [docs/档案账本层-请求示例.md](docs/档案账本层-请求示例.md) | 业务键、初始化、`Get`/`MGet` 约定 |
| [docs/Raft大战场结算账本-项目设计文档.md](docs/Raft大战场结算账本-项目设计文档.md) | 业务愿景与流程 |
| [docs/存储项目瓶颈分析与优化建议.md](docs/存储项目瓶颈分析与优化建议.md) | 性能瓶颈与优化路线 |

## 当前改造方向（功能闭环摘要）

- 账本层：战斗契约、见证、激活、结算；治理提案与投票；割地、资源调整等（详见 `docs/档案账本层-请求示例.md`）
- 沙盘：`api/init_world`、领土键 `territory/R-…/Cr_c`、`meta/lords_json` 等
- 批量读：**`MGet` + `POST /api/mget`**，沙盘全图着色等场景优先使用

更细的实现位置与边界见 **`docs/架构与实现导览.md`**。
