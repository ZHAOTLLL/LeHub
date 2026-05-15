// HTTP桥客户端：封装HTTP到RPC的转换，处理HTTP请求并调用Raft集群服务
// 主要方法：HandleGetRequest、HandlePutRequest、HandleMGetRequest等
#include "bridge_client.hpp"

#include <climits>
#include <fstream>
#include <map>
#include <sstream>
#include <vector>
#include <algorithm>
#include <unistd.h>

#include "kvServerRPC.pb.h"
#include "mini_http.hpp"
#include "mprpcconfig.h"
#include "util.h"

void LoadServers(BridgeState& st, const std::string& configFileName) {
  st.servers.clear();
  st.config_path = configFileName;
  MprpcConfig config;
  config.LoadConfigFile(configFileName.c_str());
  for (int i = 0; i < INT_MAX - 1; ++i) {
    std::string node = "node" + std::to_string(i);
    std::string nodeIp = config.Load(node + "ip");
    std::string nodePortStr = config.Load(node + "port");
    if (nodeIp.empty()) {
      break;
    }
    short port = static_cast<short>(atoi(nodePortStr.c_str()));
    auto* rpc = new raftServerRpcUtil(nodeIp, port);
    st.servers.push_back(std::shared_ptr<raftServerRpcUtil>(rpc));
  }
}

std::string base64_encode(const std::string& in) {
  static const char* tbl = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  std::string out;
  int val = 0;
  int valb = -6;
  for (unsigned char c : in) {
    val = (val << 8) + c;
    valb += 8;
    while (valb >= 0) {
      out.push_back(tbl[(val >> valb) & 0x3F]);
      valb -= 6;
    }
  }
  if (valb > -6) out.push_back(tbl[((val << 8) >> (valb + 8)) & 0x3F]);
  while (out.size() % 4) out.push_back('=');
  return out;
}

std::string read_file_all(const std::string& path) {
  std::ifstream ifs(path, std::ios::binary);
  if (!ifs) return "";
  std::ostringstream ss;
  ss << ifs.rdbuf();
  return ss.str();
}

std::string json_nodes_from_config(const std::string& path) {
  std::ifstream f(path);
  if (!f) return "[]";
  std::map<std::string, std::string> kv;
  std::string line;
  while (std::getline(f, line)) {
    line = mini_http::trim(line);
    if (line.empty()) continue;
    size_t eq = line.find('=');
    if (eq == std::string::npos) continue;
    kv[line.substr(0, eq)] = line.substr(eq + 1);
  }
  std::ostringstream arr;
  arr << "[";
  bool first = true;
  for (int i = 0;; ++i) {
    std::string nip = kv["node" + std::to_string(i) + "ip"];
    std::string nport = kv["node" + std::to_string(i) + "port"];
    if (nip.empty()) break;
    if (!first) arr << ",";
    first = false;
    arr << "{\"index\":" << i << ",\"ip\":\"" << mini_http::json_escape(nip) << "\",\"port\":" << atoi(nport.c_str())
        << "}";
  }
  arr << "]";
  return arr.str();
}

bool do_put_append(BridgeState& st, const std::string& key, const std::string& value, const std::string& op,
                   const std::string& client_id, int request_id, std::string& err_out) {
  if (st.servers.empty()) {
    err_out = "NoRaftNodes";
    return false;
  }
  const int n = static_cast<int>(st.servers.size());
  const int max_rounds = std::max(800, n * 120);
  int server = st.recent_leader;
  int wrong_in_row = 0;
  for (int round = 0; round < max_rounds; ++round) {
    raftKVRpcProctoc::PutAppendArgs args;
    args.set_key(key);
    args.set_value(value);
    args.set_op(op);
    args.set_clientid(client_id);
    args.set_requestid(request_id);
    raftKVRpcProctoc::PutAppendReply reply;
    bool ok = st.servers[server]->PutAppend(&args, &reply);
    if (!ok || reply.err() == ErrWrongLeader) {
      server = (server + 1) % n;
      wrong_in_row++;
      if (wrong_in_row >= n) {
        wrong_in_row = 0;
        usleep(50 * 1000);
      }
      continue;
    }
    err_out = reply.err();
    if (reply.err() == OK) {
      st.recent_leader = server;
      return true;
    }
    return false;
  }
  err_out = ErrWrongLeader;
  return false;
}

bool do_get(BridgeState& st, const std::string& key, const std::string& client_id, int request_id, std::string& err_out,
            std::string& value_out) {
  if (st.servers.empty()) {
    err_out = "NoRaftNodes";
    return false;
  }
  const int n = static_cast<int>(st.servers.size());
  const int max_rounds = std::max(800, n * 120);
  int server = st.recent_leader;
  int wrong_in_row = 0;
  for (int round = 0; round < max_rounds; ++round) {
    raftKVRpcProctoc::GetArgs args;
    args.set_key(key);
    args.set_clientid(client_id);
    args.set_requestid(request_id);
    raftKVRpcProctoc::GetReply reply;
    bool ok = st.servers[server]->Get(&args, &reply);
    if (!ok || reply.err() == ErrWrongLeader) {
      server = (server + 1) % n;
      wrong_in_row++;
      if (wrong_in_row >= n) {
        wrong_in_row = 0;
        usleep(50 * 1000);
      }
      continue;
    }
    err_out = reply.err();
    value_out = reply.value();
    if (reply.err() == OK || reply.err() == ErrNoKey) {
      st.recent_leader = server;
      return true;
    }
    return false;
  }
  err_out = ErrWrongLeader;
  return false;
}

