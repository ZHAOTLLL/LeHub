# net

网络连接模块（仅放网络能力与接口），用于和 `raftCore`、`powerLayer`、`businessSim` 解耦。

当前职责：

- TCP 连接相关能力与抽象接口
- WebSocket 连接相关能力与抽象接口
- 连接管理与会话生命周期接口
- Raft 节点间网络客户端（`RaftRpcUtil`）

不放置：

- Raft 状态机业务逻辑
- 权力层治理逻辑
- 业务层战斗逻辑
