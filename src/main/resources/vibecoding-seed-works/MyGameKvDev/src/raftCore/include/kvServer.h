// KV服务器：基于Raft共识算法的分布式键值存储服务器，提供Get、Put、Append、MGet等操作接口
// 实现大战场档案账本业务，包括战斗契约、领土管理、资源分配、治理提案等功能
// 支持快照机制、重复请求检测、线性一致性保证
// 主要方法：Get、PutAppend、MGet、ReadRaftApplyCommandLoop、MakeSnapShot等
//
// 核心数据结构：
// - m_skipList：跳表实现的KV存储，作为状态机
// - m_kvDB：哈希表实现的KV存储（备用）
// - m_battleContracts：战斗契约状态映射
// - m_territoryOwner：领土所有权映射
// - m_playerResource：玩家资源映射
// - m_governanceProposals：治理提案映射
// - m_lastRequestId：客户端请求ID去重
// - waitApplyCh：等待应用命令的通道映射
//
// 构造和初始化：
// - KvServer(int me, int maxraftstate, string nodeInforFileName, short port)：构造函数
//   * me：节点ID
//   * maxraftstate：Raft状态大小阈值，超过时触发快照
//   * nodeInforFileName：节点信息配置文件
//   * port：RPC服务端口
// - StartKVServer()：启动KV服务器，注册RPC服务，启动应用循环
//
// RPC服务方法（重写基类）：
// - Get()：处理Get请求，从状态机读取键值
//   * 如果是Leader，直接从本地读取
//   * 如果不是Leader，返回错误让客户端重定向
// - PutAppend()：处理Put/Append请求，将命令提交到Raft
//   * 构造Op对象，调用Raft::Start()
//   * 等待命令被应用（通过waitApplyCh）
//   * 处理重复请求检测
// - MGet()：批量Get请求，一次获取多个键值
//   * 将多个key编码到一个Op中
//   * 在Leader上一次性查询，减少RPC调用
// - PersistState()：持久化状态，触发快照
// - ForceElection()：强制选举，用于测试
//
// 核心业务逻辑：
// - ReadRaftApplyCommandLoop()：主循环，从Raft获取已提交的命令并应用
//   * 从applyChan读取ApplyMsg
//   * 区分普通命令和快照
//   * 调用相应的处理函数
// - GetCommandFromRaft()：处理来自Raft的普通命令
//   * 根据操作类型调用对应的执行函数
//   * 通知等待的客户端
// - GetSnapShotFromRaft()：处理来自Raft的快照
//   * 解析快照数据
//   * 恢复状态机
//   * 重建账本状态
//
// 命令执行：
// - ExecuteAppendOpOnKVDB()：执行Append操作，追加到现有值
// - ExecuteGetOpOnKVDB()：执行Get操作，从状态机读取
// - ExecutePutOpOnKVDB()：执行Put操作，设置键值
// - ExecuteMGetOpOnKVDB()：执行批量Get操作
//
// 账本业务方法（大战场档案账本）：
// - ApplyArchiveWriteCommand()：应用账本写命令
// - IsArchiveWriteCommand()：判断是否为账本写命令
// - ApplyCreateBattleContract()：创建战斗契约
//   * 解析payload获取battleId、territoryId等参数
//   * 创建BattleContractState并存储
//   * 更新领土锁定状态
// - ApplyJoinAsWitness()：加入见证
//   * 检查契约状态和见证数量
//   * 添加见证者到契约
// - ApplyActivateBattle()：激活战斗
//   * 检查见证数量是否达到阈值
//   * 更新契约状态为ACTIVE
// - ApplyCommitBattleResult()：提交战斗结果
//   * 验证契约状态
//   * 记录获胜者
//   * 更新领土所有权
// - ApplyDefectPlayer()：玩家背叛
// - ApplyProposeGovernance()：发起治理提案
// - ApplyCastGovernanceVote()：对治理提案投票
// - ApplyFinalizeGovernance()：终结治理提案
//
// 工具函数：
// - ParseCommandPayload()：解析命令payload（key=value;key2=value2格式）
// - ParseIntOrDefault()：解析整数或返回默认值
// - BuildBattleStateValue()：构建战斗状态值的字符串表示
// - BuildGovernanceStateValue()：构建治理状态值的字符串表示
// - JoinCsvSet()：将set转换为CSV字符串
// - BuildRequestKey()：构建请求的唯一键
// - UpdateCommandResult()：更新命令执行结果
// - GetCommandResultErr()：获取命令执行错误
// - EncodeMGetKeys()：编码MGet的keys为字符串
// - DecodeMGetKeys()：解码MGet的keys字符串
//
// 状态同步：
// - UpsertBattleStateToKv()：将战斗状态同步到KV存储
// - UpsertTerritoryOwnerToKv()：将领土所有权同步到KV存储
// - UpsertPlayerResourceToKv()：将玩家资源同步到KV存储
// - UpsertGovernanceStateToKv()：将治理状态同步到KV存储
//
// 快照和持久化：
// - MakeSnapShot()：创建快照
//   * 序列化跳表数据
//   * 序列化账本状态
//   * 序列化请求去重信息
// - IfNeedToSendSnapShotCommand()：检查是否需要发送快照命令
// - ReadSnapShotToInstall()：读取并安装快照
// - getSnapshotData()：获取快照数据
// - parseFromString()：从字符串解析快照
// - ResetArchiveStateUnlocked()：重置账本状态
// - RebuildArchiveStateFromKvUnlocked()：从KV重建账本状态
//
// 辅助方法：
// - ifRequestDuplicate()：检查请求是否重复
// - SendMessageToWaitChan()：发送消息到等待通道
// - DprintfKVDB()：打印KV数据库内容（调试用）
//
// 线程安全：使用std::mutex m_mtx保护所有共享状态的访问
#ifndef SKIP_LIST_ON_RAFT_KVSERVER_H
#define SKIP_LIST_ON_RAFT_KVSERVER_H

