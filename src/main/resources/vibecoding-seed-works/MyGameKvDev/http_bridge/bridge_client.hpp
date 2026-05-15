#pragma once

#include <string>
#include <vector>

#include "bridge_state.hpp"
#include "kvServerRPC.pb.h"

void LoadServers(BridgeState& st, const std::string& configFileName);

std::string read_file_all(const std::string& path);
std::string base64_encode(const std::string& in);
std::string json_nodes_from_config(const std::string& path);

bool do_put_append(BridgeState& st, const std::string& key, const std::string& value, const std::string& op,
                   const std::string& client_id, int request_id, std::string& err_out);

bool do_get(BridgeState& st, const std::string& key, const std::string& client_id, int request_id,
              std::string& err_out, std::string& value_out);

bool do_mget(BridgeState& st, const std::vector<std::string>& keys, const std::string& client_id, int request_id,
              raftKVRpcProctoc::MGetReply& reply_out);

std::string json_cluster_status(BridgeState& st);
std::string json_persist_all(BridgeState& st, bool force_kv_snapshot);
std::string json_force_election(BridgeState& st, int index);
