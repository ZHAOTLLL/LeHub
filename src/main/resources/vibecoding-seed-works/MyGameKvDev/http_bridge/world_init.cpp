// 沙盘世界初始化：初始化大战场档案账本的领土、资源和治理数据
// 主要方法：InitWorld、CreateTerritories、InitResources等
#include "world_init.hpp"

#include <chrono>
#include <fstream>
#include <iostream>
#include <random>
#include <sstream>
#include <vector>

#include "bridge_client.hpp"
#include "mini_http.hpp"
#include "util.h"

namespace {

constexpr int kLordsPerShard = 5;
constexpr int kCityGrid = 6;
constexpr long long kInitialSilver = 50000000LL;

struct PoolEntry {
  std::string name;
  std::string bio;
};

bool read_json_quoted_string(const std::string& line, size_t start, std::string& out) {
  out.clear();
  size_t pos = start;
  while (pos < line.size() && line[pos] != '"') ++pos;
  if (pos >= line.size() || line[pos] != '"') return false;
  ++pos;
  while (pos < line.size()) {
    if (line[pos] == '\\' && pos + 1 < line.size()) {
      char n = line[pos + 1];
      if (n == '"')
        out += '"';
      else if (n == '\\')
        out += '\\';
      else if (n == 'n')
        out += '\n';
      else if (n == 't')
        out += '\t';
      else if (n == 'r')
        out += '\r';
      else
        out += n;
      pos += 2;
      continue;
    }
    if (line[pos] == '"') return true;
    out += line[pos++];
  }
  return false;
}

bool extract_json_string_field(const std::string& line, const std::string& key, std::string& out) {
  std::string needle = "\"" + key + "\"";
  size_t p = line.find(needle);
  if (p == std::string::npos) return false;
  p = line.find(':', p + needle.size());
  if (p == std::string::npos) return false;
  ++p;
  while (p < line.size() && (line[p] == ' ' || line[p] == '\t')) ++p;
  return read_json_quoted_string(line, p, out);
}

std::string sanitize_semicolon(const std::string& s) {
  std::string o;
  for (size_t i = 0; i < s.size(); ++i) {
    if (s[i] == ';')
      o += "\xEF\xBC\x9B";
    else
      o += s[i];
  }
  return o;
}

std::string make_lord_id(int shard, int slot) {
  std::ostringstream o;
  o << 'L' << shard << slot;
  return o.str();
}

std::string region_id_for_lord(const std::string& lord_id) { return "R-" + lord_id; }

bool load_lord_pool_jsonl(const std::string& path, std::vector<PoolEntry>& out, std::string& err) {
  out.clear();
  std::ifstream ifs(path, std::ios::binary);
  if (!ifs) {
    err = "cannot_open_pool:" + path;
    return false;
  }
  std::string line;
  while (std::getline(ifs, line)) {
    line = mini_http::trim(line);
    if (line.empty() || line[0] == '#') continue;
    PoolEntry e;
    if (!extract_json_string_field(line, "name", e.name) || !extract_json_string_field(line, "bio", e.bio)) {
      err = "bad_jsonl_line";
      return false;
    }
    out.push_back(std::move(e));
  }
  if (out.empty()) {
    err = "empty_pool";
    return false;
  }
  return true;
}

std::string resolve_pool_path(const std::string& p) {
  if (!read_file_all(p).empty()) return p;
  std::string alt = "../" + p;
  if (!read_file_all(alt).empty()) return alt;
  return p;
}

}  // namespace

static void log_init(const std::string& msg) {
  std::cerr << "[world_init] " << msg << std::endl << std::flush;
}