#include <boost/any.hpp>
#include <boost/archive/binary_iarchive.hpp>
#include <boost/archive/binary_oarchive.hpp>
#include <boost/archive/text_iarchive.hpp>
#include <boost/archive/text_oarchive.hpp>
#include <boost/foreach.hpp>
#include <boost/serialization/export.hpp>
#include <boost/serialization/serialization.hpp>
#include <boost/serialization/set.hpp>
#include <boost/serialization/unordered_map.hpp>
#include <boost/serialization/vector.hpp>
#include <iostream>
#include <mutex>
#include <set>
#include <unordered_map>
#include <vector>
#include "kvServerRPC.pb.h"
#include "raft.h"
#include "skipList.h"

class KvServer : raftKVRpcProctoc::kvServerRpc {
 private:
  std::mutex m_mtx;
  int m_me;
  std::shared_ptr<Raft> m_raftNode;
  std::shared_ptr<LockQueue<ApplyMsg> > applyChan;  // kvServer和raft节点的通信管道
  int m_maxRaftState;                               // snapshot if log grows this big

  // Your definitions here.
  std::string m_serializedKVData;  // todo ： 序列化后的kv数据，理论上可以不用，但是目前没有找到特别好的替代方法
  SkipList<std::string, std::string> m_skipList;
  std::unordered_map<std::string, std::string> m_kvDB;

  std::unordered_map<int, LockQueue<Op> *> waitApplyCh;
  // index(raft) -> chan  //？？？字段含义   waitApplyCh是一个map，键是int，值是Op类型的管道

  std::unordered_map<std::string, int> m_lastRequestId;  // clientid -> requestID  //一个kV服务器可能连接多个client
 public:
  // M1: 账本层核心状态（内存态，后续可升级为结构化持久化）
  struct BattleContractState {
    std::string battleId;
    std::string territoryId;
    std::string status;  // PENDING / ACTIVE / COMMITTED / EXPIRED
    int requiredWitnesses = 0;
    int threshold = 0;
    std::set<std::string> witnesses;
    bool settlementApplied = false;
    std::string winnerId;