bool do_mget(BridgeState& st, const std::vector<std::string>& keys, const std::string& client_id, int request_id,
             raftKVRpcProctoc::MGetReply& reply_out) {
  if (st.servers.empty()) {
    reply_out.clear_items();
    reply_out.set_err("NoRaftNodes");
    return false;
  }
  const int n = static_cast<int>(st.servers.size());
  const int max_rounds = std::max(800, n * 120);
  int server = st.recent_leader;
  int wrong_in_row = 0;
  for (int round = 0; round < max_rounds; ++round) {
    raftKVRpcProctoc::MGetArgs args;
    for (const auto& k : keys) {
      args.add_keys(k);
    }
    args.set_clientid(client_id);
    args.set_requestid(request_id);
    reply_out.Clear();
    bool ok = st.servers[server]->MGet(&args, &reply_out);
    if (!ok || reply_out.err() == ErrWrongLeader) {
      server = (server + 1) % n;
      wrong_in_row++;
      if (wrong_in_row >= n) {
        wrong_in_row = 0;
        usleep(50 * 1000);
      }
      continue;
    }
    if (reply_out.err() == ErrInvalidPayload) {
      return true;
    }
    if (reply_out.err() == OK) {
      st.recent_leader = server;
      return true;
    }
    return false;
  }
  reply_out.clear_items();
  reply_out.set_err(ErrWrongLeader);
  return false;
}

std::string json_cluster_status(BridgeState& st) {
  using mini_http::json_escape;
  const int n = static_cast<int>(st.servers.size());
  std::vector<int> order;
  order.reserve(static_cast<size_t>(n));
  for (int i = 0; i < n; ++i) {
    if (i != st.recent_leader) order.push_back(i);
  }
  if (st.recent_leader >= 0 && st.recent_leader < n) {
    order.push_back(st.recent_leader);
  }

  std::ostringstream js;
  js << "{\"nodes\":[";
  const int probe_rid = (++st.request_seq) * 1000 + 4242;

  for (size_t u = 0; u < order.size(); ++u) {
    const int i = order[u];
    if (u) js << ",";
    raftKVRpcProctoc::GetArgs args;
    args.set_key("__cluster_probe__");
    args.set_clientid("cluster_status_probe");
    args.set_requestid(probe_rid + i);
    raftKVRpcProctoc::GetReply reply;
    bool ok = st.servers[i]->Get(&args, &reply);
    std::string err = ok ? reply.err() : std::string("RpcFail");
    const char* role = "unknown";
    if (!ok) {
      role = "unreachable";
    } else if (err == ErrWrongLeader) {
      role = "follower";
    } else if (err == OK || err == ErrNoKey) {
      role = "leader";
      st.recent_leader = i;
    }
    js << "{\"index\":" << i << ",\"rpc_ok\":" << (ok ? "true" : "false") << ",\"err\":\"" << json_escape(err)
       << "\",\"role\":\"" << role << "\"}";
  }
  js << "],\"recent_leader_hint\":" << st.recent_leader << "}";
  return js.str();
}

std::string json_persist_all(BridgeState& st, bool force_kv_snapshot) {
  using mini_http::json_escape;
  const int n = static_cast<int>(st.servers.size());
  std::ostringstream js;
  js << "{\"force_kv_snapshot\":" << (force_kv_snapshot ? "true" : "false") << ",\"results\":[";
  for (int i = 0; i < n; ++i) {
    if (i) js << ",";
    raftKVRpcProctoc::PersistStateArgs args;
    args.set_force_kv_snapshot(force_kv_snapshot);
    raftKVRpcProctoc::PersistStateReply reply;
    bool ok = st.servers[i]->PersistState(&args, &reply);
    js << "{\"index\":" << i << ",\"rpc_ok\":" << (ok ? "true" : "false");
    if (ok) {
      js << ",\"err\":\"" << json_escape(reply.err()) << "\""
         << ",\"last_applied_index\":" << reply.last_applied_index() << ",\"raft_state_size\":" << reply.raft_state_size()
         << ",\"snapshot_bytes_written\":" << reply.snapshot_bytes_written()
         << ",\"kv_snapshot_attempted\":" << (reply.kv_snapshot_attempted() ? "true" : "false");
    } else {
      js << ",\"err\":\"RpcFail\"";
    }
    js << "}";
  }
  js << "]}";
  return js.str();
}

std::string json_force_election(BridgeState& st, int index) {
  using mini_http::json_escape;
  raftKVRpcProctoc::ForceElectionArgs args;
  raftKVRpcProctoc::ForceElectionReply reply;
  bool ok = st.servers[static_cast<size_t>(index)]->ForceElection(&args, &reply);
  std::ostringstream js;
  js << "{\"ok\":" << (ok ? "true" : "false") << ",\"index\":" << index;
  if (ok) {
    js << ",\"err\":\"" << json_escape(reply.err()) << "\""
       << ",\"node_id\":" << reply.node_id() << ",\"term_before\":" << reply.term_before()
       << ",\"term_after\":" << reply.term_after() << ",\"is_leader\":" << (reply.is_leader() ? "true" : "false");
  } else {
    js << ",\"err\":\"RpcFail\"";
  }
  js << "}";
  return js.str();
}
