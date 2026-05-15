// KV服务器：基于Raft共识算法的分布式键值存储服务器，提供Get、Put、Append、MGet等操作接口
// 实现大战场档案账本业务，包括战斗契约、领土管理、资源分配、治理提案等功能
// 主要方法：Get、PutAppend、MGet、ReadRaftApplyCommandLoop、MakeSnapShot等
#include "kvServer.h"

#include <algorithm>
#include <cctype>
#include <cstring>
#include <fstream>
#include <rpcprovider.h>
#include <sstream>
#include <vector>
#include <google/protobuf/struct.pb.h>

#include "mprpcconfig.h"

namespace {

constexpr const char* kSnapshotMagic = "KVSNAP2\n";

struct SnapshotState {
  std::string kvDump;
  std::unordered_map<std::string, int> lastRequestId;
  std::unordered_map<std::string, KvServer::BattleContractState> battleContracts;
  std::unordered_map<std::string, std::string> territoryOwner;
  std::unordered_map<std::string, std::string> territoryBattleLock;
  std::unordered_map<std::string, int> playerResource;
  std::unordered_map<std::string, KvServer::GovernanceProposalState> governanceProposals;
  std::unordered_map<std::string, KvServer::CommandApplyResult> lastCommandResult;

  template <class Archive>
  void serialize(Archive& ar, const unsigned int version) {
    (void)version;
    ar &kvDump;
    ar &lastRequestId;
    ar &battleContracts;
    ar &territoryOwner;
    ar &territoryBattleLock;
    ar &playerResource;
    ar &governanceProposals;
    ar &lastCommandResult;
  }
};

std::string trim_copy(const std::string& input) {
  size_t begin = 0;
  size_t end = input.size();
  while (begin < end && std::isspace(static_cast<unsigned char>(input[begin]))) {
    ++begin;
  }
  while (end > begin && std::isspace(static_cast<unsigned char>(input[end - 1]))) {
    --end;
  }
  return input.substr(begin, end - begin);
}

void split_csv_set(const std::string& csv, std::set<std::string>* out) {
  if (!out) {
    return;
  }
  out->clear();
  std::stringstream ss(csv);
  std::string item;
  while (std::getline(ss, item, ',')) {
    item = trim_copy(item);
    if (!item.empty()) {
      out->insert(item);
    }
  }
}

std::string parse_semicolon_field(const std::string& payload, const std::string& key) {
  const std::string needle = key + "=";
  size_t pos = payload.find(needle);
  if (pos == std::string::npos) {
    return "";
  }
  pos += needle.size();
  size_t end = payload.find(';', pos);
  return payload.substr(pos, end == std::string::npos ? std::string::npos : end - pos);
}

}  // namespace

void KvServer::DprintfKVDB() {
  if (!Debug) {
    return;
  }
  std::lock_guard<std::mutex> lg(m_mtx);
  DEFER {
    // for (const auto &item: m_kvDB) {
    //     DPrintf("[DBInfo ----]Key : %s, Value : %s", &item.first, &item.second);
    // }
    m_skipList.display_list();
  };
}

void KvServer::ExecuteAppendOpOnKVDB(Op op) {
  // if op.IfDuplicate {   //get请求是可重复执行的，因此可以不用判复
  //	return
  // }
  m_mtx.lock();

  m_skipList.insert_set_element(op.Key, op.Value);

  // if (m_kvDB.find(op.Key) != m_kvDB.end()) {
  //     m_kvDB[op.Key] = m_kvDB[op.Key] + op.Value;
  // } else {
  //     m_kvDB.insert(std::make_pair(op.Key, op.Value));
  // }
  m_lastRequestId[op.ClientId] = op.RequestId;
  m_mtx.unlock();

  //    DPrintf("[KVServerExeAPPEND-----]ClientId :%d ,RequestID :%d ,Key : %v, value : %v", op.ClientId, op.RequestId,
  //    op.Key, op.Value)
  DprintfKVDB();
}

void KvServer::ExecuteGetOpOnKVDB(Op op, std::string *value, bool *exist) {
  m_mtx.lock();
  *value = "";
  *exist = false;
  if (m_skipList.search_element(op.Key, *value)) {
    *exist = true;
    // *value = m_skipList.se //value已经完成赋值了
  }
  // if (m_kvDB.find(op.Key) != m_kvDB.end()) {
  //     *exist = true;
  //     *value = m_kvDB[op.Key];
  // }
  m_lastRequestId[op.ClientId] = op.RequestId;
  m_mtx.unlock();

  if (*exist) {
    //                DPrintf("[KVServerExeGET----]ClientId :%d ,RequestID :%d ,Key : %v, value :%v", op.ClientId,
    //                op.RequestId, op.Key, value)
  } else {
    //        DPrintf("[KVServerExeGET----]ClientId :%d ,RequestID :%d ,Key : %v, But No KEY!!!!", op.ClientId,
    //        op.RequestId, op.Key)
  }
  DprintfKVDB();
}

void KvServer::ExecuteMGetOpOnKVDB(const Op &op, raftKVRpcProctoc::MGetReply *reply) {
  reply->clear_items();
  std::vector<std::string> key_list;
  if (!DecodeMGetKeys(op.Value, &key_list)) {
    reply->set_err(ErrInvalidPayload);
    return;
  }
  m_mtx.lock();
  for (const auto &k : key_list) {
    auto *item = reply->add_items();
    item->set_key(k);
    std::string val;
    if (m_skipList.search_element(k, val)) {
      item->set_err(OK);
      item->set_value(val);
    } else {
      item->set_err(ErrNoKey);
      item->set_value("");
    }
  }
  m_lastRequestId[op.ClientId] = op.RequestId;
  m_mtx.unlock();
  reply->set_err(OK);
  DprintfKVDB();
}

void KvServer::ExecutePutOpOnKVDB(Op op) {
  m_mtx.lock();
  m_skipList.insert_set_element(op.Key, op.Value);
  // m_kvDB[op.Key] = op.Value;
  m_lastRequestId[op.ClientId] = op.RequestId;
  m_mtx.unlock();

  //    DPrintf("[KVServerExePUT----]ClientId :%d ,RequestID :%d ,Key : %v, value : %v", op.ClientId, op.RequestId,
  //    op.Key, op.Value)
  DprintfKVDB();
}