    template <class Archive>
    void serialize(Archive& ar, const unsigned int version) {
      (void)version;
      ar &battleId;
      ar &territoryId;
      ar &status;
      ar &requiredWitnesses;
      ar &threshold;
      ar &witnesses;
      ar &settlementApplied;
      ar &winnerId;
    }
  };
  std::unordered_map<std::string, BattleContractState> m_battleContracts;
  std::unordered_map<std::string, std::string> m_territoryOwner;       // territoryId -> ownerPlayerId
  std::unordered_map<std::string, std::string> m_territoryBattleLock;  // territoryId -> battleId
  std::unordered_map<std::string, int> m_playerResource;               // playerId -> resource
  struct GovernanceProposalState {
    std::string proposalId;
    std::string proposalType;  // DEPOSE / SUCCESSION
    std::string targetLeaderId;
    std::string proposerId;
    std::string status;  // OPEN / PASSED / REJECTED / EXECUTED
    int passThreshold = 0;
    std::set<std::string> approveVoters;
    std::set<std::string> rejectVoters;

    template <class Archive>
    void serialize(Archive& ar, const unsigned int version) {
      (void)version;
      ar &proposalId;
      ar &proposalType;
      ar &targetLeaderId;
      ar &proposerId;
      ar &status;
      ar &passThreshold;
      ar &approveVoters;
      ar &rejectVoters;
    }
  };
  std::unordered_map<std::string, GovernanceProposalState> m_governanceProposals;
  struct CommandApplyResult {
    std::string err = OK;

    template <class Archive>
    void serialize(Archive& ar, const unsigned int version) {
      (void)version;
      ar &err;
    }
  };
 private:
  std::unordered_map<std::string, CommandApplyResult> m_lastCommandResult;  // client#request -> result

  // last SnapShot point , raftIndex
  int m_lastSnapShotRaftLogIndex;

 public:
  KvServer() = delete;

  KvServer(int me, int maxraftstate, std::string nodeInforFileName, short port);

  void StartKVServer();

  void DprintfKVDB();

  void ExecuteAppendOpOnKVDB(Op op);

  void ExecuteGetOpOnKVDB(Op op, std::string *value, bool *exist);

  void ExecutePutOpOnKVDB(Op op);
  // 账本层语义：应用一个写命令到世界状态存储。
  void ApplyArchiveWriteCommand(const Op& op);
  // 账本层语义：判断是否写命令（会进入raft日志并更新状态机）。
  static bool IsArchiveWriteCommand(const std::string& operation);
  // M1: 战场账本命令处理
  bool ApplyCreateBattleContract(const Op& op, std::string* err);
  bool ApplyJoinAsWitness(const Op& op, std::string* err);
  bool ApplyActivateBattle(const Op& op, std::string* err);
  bool ApplyCommitBattleResult(const Op& op, std::string* err);
  bool ApplyDefectPlayer(const Op& op, std::string* err);
  bool ApplyProposeGovernance(const Op& op, std::string* err);
  bool ApplyCastGovernanceVote(const Op& op, std::string* err);
  bool ApplyFinalizeGovernance(const Op& op, std::string* err);
  // M1: 工具函数（简单payload解析，格式 key=value;key2=value2）
  static std::unordered_map<std::string, std::string> ParseCommandPayload(const std::string& payload);
  static int ParseIntOrDefault(const std::unordered_map<std::string, std::string>& fields, const std::string& key,
                               int defaultValue);
  static std::string BuildBattleStateValue(const BattleContractState& state);
  static std::string BuildGovernanceStateValue(const GovernanceProposalState& state);
  static std::string JoinCsvSet(const std::set<std::string>& values);
  static std::string BuildRequestKey(const Op& op);
  void UpdateCommandResult(const Op& op, const std::string& err);
  std::string GetCommandResultErr(const Op& op);
  void UpsertBattleStateToKv(const BattleContractState& state);
  void UpsertTerritoryOwnerToKv(const std::string& territoryId, const std::string& ownerId);
  void UpsertPlayerResourceToKv(const std::string& playerId, int resource);
  void UpsertGovernanceStateToKv(const GovernanceProposalState& state);

