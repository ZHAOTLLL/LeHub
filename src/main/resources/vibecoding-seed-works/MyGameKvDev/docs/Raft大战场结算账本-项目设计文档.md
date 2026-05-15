# Raft大战场结算账本 - 项目设计文档

## 1. 项目定位

本项目基于现有 `KVstorageBaseRaft-cpp` 改造，不修改 Raft 核心算法，构建一个面向大战场占点/推进玩法的分布式结算账本服务。

核心思想：

- 战斗过程（实时、低延迟）由业务层/P2P 处理，不进入 Raft。
- 战斗结果（低频、关键、一致性要求高）进入 Raft 进行强一致提交。
- 领地归属、资源变更、战斗审计记录由 Raft 统一维护。

---

## 2. 目标与非目标

### 2.1 目标（需要做）

- 提供战斗契约创建与见证者加入机制。
- 提供带见证者阈值签名的战斗结果提交机制。
- 保证领地归属与资源账本的强一致更新（原子提交）。
- 保证幂等（同一 battleId 不可重复结算）。
- 提供可查询的战斗记录与世界状态。

### 2.2 非目标（不做）

- 不实现实时战斗同步（位置、射击、技能逐帧状态）。
- 不实现 P2P 网络细节（打洞、重传、语音、帧同步）。
- 不实现完整反作弊系统（仅做结算证明校验）。
- 不实现复杂匹配、社交、公会、交易所等外围系统。
- 不改 Raft 为加权投票或其他变体。

---

## 3. 术语分层（避免与 Raft 角色混淆）

阅读本文档时，请区分两类**互不对应**的概念：

| 类别 | 含义 | 本文档中的用语 |
|------|------|----------------|
| **共识层（Raft 集群拓扑）** | 部署在一起的一组服务进程，通过 Raft 选主、复制日志 | `Leader` / `Follower` / `Candidate`（与论文及代码一致，**不再使用**「天子」「国王成员」等别称，以免与下表混淆） |
| **业务层（游戏状态与参与者）** | 存在**账本状态**里的实体与规则：谁领哪块地、谁当见证、治理投票等 | `Lord`（领主）、`Witness`（见证者）、领土/资源键、治理提案等 |

**务必分清：**

- **Raft 的 Leader**：算法角色，表示当前负责接收客户端写、推进日志复制的**那一个副本进程**。与「谁在游戏里当皇帝/国王」**无关**。
- **游戏里的领主 / 见证者**：**状态机里的一条条业务数据与规则**，可以有很多领主、很多见证关系；它们**不是** Raft 节点上的进程角色。

后续章节若出现「治理」「让位」等词，均指**业务命令与游戏内规则**；Raft **内建选举**仍只由超时、`term`、投票决定，不由世界观叙事替代。

---

## 4. 总体架构

系统分三层（**自上而下**；**与 Raft Leader 是否为「主」无字面一一对应**）：

1. **业务层（战斗层 / P2P）**
   - 负责实时战斗逻辑与状态同步。
   - 负责领土划分、交换、资源流转规则的业务判定与合理性约束。
   - 产出战斗结果摘要（resultHash）。

2. **见证与治理层（业务前置，非 Raft 选主）**
   - 负责见证者加入、见证阈值校验、结果背书。
   - 负责**游戏内**领主权重与治理规则（如谋反/立储/让位等**业务语义**）；**不替代、不实现** Raft 内建选举。
   - 输出可提交到账本层的治理决议、结算证明等**已结构化命令**。

3. **账本层（Raft 复制日志 + 应用层状态机）**
   - 校验请求合法性、签名阈值、并发条件。
   - 将命令作为日志条目写入 Raft，由共识保证顺序与多副本一致。
   - 通过 `ApplyMsg` 顺序应用到**世界状态**（KV 视图中的 battle/territory/player 等）。

---

## 5. 数据边界与一致性边界

### 5.1 进入 Raft 的数据（强一致）

- 战斗契约（battleId、participants、witnessSet、阈值、状态）。
- 领地归属（territoryId -> owner + version + lock）。
- 资源账本（playerId -> balance/frozen/version）。
- 战斗结算记录（battleId -> status/resultHash/signatures）。