std::unordered_map<std::string, std::string> KvServer::ParseCommandPayload(const std::string& payload) {
  std::unordered_map<std::string, std::string> fields;
  // M1.2: 优先按 protobuf Struct 解析（结构化负载）
  google::protobuf::Struct payloadProto;
  if (payloadProto.ParseFromString(payload)) {
    for (const auto& entry : payloadProto.fields()) {
      const auto& key = entry.first;
      const auto& value = entry.second;
      switch (value.kind_case()) {
        case google::protobuf::Value::kStringValue:
          fields[key] = value.string_value();
          break;
        case google::protobuf::Value::kNumberValue:
          fields[key] = std::to_string(static_cast<int>(value.number_value()));
          break;
        case google::protobuf::Value::kBoolValue:
          fields[key] = value.bool_value() ? "1" : "0";
          break;
        default:
          break;
      }
    }
    return fields;
  }
  // 兼容 M1/M1.1: 老格式 key=value;key2=value2
  std::stringstream ss(payload);
  std::string token;
  while (std::getline(ss, token, ';')) {
    if (token.empty()) {
      continue;
    }
    auto pos = token.find('=');
    if (pos == std::string::npos) {
      continue;
    }
    auto key = token.substr(0, pos);
    auto value = token.substr(pos + 1);
    fields[key] = value;
  }
  return fields;
}

int KvServer::ParseIntOrDefault(const std::unordered_map<std::string, std::string>& fields, const std::string& key,
                                int defaultValue) {
  auto it = fields.find(key);
  if (it == fields.end() || it->second.empty()) {
    return defaultValue;
  }
  try {
    return std::stoi(it->second);
  } catch (...) {
    return defaultValue;
  }
}

std::string KvServer::BuildBattleStateValue(const BattleContractState& state) {
  std::stringstream ss;
  ss << "battle_id=" << state.battleId << ";territory_id=" << state.territoryId << ";status=" << state.status
     << ";required_witnesses=" << state.requiredWitnesses << ";threshold=" << state.threshold
     << ";settlement_applied=" << (state.settlementApplied ? 1 : 0) << ";winner_id=" << state.winnerId
     << ";witnesses=" << JoinCsvSet(state.witnesses);
  return ss.str();
}

std::string KvServer::JoinCsvSet(const std::set<std::string>& values) {
  std::stringstream ss;
  bool first = true;
  for (const auto& value : values) {
    if (!first) {
      ss << ",";
    }
    ss << value;
    first = false;
  }
  return ss.str();
}

std::string KvServer::BuildGovernanceStateValue(const GovernanceProposalState& state) {
  std::stringstream ss;
  ss << "proposal_id=" << state.proposalId << ";proposal_type=" << state.proposalType
     << ";target_leader_id=" << state.targetLeaderId << ";proposer_id=" << state.proposerId << ";status=" << state.status
     << ";pass_threshold=" << state.passThreshold << ";approve_count=" << state.approveVoters.size()
     << ";reject_count=" << state.rejectVoters.size() << ";approve_voters=" << JoinCsvSet(state.approveVoters)
     << ";reject_voters=" << JoinCsvSet(state.rejectVoters);
  return ss.str();
}

std::string KvServer::BuildRequestKey(const Op& op) { return op.ClientId + "#" + std::to_string(op.RequestId); }

void KvServer::UpdateCommandResult(const Op& op, const std::string& err) {
  m_lastCommandResult[BuildRequestKey(op)] = CommandApplyResult{err};
}

std::string KvServer::GetCommandResultErr(const Op& op) {
  auto it = m_lastCommandResult.find(BuildRequestKey(op));
  if (it == m_lastCommandResult.end()) {
    return OK;
  }
  if (it->second.err.empty()) {
    return OK;
  }
  return it->second.err;
}

void KvServer::UpsertBattleStateToKv(const BattleContractState& state) {
  std::string k = "battle/" + state.battleId;
  std::string v = BuildBattleStateValue(state);
  m_skipList.insert_set_element(k, v);
}

void KvServer::UpsertTerritoryOwnerToKv(const std::string& territoryId, const std::string& ownerId) {
  std::string k = "territory/" + territoryId;
  std::string val = "owner=" + ownerId;
  m_skipList.insert_set_element(k, val);
}

void KvServer::UpsertPlayerResourceToKv(const std::string& playerId, int resource) {
  std::string k = "player/" + playerId + "/resource";
  std::string val = std::to_string(resource);
  m_skipList.insert_set_element(k, val);
}

void KvServer::UpsertGovernanceStateToKv(const GovernanceProposalState& state) {
  std::string k = "governance/" + state.proposalId;
  std::string v = BuildGovernanceStateValue(state);
  m_skipList.insert_set_element(k, v);
}

std::string KvServer::EncodeMGetKeys(const std::vector<std::string>& keys) {
  std::string payload;
  for (const auto& key : keys) {
    const uint32_t len = static_cast<uint32_t>(key.size());
    char lenBytes[sizeof(uint32_t)];
    std::memcpy(lenBytes, &len, sizeof(uint32_t));
    payload.append(lenBytes, sizeof(uint32_t));
    payload.append(key);
  }
  return payload;
}

bool KvServer::DecodeMGetKeys(const std::string& payload, std::vector<std::string>* keys) {
  if (!keys) {
    return false;
  }
  keys->clear();
  size_t pos = 0;
  while (pos < payload.size()) {
    if (payload.size() - pos < sizeof(uint32_t)) {
      keys->clear();
      return false;
    }
    uint32_t len = 0;
    std::memcpy(&len, payload.data() + pos, sizeof(uint32_t));
    pos += sizeof(uint32_t);
    if (payload.size() - pos < len) {
      keys->clear();
      return false;
    }
    keys->push_back(payload.substr(pos, len));
    pos += len;
  }
  return true;
}

