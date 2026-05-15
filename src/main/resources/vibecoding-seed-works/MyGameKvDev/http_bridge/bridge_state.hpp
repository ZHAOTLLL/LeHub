#pragma once

#include <memory>
#include <string>
#include <vector>

#include "raftServerRpcUtil.h"

struct BridgeState {
  std::vector<std::shared_ptr<raftServerRpcUtil>> servers;
  int recent_leader = 0;
  int request_seq = 1;
  std::string config_path;
};