### 5.2 不进入 Raft 的数据（弱一致/实时）

- 帧级战斗状态。
- AOI 广播状态。
- 临时网络连接状态。

---

## 6. 核心流程

### 6.1 创建战斗契约

1. 发起方提交 `CreateBattleContract`。
2. 状态机记录 battle 基础信息，状态置为 `PENDING`。

### 6.2 邀请并加入见证者

1. 发起方邀请其他领主。
2. 见证者提交 `JoinAsWitness`（含签名）。
3. 达到最小见证者数量后允许激活。

### 6.3 激活战斗

1. 提交 `ActivateBattle`。
2. 状态机将 battle 状态置为 `ACTIVE`。
3. 对被争夺领地设置锁（`territoryLock = battleId`）。

### 6.4 提交结算

1. 战斗结束后提交 `CommitBattleResult`。
2. 校验：
   - battle 状态为 `ACTIVE`；
   - 签名达到阈值（示例：3选2）；
   - 领地锁/版本匹配；
   - battleId 未结算（幂等）。
3. 原子更新：
   - 领地归属；
   - 资源增减；
   - battle 记录状态置为 `COMMITTED`；
   - 释放领地锁。

### 6.5 失败与争议

- 超时未凑齐见证者：`PENDING -> EXPIRED`。
- 激活后未提交结算：`ACTIVE -> DISPUTED/ABORTED`（按策略处理）。
- 重复提交 battleId：返回已处理结果，不重复记账。

---

## 7. MVP 建议参数

- Raft 节点数：5。
- 每场战斗见证者：3。
- 结算签名阈值：2/3。
- 领地并发控制：按 `territoryId` 加锁。
- 幂等键：`battleId`。

---

## 8. 与现有代码的改造原则

### 8.1 保持不动

- `src/raftCore` 中 Raft 选举、复制、提交、快照核心逻辑。
- `src/raftRpcPro/raftRPC.proto`（Raft 节点间 RPC）。

### 8.2 需要改造

- 将 `KvServer` 状态机语义从 KV 改为世界账本。
- 对外业务命名使用 `ArchiveServer`（当前为 `KvServer` 的别名，不破坏原有代码）。
- 将 `Op` 命令从 `Put/Get/Append` 扩展为业务命令：
  - `CreateBattleContract`
  - `JoinAsWitness`
  - `ActivateBattle`
  - `CommitBattleResult`
  - `QueryTerritory`
  - `QueryPlayerResource`
- 新增账本服务 RPC（建议新增 proto，而非复用 kvServerRPC）。

### 8.4 当前必须完成的最小 RPC 范围（简历导向）

为避免范围失控，当前阶段仅要求打通以下最小 RPC 写入闭环：

- `CreateBattleContract` / `CreateBattleContract_CN`
- `JoinAsWitness` / `JoinAsWitness_CN`
- `ActivateBattle` / `ActivateBattle_CN`
- `CommitBattleResult` / `CommitBattleResult_CN`

说明：

- 以上命令统一通过现有 `PutAppend` 通道进入 Raft 日志。
- `Op.Value` 使用 protobuf `Struct` 负载（兼容老字符串格式）。
- RPC 返回值要求可区分：成功、字段错误、状态错误、见证不足、领地冲突。

当前阶段可不新增独立 query RPC，只要写入链路与错误码稳定即可。

### 8.5 已补齐的治理类账本命令（当前实现）

在现有 `PutAppend` 通道上，账本层已支持以下**业务治理**命令（经 Raft 复制，与 Raft 选主无关）：

- `ProposeDepose` / `ProposeDepose_CN`（发起治理提案）
- `CastGovernanceVote` / `CastGovernanceVote_CN`（治理投票）
- `FinalizeGovernance` / `FinalizeGovernance_CN`（治理结案）

治理状态存储在键空间：

- `governance/{proposal_id}`

建议 payload 字段：

- `proposal_id`
- `proposal_type`（例如 `DEPOSE` / `SUCCESSION`）
- `target_leader_id`
- `proposer_id`
- `pass_threshold`
- `voter_id`
- `vote`（`approve` / `reject`）