  void Get(const raftKVRpcProctoc::GetArgs *args,
           raftKVRpcProctoc::GetReply
               *reply);  //将 GetArgs 改为rpc调用的，因为是远程客户端，即服务器宕机对客户端来说是无感的
  void ExecuteMGetOpOnKVDB(const Op &op, raftKVRpcProctoc::MGetReply *reply);
  void MGet(const raftKVRpcProctoc::MGetArgs *args, raftKVRpcProctoc::MGetReply *reply);
  /**
   * 從raft節點中獲取消息  （不要誤以爲是執行【GET】命令）
   * @param message
   */
  void GetCommandFromRaft(ApplyMsg message);

  bool ifRequestDuplicate(std::string ClientId, int RequestId);

  // clerk 使用RPC远程调用
  void PutAppend(const raftKVRpcProctoc::PutAppendArgs *args, raftKVRpcProctoc::PutAppendReply *reply);
  void PersistState(const raftKVRpcProctoc::PersistStateArgs *args, raftKVRpcProctoc::PersistStateReply *reply);
  void ForceElection(const raftKVRpcProctoc::ForceElectionArgs *args, raftKVRpcProctoc::ForceElectionReply *reply);

  ////一直等待raft传来的applyCh
  void ReadRaftApplyCommandLoop();

  void ReadSnapShotToInstall(std::string snapshot);

  bool SendMessageToWaitChan(const Op &op, int raftIndex);

  // 检查是否需要制作快照，需要的话就向raft之下制作快照
  void IfNeedToSendSnapShotCommand(int raftIndex, int proportion);

  // Handler the SnapShot from kv.rf.applyCh
  void GetSnapShotFromRaft(ApplyMsg message);

  std::string MakeSnapShot();
  static std::string EncodeMGetKeys(const std::vector<std::string>& keys);
  static bool DecodeMGetKeys(const std::string& payload, std::vector<std::string>* keys);

 public:  // for rpc
  void PutAppend(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::PutAppendArgs *request,
                 ::raftKVRpcProctoc::PutAppendReply *response, ::google::protobuf::Closure *done) override;

  void Get(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::GetArgs *request,
           ::raftKVRpcProctoc::GetReply *response, ::google::protobuf::Closure *done) override;

  void MGet(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::MGetArgs *request,
            ::raftKVRpcProctoc::MGetReply *response, ::google::protobuf::Closure *done) override;

  void PersistState(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::PersistStateArgs *request,
                    ::raftKVRpcProctoc::PersistStateReply *response, ::google::protobuf::Closure *done) override;

  void ForceElection(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::ForceElectionArgs *request,
                     ::raftKVRpcProctoc::ForceElectionReply *response, ::google::protobuf::Closure *done) override;

  /////////////////serialiazation start ///////////////////////////////
  // notice ： func serialize
 private:
  friend class boost::serialization::access;

  // When the class Archive corresponds to an output archive, the
  // & operator is defined similar to <<.  Likewise, when the class Archive
  // is a type of input archive the & operator is defined similar to >>.
  template <class Archive>
  void serialize(Archive &ar, const unsigned int version)  //这里面写需要序列话和反序列化的字段
  {
    ar &m_serializedKVData;

    // ar & m_kvDB;
    ar &m_lastRequestId;
  }
  std::string getSnapshotData();
  void parseFromString(const std::string &str);
  void ResetArchiveStateUnlocked();
  void RebuildArchiveStateFromKvUnlocked();

  /////////////////serialiazation end ///////////////////////////////
};

// 业务层别名：在不破坏已有示例代码的前提下，让类名更贴近项目语义。
using ArchiveServer = KvServer;

#endif  // SKIP_LIST_ON_RAFT_KVSERVER_H