bool KvServer::ApplyCreateBattleContract(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string battleId = fields["battle_id"];
  if (battleId.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  auto existed = m_battleContracts.find(battleId);
  if (existed != m_battleContracts.end()) {
    // 仅「仍在挂单」时重复下战书视为成功；已激活/已结算等再发 Create 应失败，避免误以为重置了战斗
    if (existed->second.status != "PENDING") {
      *err = ErrBattleState;
      return false;
    }
    *err = OK;
    return true;
  }
  BattleContractState state;
  state.battleId = battleId;
  state.territoryId = fields["territory_id"];
  state.status = "PENDING";
  state.requiredWitnesses = ParseIntOrDefault(fields, "required_witnesses", 3);
  state.threshold = ParseIntOrDefault(fields, "threshold", 2);
  if (state.threshold <= 0) {
    state.threshold = 1;
  }
  if (state.requiredWitnesses < state.threshold) {
    state.requiredWitnesses = state.threshold;
  }
  m_battleContracts[battleId] = state;
  UpsertBattleStateToKv(state);
  *err = OK;
  return true;
}

bool KvServer::ApplyJoinAsWitness(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string battleId = fields["battle_id"];
  std::string witnessId = fields["witness_id"];
  if (battleId.empty() || witnessId.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  auto it = m_battleContracts.find(battleId);
  if (it == m_battleContracts.end()) {
    *err = ErrBattleNotFound;
    return false;
  }
  auto& state = it->second;
  if (state.status == "COMMITTED" || state.status == "EXPIRED") {
    *err = ErrBattleState;
    return false;
  }
  state.witnesses.insert(witnessId);
  UpsertBattleStateToKv(state);
  *err = OK;
  return true;
}

bool KvServer::ApplyActivateBattle(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string battleId = fields["battle_id"];
  if (battleId.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  auto it = m_battleContracts.find(battleId);
  if (it == m_battleContracts.end()) {
    *err = ErrBattleNotFound;
    return false;
  }
  auto& state = it->second;
  if (state.status == "COMMITTED") {
    *err = ErrBattleState;
    return false;
  }
  if (static_cast<int>(state.witnesses.size()) < state.requiredWitnesses) {
    *err = ErrWitnessNotEnough;
    return false;
  }
  if (!state.territoryId.empty()) {
    auto lockIt = m_territoryBattleLock.find(state.territoryId);
    if (lockIt != m_territoryBattleLock.end() && lockIt->second != battleId) {
      *err = ErrTerritoryConflict;
      return false;
    }
    m_territoryBattleLock[state.territoryId] = battleId;
  }
  state.status = "ACTIVE";
  UpsertBattleStateToKv(state);
  *err = OK;
  return true;
}

bool KvServer::ApplyCommitBattleResult(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string battleId = fields["battle_id"];
  if (battleId.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  auto it = m_battleContracts.find(battleId);
  if (it == m_battleContracts.end()) {
    *err = ErrBattleNotFound;
    return false;
  }
  auto& state = it->second;
  if (state.settlementApplied) {
    *err = OK;
    return true;  // 幂等：已结算直接成功返回
  }
  if (state.status != "ACTIVE") {
    *err = ErrBattleState;
    return false;
  }
  if (static_cast<int>(state.witnesses.size()) < state.threshold) {
    *err = ErrWitnessNotEnough;
    return false;
  }
  if (!state.territoryId.empty()) {
    auto lockIt = m_territoryBattleLock.find(state.territoryId);
    if (lockIt == m_territoryBattleLock.end() || lockIt->second != battleId) {
      *err = ErrTerritoryConflict;
      return false;
    }
  }
  std::string winnerId = fields["winner_id"];
  if (winnerId.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  std::string loserId = fields["loser_id"];
  int resourceDelta = ParseIntOrDefault(fields, "resource_delta", 0);
  if (resourceDelta < 0) {
    *err = ErrInvalidPayload;
    return false;
  }
  if (!loserId.empty()) {
    const auto loserIt = m_playerResource.find(loserId);
    const int loserResource = loserIt == m_playerResource.end() ? 0 : loserIt->second;
    if (loserResource < resourceDelta) {
      *err = ErrResourceInsufficient;
      return false;
    }
  }
  state.winnerId = winnerId;
  state.settlementApplied = true;
  state.status = "COMMITTED";
  if (!state.territoryId.empty() && !winnerId.empty()) {
    m_territoryOwner[state.territoryId] = winnerId;
    UpsertTerritoryOwnerToKv(state.territoryId, winnerId);
    m_territoryBattleLock.erase(state.territoryId);
  }
  if (!winnerId.empty()) {
    m_playerResource[winnerId] += resourceDelta;
    UpsertPlayerResourceToKv(winnerId, m_playerResource[winnerId]);
  }
  if (!loserId.empty()) {
    m_playerResource[loserId] -= resourceDelta;
    UpsertPlayerResourceToKv(loserId, m_playerResource[loserId]);
  }
  UpsertBattleStateToKv(state);
  *err = OK;
  return true;
}

bool KvServer::ApplyDefectPlayer(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string territoryId = fields["territory_id"];
  std::string fromLordId = fields["from_lord_id"];
  std::string toLordId = fields["to_lord_id"];
  if (territoryId.empty() || fromLordId.empty() || toLordId.empty() || fromLordId == toLordId) {
    *err = ErrInvalidPayload;
    return false;
  }

  auto ownerIt = m_territoryOwner.find(territoryId);
  if (ownerIt == m_territoryOwner.end() || ownerIt->second != fromLordId) {
    *err = ErrOwnerMismatch;
    return false;
  }
  if (m_territoryBattleLock.find(territoryId) != m_territoryBattleLock.end()) {
    *err = ErrTerritoryConflict;
    return false;
  }

  m_territoryOwner[territoryId] = toLordId;
  UpsertTerritoryOwnerToKv(territoryId, toLordId);
  *err = OK;
  return true;
}

bool KvServer::ApplyProposeGovernance(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string proposalId = fields["proposal_id"];
  if (proposalId.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  if (m_governanceProposals.find(proposalId) != m_governanceProposals.end()) {
    *err = OK;
    return true;
  }
  GovernanceProposalState state;
  state.proposalId = proposalId;
  state.proposalType = fields["proposal_type"];
  state.targetLeaderId = fields["target_leader_id"];
  state.proposerId = fields["proposer_id"];
  state.status = "OPEN";
  state.passThreshold = ParseIntOrDefault(fields, "pass_threshold", 2);
  if (state.passThreshold <= 0) {
    state.passThreshold = 1;
  }
  m_governanceProposals[proposalId] = state;
  UpsertGovernanceStateToKv(state);
  *err = OK;
  return true;
}

bool KvServer::ApplyCastGovernanceVote(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string proposalId = fields["proposal_id"];
  std::string voterId = fields["voter_id"];
  std::string vote = fields["vote"];
  if (proposalId.empty() || voterId.empty() || vote.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  auto it = m_governanceProposals.find(proposalId);
  if (it == m_governanceProposals.end()) {
    *err = ErrGovernanceNotFound;
    return false;
  }
  auto& state = it->second;
  if (state.status != "OPEN") {
    *err = ErrGovernanceState;
    return false;
  }
  if (state.approveVoters.count(voterId) || state.rejectVoters.count(voterId)) {
    *err = ErrVoteDuplicate;
    return false;
  }
  if (vote == "approve") {
    state.approveVoters.insert(voterId);
  } else if (vote == "reject") {
    state.rejectVoters.insert(voterId);
  } else {
    *err = ErrInvalidPayload;
    return false;
  }
  UpsertGovernanceStateToKv(state);
  *err = OK;
  return true;
}

bool KvServer::ApplyFinalizeGovernance(const Op& op, std::string* err) {
  auto fields = ParseCommandPayload(op.Value);
  std::string proposalId = fields["proposal_id"];
  if (proposalId.empty()) {
    *err = ErrInvalidPayload;
    return false;
  }
  auto it = m_governanceProposals.find(proposalId);
  if (it == m_governanceProposals.end()) {
    *err = ErrGovernanceNotFound;
    return false;
  }
  auto& state = it->second;
  if (state.status != "OPEN") {
    *err = ErrGovernanceState;
    return false;
  }
  if (static_cast<int>(state.approveVoters.size()) >= state.passThreshold) {
    state.status = "PASSED";
  } else if (static_cast<int>(state.rejectVoters.size()) >= state.passThreshold) {
    state.status = "REJECTED";
  } else {
    *err = ErrGovernanceState;
    return false;
  }
  UpsertGovernanceStateToKv(state);
  *err = OK;
  return true;
}

bool KvServer::IsArchiveWriteCommand(const std::string& operation) {
  return operation != ArchiveCommand::kGet && operation != ArchiveCommand::kGet_CN &&
         operation != ArchiveCommand::kMGet;
}

void KvServer::ApplyArchiveWriteCommand(const Op& op) {
  // 第一阶段账本层：KV状态机存储，按业务命令语义统一归入写路径。
  // 后续可将 Value 从字符串替换为结构化序列化对象。
  if (op.Operation == ArchiveCommand::kCreateBattleContract ||
      op.Operation == ArchiveCommand::kCreateBattleContract_CN) {
    std::string err = OK;
    if (ApplyCreateBattleContract(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kJoinAsWitness || op.Operation == ArchiveCommand::kJoinAsWitness_CN) {
    std::string err = OK;
    if (ApplyJoinAsWitness(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kActivateBattle || op.Operation == ArchiveCommand::kActivateBattle_CN) {
    std::string err = OK;
    if (ApplyActivateBattle(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kCommitBattleResult || op.Operation == ArchiveCommand::kCommitBattleResult_CN) {
    std::string err = OK;
    if (ApplyCommitBattleResult(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kDefectPlayer || op.Operation == ArchiveCommand::kDefectPlayer_CN) {
    std::string err = OK;
    if (ApplyDefectPlayer(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kProposeDepose || op.Operation == ArchiveCommand::kProposeDepose_CN) {
    std::string err = OK;
    if (ApplyProposeGovernance(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kCastGovernanceVote || op.Operation == ArchiveCommand::kCastGovernanceVote_CN) {
    std::string err = OK;
    if (ApplyCastGovernanceVote(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kFinalizeGovernance || op.Operation == ArchiveCommand::kFinalizeGovernance_CN) {
    std::string err = OK;
    if (ApplyFinalizeGovernance(op, &err)) {
      m_lastRequestId[op.ClientId] = op.RequestId;
    }
    UpdateCommandResult(op, err);
    return;
  }
  if (op.Operation == ArchiveCommand::kAppend || op.Operation == ArchiveCommand::kAppend_CN) {
    ExecuteAppendOpOnKVDB(op);
    UpdateCommandResult(op, OK);
    return;
  }
  if (op.Operation == ArchiveCommand::kPut_CN) {
    ExecutePutOpOnKVDB(op);
    UpdateCommandResult(op, OK);
    return;
  }
  if (op.Operation == ArchiveCommand::kUpdateTerritoryOwnership_CN ||
      op.Operation == ArchiveCommand::kUpdateTerritoryOwnership ||
      op.Operation == ArchiveCommand::kAdjustPlayerResource_CN ||
      op.Operation == ArchiveCommand::kAdjustPlayerResource) {
    ExecutePutOpOnKVDB(op);
    UpdateCommandResult(op, OK);
    return;
  }
  // Put 与战场账本写命令都使用覆盖写入模式。
  ExecutePutOpOnKVDB(op);
  UpdateCommandResult(op, OK);
}

// 处理来自clerk的Get RPC
void KvServer::Get(const raftKVRpcProctoc::GetArgs *args, raftKVRpcProctoc::GetReply *reply) {
  Op op;
  op.Operation = "Get";
  op.Key = args->key();
  op.Value = "";
  op.ClientId = args->clientid();
  op.RequestId = args->requestid();

  int raftIndex = -1;
  int _ = -1;
  bool isLeader = false;
  m_raftNode->Start(op, &raftIndex, &_,
                    &isLeader);  // raftIndex：raft预计的logIndex
                                 // ，虽然是预计，但是正确情况下是准确的，op的具体内容对raft来说 是隔离的

  if (!isLeader) {
    reply->set_err(ErrWrongLeader);
    return;
  }

  // create waitForCh
  m_mtx.lock();

  if (waitApplyCh.find(raftIndex) == waitApplyCh.end()) {
    waitApplyCh.insert(std::make_pair(raftIndex, new LockQueue<Op>()));
  }
  auto chForRaftIndex = waitApplyCh[raftIndex];

  m_mtx.unlock();  //直接解锁，等待任务执行完成，不能一直拿锁等待

  // timeout
  Op raftCommitOp;

  if (!chForRaftIndex->timeOutPop(CONSENSUS_TIMEOUT, &raftCommitOp)) {
    //        DPrintf("[GET TIMEOUT!!!]From Client %d (Request %d) To Server %d, key %v, raftIndex %d", args.ClientId,
    //        args.RequestId, kv.me, op.Key, raftIndex)
    // todo 2023年06月01日
    int _ = -1;
    bool isLeader = false;
    m_raftNode->GetState(&_, &isLeader);

    if (ifRequestDuplicate(op.ClientId, op.RequestId) && isLeader) {
      //如果超时，代表raft集群不保证已经commitIndex该日志，但是如果是已经提交过的get请求，是可以再执行的。
      // 不会违反线性一致性
      std::string value;
      bool exist = false;
      ExecuteGetOpOnKVDB(op, &value, &exist);
      if (exist) {
        reply->set_err(OK);
        reply->set_value(value);
      } else {
        reply->set_err(ErrNoKey);
        reply->set_value("");
      }
    } else {
      reply->set_err(ErrWrongLeader);  //返回这个，其实就是让clerk换一个节点重试
    }
  } else {
    // raft已经提交了该command（op），可以正式开始执行了
    //         DPrintf("[WaitChanGetRaftApplyMessage<--]Server %d , get Command <-- Index:%d , ClientId %d, RequestId
    //         %d, Opreation %v, Key :%v, Value :%v", kv.me, raftIndex, op.ClientId, op.RequestId, op.Operation, op.Key,
    //         op.Value)
    // todo 这里还要再次检验的原因：感觉不用检验，因为leader只要正确的提交了，那么这些肯定是符合的
    if (raftCommitOp.ClientId == op.ClientId && raftCommitOp.RequestId == op.RequestId) {
      std::string value;
      bool exist = false;
      ExecuteGetOpOnKVDB(op, &value, &exist);
      if (exist) {
        reply->set_err(OK);
        reply->set_value(value);
      } else {
        reply->set_err(ErrNoKey);
        reply->set_value("");
      }
    } else {
      reply->set_err(ErrWrongLeader);
      //            DPrintf("[GET ] 不满足：raftCommitOp.ClientId{%v} == op.ClientId{%v} && raftCommitOp.RequestId{%v}
      //            == op.RequestId{%v}", raftCommitOp.ClientId, op.ClientId, raftCommitOp.RequestId, op.RequestId)
    }
  }
  if (reply->err().empty()) {
    reply->set_err(ErrWrongLeader);
  }
  m_mtx.lock();  // todo 這個可以先弄一個defer，因爲刪除優先級並不高，先把rpc發回去更加重要
  auto tmp = waitApplyCh[raftIndex];
  waitApplyCh.erase(raftIndex);
  delete tmp;
  m_mtx.unlock();
}

void KvServer::MGet(const raftKVRpcProctoc::MGetArgs *args, raftKVRpcProctoc::MGetReply *reply) {
  reply->clear_items();
  reply->clear_err();
  if (args->keys_size() == 0) {
    reply->set_err(OK);
    return;
  }
  constexpr int kMaxMGetKeys = 8192;
  if (args->keys_size() > kMaxMGetKeys) {
    reply->set_err(ErrInvalidPayload);
    return;
  }
  Op op;
  op.Operation = ArchiveCommand::kMGet;
  op.Key = "";
  std::vector<std::string> keys;
  keys.reserve(static_cast<size_t>(args->keys_size()));
  for (int i = 0; i < args->keys_size(); ++i) {
    keys.push_back(args->keys(i));
  }
  op.Value = EncodeMGetKeys(keys);
  op.ClientId = args->clientid();
  op.RequestId = args->requestid();

  int raftIndex = -1;
  int _ = -1;
  bool isLeader = false;
  m_raftNode->Start(op, &raftIndex, &_, &isLeader);

  if (!isLeader) {
    reply->set_err(ErrWrongLeader);
    return;
  }

  m_mtx.lock();
  if (waitApplyCh.find(raftIndex) == waitApplyCh.end()) {
    waitApplyCh.insert(std::make_pair(raftIndex, new LockQueue<Op>()));
  }
  auto chForRaftIndex = waitApplyCh[raftIndex];
  m_mtx.unlock();

  Op raftCommitOp;
  if (!chForRaftIndex->timeOutPop(CONSENSUS_TIMEOUT, &raftCommitOp)) {
    int __ = -1;
    bool leaderNow = false;
    m_raftNode->GetState(&__, &leaderNow);
    if (ifRequestDuplicate(op.ClientId, op.RequestId) && leaderNow) {
      ExecuteMGetOpOnKVDB(op, reply);
    } else {
      reply->set_err(ErrWrongLeader);
    }
  } else {
    if (raftCommitOp.ClientId == op.ClientId && raftCommitOp.RequestId == op.RequestId) {
      ExecuteMGetOpOnKVDB(op, reply);
    } else {
      reply->set_err(ErrWrongLeader);
    }
  }
  if (reply->err().empty()) {
    reply->set_err(ErrWrongLeader);
  }
  m_mtx.lock();
  auto tmp = waitApplyCh[raftIndex];
  waitApplyCh.erase(raftIndex);
  delete tmp;
  m_mtx.unlock();
}

void KvServer::GetCommandFromRaft(ApplyMsg message) {
  Op op;
  if (!op.parseFromString(message.Command)) {
    DPrintf("[KvServer::GetCommandFromRaft-kvserver{%d}] failed to parse command at index %d", m_me, message.CommandIndex);
    return;
  }

  DPrintf(
      "[KvServer::GetCommandFromRaft-kvserver{%d}] , Got Command --> Index:{%d} , ClientId %s, RequestId {%d}, "
      "Opreation %s, Key :%s, Value :%s",
      m_me, message.CommandIndex, op.ClientId.c_str(), op.RequestId, op.Operation.c_str(), op.Key.c_str(),
      op.Value.c_str());
  if (message.CommandIndex <= m_lastSnapShotRaftLogIndex) {
    return;
  }

  // State Machine (KVServer solute the duplicate problem)
  // duplicate command will not be exed
  if (!ifRequestDuplicate(op.ClientId, op.RequestId)) {
    if (IsArchiveWriteCommand(op.Operation)) {
      ApplyArchiveWriteCommand(op);
    }
    // kv.lastRequestId[op.ClientId] = op.RequestId 在 ExecuteXXX 里更新
  }
  //到这里kvDB已经制作了快照
  if (m_maxRaftState != -1) {
    IfNeedToSendSnapShotCommand(message.CommandIndex, 9);
    //如果raft的log太大（大于指定的比例）就把制作快照
  }

  // Send message to the chan of op.ClientId
  SendMessageToWaitChan(op, message.CommandIndex);
}

bool KvServer::ifRequestDuplicate(std::string ClientId, int RequestId) {
  std::lock_guard<std::mutex> lg(m_mtx);
  if (m_lastRequestId.find(ClientId) == m_lastRequestId.end()) {
    return false;
    // todo :不存在这个client就创建
  }
  return RequestId <= m_lastRequestId[ClientId];
}

// get和put//append執行的具體細節是不一樣的
// PutAppend在收到raft消息之後執行，具體函數裏面只判斷冪等性（是否重複）
// get函數收到raft消息之後在，因爲get無論是否重複都可以再執行
void KvServer::PutAppend(const raftKVRpcProctoc::PutAppendArgs *args, raftKVRpcProctoc::PutAppendReply *reply) {
  Op op;
  op.Operation = args->op();
  op.Key = args->key();
  op.Value = args->value();
  op.ClientId = args->clientid();
  op.RequestId = args->requestid();
  if (op.Operation.empty()) {
    reply->set_err(ErrWrongLeader);
    return;
  }
  int raftIndex = -1;
  int _ = -1;
  bool isleader = false;

  m_raftNode->Start(op, &raftIndex, &_, &isleader);

  if (!isleader) {
    DPrintf(
        "[func -KvServer::PutAppend -kvserver{%d}]From Client %s (Request %d) To Server %d, key %s, raftIndex %d , but "
        "not leader",
        m_me, args->clientid().c_str(), args->requestid(), m_me, op.Key.c_str(), raftIndex);

    reply->set_err(ErrWrongLeader);
    return;
  }
  DPrintf(
      "[func -KvServer::PutAppend -kvserver{%d}]From Client %s (Request %d) To Server %d, key %s, raftIndex %d , is "
      "leader ",
      m_me, args->clientid().c_str(), args->requestid(), m_me, op.Key.c_str(), raftIndex);
  m_mtx.lock();
  if (waitApplyCh.find(raftIndex) == waitApplyCh.end()) {
    waitApplyCh.insert(std::make_pair(raftIndex, new LockQueue<Op>()));
  }
  auto chForRaftIndex = waitApplyCh[raftIndex];

  m_mtx.unlock();  //直接解锁，等待任务执行完成，不能一直拿锁等待

  // timeout
  Op raftCommitOp;

  if (!chForRaftIndex->timeOutPop(CONSENSUS_TIMEOUT, &raftCommitOp)) {
    DPrintf(
        "[func -KvServer::PutAppend -kvserver{%d}]TIMEOUT PUTAPPEND !!!! Server %d , get Command <-- Index:%d , "
        "ClientId %s, RequestId %d, Opreation %s Key :%s, Value :%s",
        m_me, m_me, raftIndex, op.ClientId.c_str(), op.RequestId, op.Operation.c_str(), op.Key.c_str(),
        op.Value.c_str());

    if (ifRequestDuplicate(op.ClientId, op.RequestId)) {
      reply->set_err(GetCommandResultErr(op));  // 已提交后返回业务错误码
    } else {
      reply->set_err(ErrWrongLeader);  ///这里返回这个的目的让clerk重新尝试
    }
  } else {
    DPrintf(
        "[func -KvServer::PutAppend -kvserver{%d}]WaitChanGetRaftApplyMessage<--Server %d , get Command <-- Index:%d , "
        "ClientId %s, RequestId %d, Opreation %s, Key :%s, Value :%s",
        m_me, m_me, raftIndex, op.ClientId.c_str(), op.RequestId, op.Operation.c_str(), op.Key.c_str(),
        op.Value.c_str());
    if (raftCommitOp.ClientId == op.ClientId && raftCommitOp.RequestId == op.RequestId) {
      //可能发生leader的变更导致日志被覆盖，因此必须检查
      reply->set_err(GetCommandResultErr(op));
    } else {
      reply->set_err(ErrWrongLeader);
    }
  }

  if (reply->err().empty()) {
    reply->set_err(ErrWrongLeader);
  }

  m_mtx.lock();

  auto tmp = waitApplyCh[raftIndex];
  waitApplyCh.erase(raftIndex);
  delete tmp;
  m_mtx.unlock();
}

void KvServer::ReadRaftApplyCommandLoop() {
  while (true) {
    //如果只操作applyChan不用拿锁，因为applyChan自己带锁
    auto message = applyChan->Pop();  //阻塞弹出
    DPrintf(
        "---------------tmp-------------[func-KvServer::ReadRaftApplyCommandLoop()-kvserver{%d}] 收到了下raft的消息",
        m_me);
    // listen to every command applied by its raft ,delivery to relative RPC Handler

    if (message.CommandValid) {
      GetCommandFromRaft(message);
    }
    if (message.SnapshotValid) {
      GetSnapShotFromRaft(message);
    }
  }
}

std::string KvServer::getSnapshotData() {
  SnapshotState state;
  state.kvDump = m_skipList.dump_file();
  state.lastRequestId = m_lastRequestId;
  state.battleContracts = m_battleContracts;
  state.territoryOwner = m_territoryOwner;
  state.territoryBattleLock = m_territoryBattleLock;
  state.playerResource = m_playerResource;
  state.governanceProposals = m_governanceProposals;
  state.lastCommandResult = m_lastCommandResult;

  std::stringstream ss;
  ss << kSnapshotMagic;
  boost::archive::text_oarchive oa(ss);
  oa << state;
  return ss.str();
}

void KvServer::ResetArchiveStateUnlocked() {
  m_serializedKVData.clear();
  m_skipList.reset();
  m_kvDB.clear();
  m_lastRequestId.clear();
  m_battleContracts.clear();
  m_territoryOwner.clear();
  m_territoryBattleLock.clear();
  m_playerResource.clear();
  m_governanceProposals.clear();
  m_lastCommandResult.clear();
}

void KvServer::RebuildArchiveStateFromKvUnlocked() {
  m_battleContracts.clear();
  m_territoryOwner.clear();
  m_territoryBattleLock.clear();
  m_playerResource.clear();
  m_governanceProposals.clear();

  SkipListDump<std::string, std::string> dumper;
  std::stringstream ss(m_skipList.dump_file());
  try {
    boost::archive::text_iarchive ia(ss);
    ia >> dumper;
  } catch (...) {
    return;
  }

  const size_t n = std::min(dumper.keyDumpVt_.size(), dumper.valDumpVt_.size());
  for (size_t i = 0; i < n; ++i) {
    const std::string& key = dumper.keyDumpVt_[i];
    const std::string& value = dumper.valDumpVt_[i];
    if (key.rfind("battle/", 0) == 0 && key.find('/', 7) == std::string::npos) {
      auto fields = ParseCommandPayload(value);
      BattleContractState state;
      state.battleId = fields["battle_id"].empty() ? key.substr(7) : fields["battle_id"];
      state.territoryId = fields["territory_id"];
      state.status = fields["status"].empty() ? "PENDING" : fields["status"];
      state.requiredWitnesses = ParseIntOrDefault(fields, "required_witnesses", 0);
      state.threshold = ParseIntOrDefault(fields, "threshold", 0);
      split_csv_set(fields["witnesses"], &state.witnesses);
      state.settlementApplied = ParseIntOrDefault(fields, "settlement_applied", state.status == "COMMITTED" ? 1 : 0) != 0;
      state.winnerId = fields["winner_id"];
      m_battleContracts[state.battleId] = state;
      if (!state.territoryId.empty() && state.status == "ACTIVE" && !state.settlementApplied) {
        m_territoryBattleLock[state.territoryId] = state.battleId;
      }
      continue;
    }
    if (key.rfind("territory/", 0) == 0 && key.find("/C", 10) == std::string::npos) {
      const auto territoryId = key.substr(std::string("territory/").size());
      const auto owner = parse_semicolon_field(value, "owner");
      if (!territoryId.empty() && !owner.empty()) {
        m_territoryOwner[territoryId] = owner;
      }
      continue;
    }
    if (key.rfind("player/", 0) == 0 && key.size() > 17 && key.find("/resource", 7) != std::string::npos) {
      const size_t suffix = key.rfind("/resource");
      if (suffix != std::string::npos && suffix > 7) {
        try {
          m_playerResource[key.substr(7, suffix - 7)] = std::stoi(value);
        } catch (...) {
        }
      }
      continue;
    }
    if (key.rfind("governance/", 0) == 0 && key.find('/', 11) == std::string::npos) {
      auto fields = ParseCommandPayload(value);
      GovernanceProposalState state;
      state.proposalId = fields["proposal_id"].empty() ? key.substr(11) : fields["proposal_id"];
      state.proposalType = fields["proposal_type"];
      state.targetLeaderId = fields["target_leader_id"];
      state.proposerId = fields["proposer_id"];
      state.status = fields["status"].empty() ? "OPEN" : fields["status"];
      state.passThreshold = ParseIntOrDefault(fields, "pass_threshold", 0);
      split_csv_set(fields["approve_voters"], &state.approveVoters);
      split_csv_set(fields["reject_voters"], &state.rejectVoters);
      m_governanceProposals[state.proposalId] = state;
      continue;
    }
  }
}

void KvServer::parseFromString(const std::string &str) {
  ResetArchiveStateUnlocked();
  try {
    if (str.rfind(kSnapshotMagic, 0) == 0) {
      SnapshotState state;
      std::stringstream ss(str.substr(std::strlen(kSnapshotMagic)));
      boost::archive::text_iarchive ia(ss);
      ia >> state;
      m_lastRequestId = std::move(state.lastRequestId);
      m_battleContracts = std::move(state.battleContracts);
      m_territoryOwner = std::move(state.territoryOwner);
      m_territoryBattleLock = std::move(state.territoryBattleLock);
      m_playerResource = std::move(state.playerResource);
      m_governanceProposals = std::move(state.governanceProposals);
      m_lastCommandResult = std::move(state.lastCommandResult);
      m_skipList.load_file(state.kvDump);
      if (m_battleContracts.empty() && m_governanceProposals.empty() && m_territoryOwner.empty() && m_playerResource.empty()) {
        RebuildArchiveStateFromKvUnlocked();
      }
      return;
    }

    std::stringstream ss(str);
    boost::archive::text_iarchive ia(ss);
    ia >> *this;
    m_skipList.load_file(m_serializedKVData);
    m_serializedKVData.clear();
    RebuildArchiveStateFromKvUnlocked();
  } catch (...) {
    ResetArchiveStateUnlocked();
    DPrintf("[KvServer::parseFromString-kvserver{%d}] failed to restore snapshot", m_me);
  }
}

// raft会与persist层交互，kvserver层也会，因为kvserver层开始的时候需要恢复kvdb的状态
//  关于快照raft层与persist的交互：保存kvserver传来的snapshot；生成leaderInstallSnapshot RPC的时候也需要读取snapshot；
//  因此snapshot的具体格式是由kvserver层来定的，raft只负责传递这个东西
//  snapShot里面包含kvserver需要维护的persist_lastRequestId 以及kvDB真正保存的数据persist_kvdb
void KvServer::ReadSnapShotToInstall(std::string snapshot) {
  if (snapshot.empty()) {
    // bootstrap without any state?
    return;
  }
  parseFromString(snapshot);

  //    r := bytes.NewBuffer(snapshot)
  //    d := labgob.NewDecoder(r)
  //
  //    var persist_kvdb map[string]string  //理应快照
  //    var persist_lastRequestId map[int64]int //快照这个为了维护线性一致性
  //
  //    if d.Decode(&persist_kvdb) != nil || d.Decode(&persist_lastRequestId) != nil {
  //                DPrintf("KVSERVER %d read persister got a problem!!!!!!!!!!",kv.me)
  //        } else {
  //        kv.kvDB = persist_kvdb
  //        kv.lastRequestId = persist_lastRequestId
  //    }
}

bool KvServer::SendMessageToWaitChan(const Op &op, int raftIndex) {
  std::lock_guard<std::mutex> lg(m_mtx);
  DPrintf(
      "[RaftApplyMessageSendToWaitChan--> raftserver{%d}] , Send Command --> Index:{%d} , ClientId %s, RequestId "
      "%d, Opreation %s, Key :%s, Value :%s",
      m_me, raftIndex, op.ClientId.c_str(), op.RequestId, op.Operation.c_str(), op.Key.c_str(), op.Value.c_str());

  if (waitApplyCh.find(raftIndex) == waitApplyCh.end()) {
    return false;
  }
  waitApplyCh[raftIndex]->Push(op);
  DPrintf(
      "[RaftApplyMessageSendToWaitChan--> raftserver{%d}] , Send Command --> Index:{%d} , ClientId %s, RequestId "
      "%d, Opreation %s, Key :%s, Value :%s",
      m_me, raftIndex, op.ClientId.c_str(), op.RequestId, op.Operation.c_str(), op.Key.c_str(), op.Value.c_str());
  return true;
}

void KvServer::IfNeedToSendSnapShotCommand(int raftIndex, int proportion) {
  if (m_raftNode->GetRaftStateSize() > m_maxRaftState / 10.0) {
    // Send SnapShot Command
    auto snapshot = MakeSnapShot();
    m_raftNode->Snapshot(raftIndex, snapshot);
  }
}

void KvServer::GetSnapShotFromRaft(ApplyMsg message) {
  std::lock_guard<std::mutex> lg(m_mtx);

  if (m_raftNode->CondInstallSnapshot(message.SnapshotTerm, message.SnapshotIndex, message.Snapshot)) {
    ReadSnapShotToInstall(message.Snapshot);
    m_lastSnapShotRaftLogIndex = message.SnapshotIndex;
  }
}

std::string KvServer::MakeSnapShot() {
  std::lock_guard<std::mutex> lg(m_mtx);
  std::string snapshotData = getSnapshotData();
  return snapshotData;
}

void KvServer::PutAppend(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::PutAppendArgs *request,
                         ::raftKVRpcProctoc::PutAppendReply *response, ::google::protobuf::Closure *done) {
  KvServer::PutAppend(request, response);
  done->Run();
}

void KvServer::Get(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::GetArgs *request,
                   ::raftKVRpcProctoc::GetReply *response, ::google::protobuf::Closure *done) {
  KvServer::Get(request, response);
  done->Run();
}

void KvServer::MGet(google::protobuf::RpcController *controller, const ::raftKVRpcProctoc::MGetArgs *request,
                    ::raftKVRpcProctoc::MGetReply *response, ::google::protobuf::Closure *done) {
  (void)controller;
  KvServer::MGet(request, response);
  done->Run();
}

void KvServer::PersistState(const raftKVRpcProctoc::PersistStateArgs *args,
                            raftKVRpcProctoc::PersistStateReply *reply) {
  reply->set_err(OK);
  reply->set_node_id(static_cast<int32_t>(m_me));
  m_raftNode->FlushRaftStateToDisk();
  const int la = m_raftNode->GetLastAppliedIndex();
  reply->set_last_applied_index(la);
  reply->set_raft_state_size(static_cast<int64_t>(m_raftNode->GetRaftStateSize()));
  reply->set_kv_snapshot_attempted(false);
  reply->set_snapshot_bytes_written(0);
  if (args->force_kv_snapshot() && la > 0) {
    reply->set_kv_snapshot_attempted(true);
    std::string snap = MakeSnapShot();
    reply->set_snapshot_bytes_written(static_cast<int64_t>(snap.size()));
    m_raftNode->Snapshot(la, std::move(snap));
  }
}

void KvServer::PersistState(google::protobuf::RpcController *controller,
                            const ::raftKVRpcProctoc::PersistStateArgs *request,
                            ::raftKVRpcProctoc::PersistStateReply *response, ::google::protobuf::Closure *done) {
  KvServer::PersistState(request, response);
  done->Run();
}

void KvServer::ForceElection(const raftKVRpcProctoc::ForceElectionArgs *args,
                             raftKVRpcProctoc::ForceElectionReply *reply) {
  (void)args;
  int term_before = 0;
  bool is_leader = false;
  m_raftNode->GetState(&term_before, &is_leader);
  reply->set_term_before(term_before);
  reply->set_node_id(static_cast<int32_t>(m_me));
  m_raftNode->ForceStartElection();
  int term_after = 0;
  m_raftNode->GetState(&term_after, &is_leader);
  reply->set_term_after(term_after);
  reply->set_is_leader(is_leader);
  reply->set_err(OK);
}

void KvServer::ForceElection(google::protobuf::RpcController *controller,
                             const ::raftKVRpcProctoc::ForceElectionArgs *request,
                             ::raftKVRpcProctoc::ForceElectionReply *response, ::google::protobuf::Closure *done) {
  KvServer::ForceElection(request, response);
  done->Run();
}

KvServer::KvServer(int me, int maxraftstate, std::string nodeInforFileName, short port) : m_skipList(6) {
  std::shared_ptr<Persister> persister = std::make_shared<Persister>(me);

  m_me = me;
  m_maxRaftState = maxraftstate;

  applyChan = std::make_shared<LockQueue<ApplyMsg> >();

  m_raftNode = std::make_shared<Raft>();
  ////////////////clerk层面 kvserver开启rpc接受功能
  //    同时raft与raft节点之间也要开启rpc功能，因此有两个注册
  std::thread t([this, port]() -> void {
    // provider是一个rpc网络服务对象。把UserService对象发布到rpc节点上
    RpcProvider provider;
    provider.NotifyService(this);
    provider.NotifyService(
        this->m_raftNode.get());  // todo：这里获取了原始指针，后面检查一下有没有泄露的问题 或者 shareptr释放的问题
    // 启动一个rpc服务发布节点   Run以后，进程进入阻塞状态，等待远程的rpc调用请求
    provider.Run(m_me, port);
  });
  t.detach();

  ////开启rpc远程调用能力，需要注意必须要保证所有节点都开启rpc接受功能之后才能开启rpc远程调用能力
  ////这里使用睡眠来保证
  std::cout << "raftServer node:" << m_me << " start to sleep to wait all ohter raftnode start!!!!" << std::endl;
  sleep(6);
  std::cout << "raftServer node:" << m_me << " wake up!!!! start to connect other raftnode" << std::endl;
  //获取所有raft节点ip、port ，并进行连接  ,要排除自己
  MprpcConfig config;
  config.LoadConfigFile(nodeInforFileName.c_str());
  std::vector<std::pair<std::string, short> > ipPortVt;
  for (int i = 0; i < INT_MAX - 1; ++i) {
    std::string node = "node" + std::to_string(i);

    std::string nodeIp = config.Load(node + "ip");
    std::string nodePortStr = config.Load(node + "port");
    if (nodeIp.empty()) {
      break;
    }
    ipPortVt.emplace_back(nodeIp, atoi(nodePortStr.c_str()));  //沒有atos方法，可以考慮自己实现
  }
  std::vector<std::shared_ptr<RaftRpcUtil> > servers;
  //进行连接
  for (int i = 0; i < ipPortVt.size(); ++i) {
    if (i == m_me) {
      servers.push_back(nullptr);
      continue;
    }
    std::string otherNodeIp = ipPortVt[i].first;
    short otherNodePort = ipPortVt[i].second;
    auto *rpc = new RaftRpcUtil(otherNodeIp, otherNodePort);
    servers.push_back(std::shared_ptr<RaftRpcUtil>(rpc));

    std::cout << "node" << m_me << " 连接node" << i << "success!" << std::endl;
  }
  sleep(ipPortVt.size() - me);  //等待所有节点相互连接成功，再启动raft
  m_raftNode->init(servers, m_me, persister, applyChan);
  // kv的server直接与raft通信，但kv不直接与raft通信，所以需要把ApplyMsg的chan传递下去用于通信，两者的persist也是共用的

  //////////////////////////////////

  // You may need initialization code here.
  // m_kvDB; //kvdb初始化
  m_skipList;
  waitApplyCh;
  m_lastRequestId;
  m_lastSnapShotRaftLogIndex = 0;  // todo:感覺這個函數沒什麼用，不如直接調用raft節點中的snapshot值？？？
  auto snapshot = persister->ReadSnapshot();
  if (snapshot.empty()) {
    static const char* kBundledWorldSnapshot[] = {"config/world_init_snapshot.txt", "../config/world_init_snapshot.txt"};
    for (const char* path : kBundledWorldSnapshot) {
      std::ifstream ifs(path, std::ios::binary);
      if (!ifs) continue;
      std::ostringstream ss;
      ss << ifs.rdbuf();
      snapshot = ss.str();
      if (!snapshot.empty()) {
        std::cout << "[KvServer node " << m_me << "] 从仓库初始化快照加载 KV: " << path << " (" << snapshot.size()
                  << " 字节)\n";
        break;
      }
    }
  }
  if (!snapshot.empty()) {
    ReadSnapShotToInstall(snapshot);
  }
  std::thread t2(&KvServer::ReadRaftApplyCommandLoop, this);  //马上向其他节点宣告自己就是leader
  t2.join();  //由於ReadRaftApplyCommandLoop一直不會結束，达到一直卡在这的目的
}