新增错误码：

- `ErrGovernanceNotFound`
- `ErrGovernanceState`
- `ErrVoteDuplicate`

### 8.3 命令命名规范（英文保留 + 中文别名）

命令常量统一放在 `ArchiveCommand` 命名空间中，规则如下：

- 英文命令常量沿用原名（如 `kGet`）。
- 中文别名使用同名后缀 `_CN`（如 `kGet_CN`）。
- 中英文命令同时兼容，便于技术实现与业务表达并存。

当前命令对照如下：

- `kGet` = `Get`
- `kGet_CN` = `去查！`

- `kPut` = `Put`
- `kPut_CN` = `记录在册`

- `kAppend` = `Append`
- `kAppend_CN` = `罪加一等`

- `kCreateBattleContract` = `CreateBattleContract`
- `kCreateBattleContract_CN` = `下战书`

- `kJoinAsWitness` = `JoinAsWitness`
- `kJoinAsWitness_CN` = `让英雄查英雄`

- `kActivateBattle` = `ActivateBattle`
- `kActivateBattle_CN` = `全军将士听令`

- `kCommitBattleResult` = `CommitBattleResult`
- `kCommitBattleResult_CN` = `打扫战场`

- `kUpdateTerritoryOwnership` = `UpdateTerritoryOwnership`
- `kUpdateTerritoryOwnership_CN` = `割地`

- `kAdjustPlayerResource` = `AdjustPlayerResource`
- `kAdjustPlayerResource_CN` = `赔款`

语义说明：

- 读命令：`kGet`、`kGet_CN`
- 追加写命令：`kAppend`、`kAppend_CN`
- 其余命令按写入路径进入 Raft 日志并应用到状态机

---

## 9. 风险与约束

- 见证者在线率不足会影响开战速度。
- 仅凭签名机制无法覆盖所有作弊场景（需后续反作弊体系）。
- 领地高并发争夺下，锁策略与超时策略需要持续调优。
- 若未来引入动态分片/跨集群，需要独立的路由与事务方案。

### 9.1 本阶段明确不做（冻结范围）

- 不改 Raft 核心算法与节点间协议。
- 不引入密码学签名验签实现（仅保留接口语义）。
- 不引入自动超时调度器（EXPIRED/DISPUTED 后续再做）。
- 不做完整查询子系统与可视化管理端。
- 不做分片、多集群、成员变更等复杂工程化能力。

---

## 10. 里程碑计划

### M1：账本最小可用

- 完成命令结构改造。
- 完成 battle 创建/见证者加入/激活/结算链路。
- 完成领地锁与幂等。

### M2：稳定性增强

- 完成超时状态机（EXPIRED/DISPUTED）。
- 增加审计查询接口。
- 增加基础压测与故障测试（节点重启、网络抖动）。

### M1.2：结构化载荷（已实现）

- `Op.Value` 支持 protobuf 结构化负载（`google.protobuf.Struct` 序列化 bytes）。
- 解析策略为“先 protobuf，后兼容旧字符串格式（`key=value;...`）”。
- 业务字段建议统一使用：
  - `battle_id`
  - `territory_id`
  - `required_witnesses`
  - `threshold`
  - `witness_id`
  - `winner_id`
  - `loser_id`
  - `resource_delta`

### M3：工程化增强

- 优化快照与恢复速度。
- 引入见证者信誉/激励机制。
- 对接业务服（战斗系统）标准化协议。

---

## 11. 验收标准

- 同一 battleId 多次提交只结算一次。
- 同一领地并发结算不会出现双归属。
- 少数节点故障不影响账本可用性与一致性。
- 重启后可从持久化/快照恢复一致状态。

### 11.1 最小演示用例（必须可跑）

- 用例1：正常流程  
  `CreateBattleContract -> JoinAsWitness -> ActivateBattle -> CommitBattleResult` 返回成功，且 battle 状态为 `COMMITTED`。

- 用例2：见证不足  
  在见证者不足情况下 `ActivateBattle` 返回 `ErrWitnessNotEnough`。

