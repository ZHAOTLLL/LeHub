# KvServer RPC 接口说明

本文档汇总 **`kvServerRpc`** 服务（定义见 `src/raftRpcPro/kvServerRPC.proto`）的 RPC 方法、消息字段及与 **HTTP 账本桥**（`archive_http_bridge`）的对应关系。客户端亦可通过 `raftServerRpcUtil`（`src/raftClerk/`）以相同 protobuf 调用。

分层、网络模型（Muduo / fiber / HTTP）与 **`MGet` 设计动机**见 **`docs/架构与实现导览.md`**。

---

## 1. 服务与实现

| 项目 | 说明 |
|------|------|
| Protobuf `service` | `raftKVRpcProctoc.kvServerRpc` |
| 服务端实现类 | `KvServer`（`src/raftCore/kvServer.cpp`） |
| 注册方式 | 与 `Raft` 节点 RPC 一同由 `RpcProvider::NotifyService` 发布 |

---

## 2. RPC 方法一览

### 2.1 `PutAppend`

| 方向 | 类型 | 说明 |
|------|------|------|
| 请求 | `PutAppendArgs` | 业务写入：账本命令、KV Put/Append 等均走此接口 |
| 响应 | `PutAppendReply` | `Err`：如 `OK`、`ErrWrongLeader`、业务错误码等 |

**`PutAppendArgs` 主要字段**

| 字段 | 类型 | 含义 |
|------|------|------|
| `Key` | bytes | 业务键 |
| `Value` | bytes | 负载（字符串或 protobuf Struct 序列化 bytes） |
| `Op` | bytes | 操作名，如 `CreateBattleContract`、`Get` 对应的写命令等 |
| `ClientId` | bytes | 客户端标识（幂等） |
| `RequestId` | int32 | 请求序号（幂等） |

**HTTP 桥**：`POST /api/putappend`（`application/x-www-form-urlencoded`：`key`、`value`、`op`、`client_id`，可选 `request_id`）。

---

### 2.2 `Get`

| 方向 | 类型 | 说明 |
|------|------|------|
| 请求 | `GetArgs` | 线性一致读 |
| 响应 | `GetReply` | `Err` + `Value` |

**`GetArgs` 主要字段**

| 字段 | 类型 | 含义 |
|------|------|------|
| `Key` | bytes | 查询键 |
| `ClientId` | bytes | 客户端标识 |
| `RequestId` | int32 | 请求序号 |

**HTTP 桥**：`GET /api/get?key=...&client_id=...`（可选 `request_id`）。

---

### 2.3 `MGet`（批量线性一致读）

| 方向 | 类型 | 说明 |
|------|------|------|
| 请求 | `MGetArgs` | 一次请求携带多个键，在 **单条 Raft 日志** 上完成整批读 |
| 响应 | `MGetReply` | 顶层 `Err` 表示 RPC/共识层结果；`Items` 为逐键结果 |

**设计要点（性能）**

- 与 `Get` 相同：读路径仍经 **`Raft::Start` → 等待 apply → 在 Leader 状态机上执行**，保证与现有实现一致的线性一致语义。
- **区别**：`N` 次 `Get` 会写入 **N 条 Raft 日志**；一次 `MGet` 含 `K` 个键只写入 **1 条**日志，在 `KvServer::ExecuteMGetOpOnKVDB` 内对跳表 **连续查找 K 次**（持锁一次），适合沙盘全图拉取等「多键只读」场景。
- 状态机侧 `Op.Operation = "MGet"`（`ArchiveCommand::kMGet`），键列表序列化在 **`Op.Value`** 中，以 **换行符 `\n` 拼接**（键本身不应含换行）。
- 单次请求键数上限：**8192**（KvServer 与 HTTP 桥均校验）；超出时 `MGetReply.Err = ErrInvalidPayload`。

**`MGetArgs` 主要字段**

| 字段 | 类型 | 含义 |
|------|------|------|
| `Keys` | repeated bytes | 待查键列表（顺序与响应 `Items` 一致） |
| `ClientId` | bytes | 客户端标识（幂等） |
| `RequestId` | int32 | 请求序号（幂等，整批共用一个） |

**`MGetReply`**

| 字段 | 类型 | 含义 |
|------|------|------|
| `Err` | bytes | `OK`：整批已成功执行；`ErrWrongLeader`：非 Leader 或超时后无法安全重放；`ErrInvalidPayload`：键过多等 |
| `Items` | repeated `MGetItem` | 每项对应一个输入键 |

**`MGetItem`**

| 字段 | 类型 | 含义 |
|------|------|------|
| `Key` | bytes | 键 |
| `Err` | bytes | 该键：`OK` 或 `ErrNoKey` |
| `Value` | bytes | 存在时的值 |