bool run_world_init(BridgeState& st, const std::string& pool_path_in, unsigned seed, bool force,
                    std::string& json_out, std::string& err_out) {
  using mini_http::json_escape;
  json_out.clear();
  err_out.clear();
  if (st.servers.empty()) {
    err_out = "NoRaftNodes";
    log_init("失败: 无 Raft 节点");
    return false;
  }
  std::string resolved = resolve_pool_path(pool_path_in);
  log_init("1/5 解析名人池路径: " + resolved);
  std::vector<PoolEntry> pool;
  if (!load_lord_pool_jsonl(resolved, pool, err_out)) {
    log_init("失败: 无法加载名人池 — " + err_out);
    return false;
  }
  log_init("2/5 已加载 " + std::to_string(pool.size()) + " 条名人记录");

  std::string ge, gv;
  log_init("3/5 查询 meta/world_version（判断是否已初始化）…");
  if (!do_get(st, "meta/world_version", "world_init_check", 4241000, ge, gv)) {
    err_out = "GetFailed";
    log_init("失败: Get meta/world_version 未成功（可能尚未选出 Leader，请稍后重试）");
    return false;
  }
  if (ge != OK && ge != ErrNoKey) {
    err_out = ge;
    log_init("失败: 查询版本异常 err=" + ge);
    return false;
  }
  const bool version_exists = (ge == OK && !gv.empty());
  if (version_exists && !force) {
    json_out = std::string("{\"ok\":true,\"skipped\":true,\"force\":false,\"reason\":\"already_initialized\",\"version\":\"")
               + json_escape(gv) + "\"}";
    log_init("已存在 world_version=" + gv + "，跳过写入（若需覆盖请使用 force=1）");
    return true;
  }
  if (force && version_exists) {
    log_init("强制初始化: 将覆盖已有 world_version=" + gv + " 并重新写入全图数据");
  }

  const int num_shards = static_cast<int>(st.servers.size());
  const int lords_total = num_shards * kLordsPerShard;
  const int puts_per_lord = 2 + 1 + kCityGrid * kCityGrid;
  const int puts_meta = 3;
  const int puts_total_est = lords_total * puts_per_lord + puts_meta;
  std::mt19937 rng(seed);
  std::shuffle(pool.begin(), pool.end(), rng);

  std::vector<PoolEntry> picked;
  picked.reserve(static_cast<size_t>(lords_total));
  for (int i = 0; i < lords_total; ++i) {
    picked.push_back(pool[static_cast<size_t>(i % static_cast<int>(pool.size()))]);
  }

  log_init("4/5 开始写入账本: 节点数=" + std::to_string(num_shards) + ", 领主数=" + std::to_string(lords_total) +
           ", 预计约 " + std::to_string(puts_total_est) + " 次 Put（每名领主含 profile/resource/大区/36 城）");

  const auto now_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                          std::chrono::system_clock::now().time_since_epoch())
                          .count();
  const std::string client_id = "world_init_" + std::to_string(seed) + "_" + std::to_string(now_ms);
  int rid = 8800001;
  auto put = [&](const std::string& key, const std::string& val) -> bool {
    std::string pe;
    if (!do_put_append(st, key, val, ArchiveCommand::kPut, client_id, rid++, pe)) {
      err_out = pe.empty() ? "PutAppendFail" : pe;
      log_init("失败: RPC Put 未成功 — " + err_out);
      return false;
    }
    if (pe != OK) {
      err_out = pe;
      log_init("失败: Raft 返回 err=" + pe);
      return false;
    }
    return true;
  };

  std::ostringstream lords_json;
  lords_json << "[";
  bool first = true;
  int put_count = 0;
  int lord_index = 0;

  for (int shard = 0; shard < num_shards; ++shard) {
    for (int slot = 0; slot < kLordsPerShard; ++slot) {
      ++lord_index;
      const std::string lid = make_lord_id(shard, slot);
      const std::string region_str = region_id_for_lord(lid);
      const PoolEntry& pe = picked[static_cast<size_t>(shard * kLordsPerShard + slot)];

      log_init("  领主 " + std::to_string(lord_index) + "/" + std::to_string(lords_total) + ": " + lid + " (" + pe.name +
               ") shard=" + std::to_string(shard) + " slot=" + std::to_string(slot) + " — 写入 profile/resource/大区…");

      if (!first) lords_json << ",";
      first = false;
      lords_json << "{\"id\":\"" << json_escape(lid) << "\",\"name\":\"" << json_escape(pe.name) << "\",\"bio\":\""
                 << json_escape(pe.bio) << "\",\"shard\":" << shard << ",\"slot\":" << slot << ",\"region\":\""
                 << json_escape(region_str) << "\"}";

      const std::string prof =
          "name=" + sanitize_semicolon(pe.name) + ";bio=" + sanitize_semicolon(pe.bio) + ";shard=" +
          std::to_string(shard) + ";slot=" + std::to_string(slot) + ";region=" + region_str;
      if (!put("player/" + lid + "/profile", prof)) return false;
      ++put_count;
      if (!put("player/" + lid + "/resource", std::to_string(kInitialSilver))) return false;
      ++put_count;

      const std::string reg_val =
          "owner=" + lid + ";kind=region;cells=36;grid=" + std::to_string(kCityGrid) + ";region_id=" + region_str;
      if (!put("territory/" + region_str, reg_val)) return false;
      ++put_count;

      int city_done = 0;
      for (int r = 0; r < kCityGrid; ++r) {
        for (int c = 0; c < kCityGrid; ++c) {
          const std::string cell_key = "territory/" + region_str + "/C" + std::to_string(r) + "_" + std::to_string(c);
          const std::string cell_val =
              "owner=" + lid + ";lord=" + lid + ";r=" + std::to_string(r) + ";c=" + std::to_string(c);
          if (!put(cell_key, cell_val)) return false;
          ++put_count;
          ++city_done;
          // 每 3 城打一行，避免 12～24 之间长时间无输出被误认为卡死（Raft 持久化随日志变长会变慢）
          if (city_done % 3 == 0 || city_done == 36) {
            log_init("    …城池 " + std::to_string(city_done) + "/36 已提交，累计 Put " + std::to_string(put_count) +
                     "/" + std::to_string(puts_total_est));
          }
        }
      }
      log_init("  领主 " + lid + " 完成，累计 Put " + std::to_string(put_count) + "/" + std::to_string(puts_total_est));
    }
  }

  log_init("5/5 写入 meta（world_spec / lords_json / world_version）…");
  const std::string spec = "nodes=" + std::to_string(num_shards) + ";lords_per_node=" + std::to_string(kLordsPerShard) +
                           ";lords_total=" + std::to_string(lords_total) + ";grid=" + std::to_string(kCityGrid) +
                           ";silver_per_lord=" + std::to_string(kInitialSilver) +
                           ";naming=territory/<region> 与 territory/<region>/Cr_c，region=R-<lordId>";
  if (!put("meta/world_spec", spec)) return false;
  ++put_count;

  std::string lords_blob;
  lords_json << "]";
  lords_blob = lords_json.str();
  if (!put("meta/lords_json", lords_blob)) return false;
  ++put_count;

  if (!put("meta/world_version", "1")) return false;
  ++put_count;

  log_init("完成: 共 " + std::to_string(put_count) + " 次 Put，meta/world_version=1");

  std::ostringstream ok;
  ok << "{\"ok\":true,\"skipped\":false,\"force\":" << (force ? "true" : "false") << ",\"seed\":" << seed
     << ",\"nodes\":" << num_shards << ",\"lords\":" << lords_total << ",\"puts\":" << put_count
     << ",\"pool_file\":\"" << json_escape(resolved) << "\"}";
  json_out = ok.str();
  return true;
}
