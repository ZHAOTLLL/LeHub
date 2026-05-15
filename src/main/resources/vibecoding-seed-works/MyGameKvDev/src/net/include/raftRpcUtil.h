// Raft节点间RPC工具：封装Raft节点之间的RPC通信（AppendEntries、RequestVote等）
// 主要方法：AppendEntries、RequestVote、InstallSnapshot
#ifndef NET_RAFT_RPC_UTIL_H
#define NET_RAFT_RPC_UTIL_H

#include <string>
#include "raftRPC.pb.h"

/// 维护当前节点对其他某一个结点的 Raft RPC 发送能力。
class RaftRpcUtil {
 private:
  raftRpcProctoc::raftRpc_Stub* stub_;

 public:
  bool AppendEntries(raftRpcProctoc::AppendEntriesArgs* args, raftRpcProctoc::AppendEntriesReply* response);
  bool InstallSnapshot(raftRpcProctoc::InstallSnapshotRequest* args, raftRpcProctoc::InstallSnapshotResponse* response);
  bool RequestVote(raftRpcProctoc::RequestVoteArgs* args, raftRpcProctoc::RequestVoteReply* response);

  RaftRpcUtil(std::string ip, short port);
  ~RaftRpcUtil();
};

#endif  // NET_RAFT_RPC_UTIL_H