**HTTP 桥**：`POST /api/mget?client_id=...`

- **请求体**（二选一）：`application/json` 的 **字符串数组** `["k1","k2",...]`；或 **纯文本**每行一个键。
- **响应 JSON**：`ok`、`err`（顶层 RPC 错误）、`n`、`items`；每项含 `key`、`ok`、`err`、`value`、`value_b64`（与单键 `GET` 风格一致，便于前端解析）。

**C++ 桥接**：`do_mget`（`http_bridge/bridge_client.cpp`）对 `ErrWrongLeader` 做与 `do_get` 类似的节点轮询；`raftServerRpcUtil::MGet`。

**Protobuf 重生成**（修改 `kvServerRPC.proto` 后）：

```bash
cd src/raftRpcPro
protoc --cpp_out=. kvServerRPC.proto -I.
mv -f kvServerRPC.pb.h include/
```

---

### 2.4 `PersistState`（运维，非账本业务）

| 方向 | 类型 | 说明 |
|------|------|------|
| 请求 | `PersistStateArgs` | 显式刷本地磁盘 |
| 响应 | `PersistStateReply` | 节点信息与快照元数据 |

**`PersistStateArgs`**

| 字段 | 类型 | 含义 |
|------|------|------|
| `force_kv_snapshot` | bool | `true` 时在 `lastApplied` 处额外写入 KV/账本快照到 `snapshotPersist<节点号>.txt` |

**`PersistStateReply`**

| 字段 | 类型 | 含义 |
|------|------|------|
| `Err` | bytes | 一般为 `OK` |
| `node_id` | int32 | 本节点编号 |
| `last_applied_index` | int32 | Raft 已应用到状态机的日志下标 |
| `raft_state_size` | int64 | 持久化层记录的 Raft 状态体量（实现相关） |
| `snapshot_bytes_written` | int64 | 本次快照字节数（`force_kv_snapshot` 时） |
| `kv_snapshot_attempted` | bool | 是否尝试写 KV 快照 |

**HTTP 桥**：`GET /api/persist_state?force_kv_snapshot=0|1` — 对 **test.conf 中每个节点各调用一次**。

---

### 2.5 `ForceElection`（运维，非账本业务）

| 方向 | 类型 | 说明 |
|------|------|------|
| 请求 | `ForceElectionArgs` | 空消息 |
| 响应 | `ForceElectionReply` | 选举前后任期与角色 |

**`ForceElectionReply`**

| 字段 | 类型 | 含义 |
|------|------|------|
| `Err` | bytes | 一般为 `OK` |
| `node_id` | int32 | 本节点编号 |
| `term_before` | int32 | 调用前任期 |
| `term_after` | int32 | 调用后任期 |
| `is_leader` | bool | 调用后是否自认为 Leader |

**语义**：非 Leader 时立即发起一轮 `RequestVote`；若当前为 Leader，则先降为 Follower 再发起选举（联调换主）。

**HTTP 桥**：`GET /api/force_election?index=<0..n-1>` — 仅对 **第 index 个节点** 发起调用。

---

## 3. C++ 客户端（`raftServerRpcUtil`）

| 方法 | 说明 |
|------|------|
| `Get(GetArgs*, GetReply*)` | 对应 RPC `Get` |
| `MGet(MGetArgs*, MGetReply*)` | 对应 RPC `MGet` |
| `PutAppend(PutAppendArgs*, PutAppendReply*)` | 对应 RPC `PutAppend` |
| `PersistState(PersistStateArgs*, PersistStateReply*)` | 对应 RPC `PersistState` |
| `ForceElection(ForceElectionArgs*, ForceElectionReply*)` | 对应 RPC `ForceElection` |

返回 `bool` 表示 RPC 传输是否成功（与业务 `Err` 字段不同）。

---

## 4. 与 Raft 节点间 RPC 的区别

| 服务 | 用途 |
|------|------|
| **`kvServerRpc`** | 客户端 / HTTP 桥 → **KvServer**（账本、运维 RPC） |
| **`raftRpc`**（见 `raftRPC.proto`） | **Raft 节点之间**：`AppendEntries`、`RequestVote`、`InstallSnapshot` |

请勿混淆两套服务。

---

## 5. 相关文档

- `docs/架构与实现导览.md`：**总览**当前分层、网络模型（Muduo / fiber / HTTP 桥）、`MGet` 设计动机与代码位置
- `docs/档案账本层-请求示例.md`：业务 `Op`、错误码与示例
- `docs/服务启动命令手册.md`：编译、启动、`archive_http_bridge` 与 HTTP 路径