- 用例3：领地冲突  
  两场 battle 争抢同一领地时，后到激活/结算返回 `ErrTerritoryConflict`。

---

## 12. 一句话结论

本项目采用“战斗实时层与强一致账本层解耦”的设计：战斗快路径留在业务层，世界真相交给 Raft，确保领地与资源变更在分布式环境下可验证、可审计、可恢复。

---

## 13. 当前完成情况（用于阶段汇报）

已完成（聚焦简历可展示闭环）：

- 基于现有 Raft/KV 工程完成账本层语义改造，不改 Raft 核心。
- 引入 `ArchiveServer` 业务命名（兼容原 `KvServer`）。
- 完成中英文双命令体系（英文原命令 + `_CN` 别名）。
- 打通最小写入闭环：
  - `CreateBattleContract`
  - `JoinAsWitness`
  - `ActivateBattle`
  - `CommitBattleResult`
- 完成 M1.1 错误码返回：
  - `ErrInvalidPayload`
  - `ErrBattleNotFound`
  - `ErrBattleState`
  - `ErrWitnessNotEnough`
  - `ErrTerritoryConflict`
- 完成 M1.2 结构化负载：
  - `Op.Value` 支持 `protobuf Struct`
  - 兼容旧字符串负载（`key=value;...`）

---

## 14. 下一步与后续计划（含业务外对战基础设施）

说明：以下计划仍然不实现具体战斗玩法逻辑，但会补齐“玩家对战链路 + 见证者机制 + 账本提交”的工程能力。

### 14.1 P1（必须完成，近期）

1. 补最小客户端示例：演示 `Struct` 负载构造与 4 个核心命令调用。
2. 补 3 个演示脚本/测试场景（正常、见证不足、领地冲突）。
3. 补 README 快速演示章节（命令对照 + 启动步骤 + 样例请求）。
4. 收口日志与错误码，保证排障路径清晰。

### 14.2 P2（需要完成，业务层之外）

1. **玩家对战会话层（不含玩法）**
   - 定义 battle 会话生命周期：`CREATED -> MATCHED -> FIGHTING -> RESULT_PENDING -> COMMITTED/ABORTED`
   - 提供最小会话接口：创建会话、加入会话、上报战斗摘要
2. **见证者协调层**
   - 见证者候选池、邀请、确认、退出
   - 见证者最小人数与阈值检查前置（开战前检查）
3. **结果摘要协议层**
   - 统一结果摘要字段（battleId、participants、hash、winner、resourceDelta）
   - 统一摘要编码方式（protobuf）
4. **账本提交网关**
   - 将会话层结果转换为 `Create/Join/Activate/Commit` 命令
   - 统一错误码映射，避免上层直接依赖状态机内部细节

### 14.3 P3（可选增强，后续）

1. 见证者信誉与惩罚机制（非密码学验签）。
2. 结果摘要回放校验工具（离线审计）。
3. Query 接口补齐（battle/territory/player）。
4. **Raft 集群动态成员变更**（工程能力，与游戏叙事无关）：
   - 当前实现为固定成员集群，不支持在线扩缩容；
   - 后续引入成员变更日志与 Joint Consensus；
   - 新节点先追日志/快照，再转为可投票节点。
5. **游戏内领主权重治理**（谋反/立储等，业务语义）：
   - 位于「见证与治理层」的规则定义，**不替代** Raft 内建选举；
   - 管辖范围等映射为**业务权重**（weight），变更通过治理类账本命令提交；
   - 挑战者权重等条件满足时可发起「谋反」类提案；**当前在任领主（业务对象）权重低于阈值**等条件满足时可发起「立储」类提案（若 payload 需表达「业务上的主事者」，字段名建议避免单独使用 `Leader`，以免与 Raft `Leader` 混淆）；
   - 提案与投票结果作为普通日志条目进入 Raft；
   - 若产品设计为「提案通过后需更换对外写入入口」，应通过**运维约定或显式步骤**使当前 Raft Leader 转移——仍走标准 Raft 流程，**不是**用游戏「让位」故事直接替换算法。

