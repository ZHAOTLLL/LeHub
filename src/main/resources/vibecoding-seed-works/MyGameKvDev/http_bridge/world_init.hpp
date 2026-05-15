#pragma once

#include <string>

#include "bridge_state.hpp"

bool run_world_init(BridgeState& st, const std::string& pool_path_in, unsigned seed, bool force,
                    std::string& json_out, std::string& err_out);