当前仍不做（冻结）：

- 不改 Raft 核心算法；
- 不引入复杂分片、多集群、成员变更；
- 不实现具体战斗玩法逻辑与实时同步细节。

---

## 15. 续写提示词（Prompt）

可直接复制给后续开发助手：

```text
你现在在维护一个基于 KVstorageBaseRaft-cpp 改造的“Raft 大世界战场档案账本层”项目。
目标是保持 Raft 核心不变，只完善最小可演示闭环，不做额外复杂功能。

当前已完成：
1) ArchiveServer 语义命名；
2) 命令体系（英文 + _CN 中文别名）；
3) M1 主流程：CreateBattleContract -> JoinAsWitness -> ActivateBattle -> CommitBattleResult；
4) M1.1 错误码回传；
5) M1.2 Op.Value 支持 protobuf Struct（兼容旧字符串格式）。

你下一步只允许做以下任务：
- 增加一个最小客户端示例，演示如何构造 protobuf Struct 并调用 PutAppend；
- 增加三条最小测试/演示用例（正常流程、见证不足、领地冲突）；
- 实现玩家对战会话层的最小状态流转（不包含玩法逻辑）；
- 实现见证者协调最小闭环（邀请/确认/阈值检查）；
- 更新 README 的“快速演示”章节。

约束：
- 不修改 raftCore 的选举/复制/提交核心算法；
- 不实现具体战斗玩法与实时同步算法；
- 代码改动尽量小，优先保证可编译和可演示。
```

---

## 16. 架构图（当前实现）

```mermaid
flowchart LR
    A[玩家/领主客户端] --> P[业务层<br/>战斗/领土交换规则]
    P -. 结果摘要 .-> Q[见证与治理层<br/>业务规则·非Raft选主]
    Q --> B[ArchiveServer RPC<br/>PutAppend]
    B --> C[账本层：Raft Leader 副本]
    C --> D[Raft Follower 副本]
    D --> C
    C --> E[ApplyMsg]
    E --> F[应用层状态机<br/>Battle/Territory/Resource]
    F --> G[KV 存储视图<br/>battle/* territory/* player/*]
    H[见证者/领主] --> Q
```

---

## 17. 分层定位补充（治理机制与 Raft 的分工）

「领主权重治理（谋反/立储/让位）」等属于**游戏内业务**，各层分工如下：

- **业务层**：提供领土、资源等**状态事实**，作为权重与治理计算的输入。
- **见证与治理层**：定义见证规则、权重计算、提案与投票是否通过；**不产生** Raft 选举事件。
- **账本层**：将治理类命令与投票结果作为日志条目持久化，经 Raft 达成多副本强一致。
- **Raft 内核层**（`raftCore`）：仅实现论文中的选举、复制、提交、快照；**与游戏内「谁当领主」无直接映射**。

**避免混淆的两条底线：**

1. **业务上的「让位 / 立储」**：改变的是**状态机里的治理结果**（键值、版本、业务 Leader 字段等），叙述上可与剧情绑定。
2. **Raft 上的 Leader 变更**：仅由**共识算法**（心跳超时、选举、term）驱动；若运维上需要换主，须通过下线节点、触发选举等**工程手段**，与剧情用词分开描述。

二者可在产品上「同时发生」，但文档与接口命名中应区分 **业务字段** 与 **Raft 角色**，不宜用同一套「天子/国王」称呼指代两种含义。

---

## 18. 与当前代码实现的对照（维护说明）

本文档以**业务与协议设计**为主；具体 RPC 名称、HTTP 路径、批量读 **`MGet`**、HTTP 桥阻塞模型、沙盘页与 `lord_avatar_urls.json` 等**以仓库内实现与下列文档为准**：

- **`docs/架构与实现导览.md`**：分层、网络与并发、MGet 动机、持久化注意点
- **`docs/KvServer-RPC接口说明.md`**：protobuf 方法与字段
- **`docs/服务启动命令手册.md`**：编译与启动命令

若设计章节与源码冲突，**优先以源码与上述三份文档**为准迭代本文档。
