// HTTP桥主程序：启动HTTP服务器，将HTTP请求转换为RPC调用，提供HTTP到Raft的桥接
// 主要功能：处理GET/POST请求、调用Raft KV服务、返回JSON响应

#include <climits>
#include <cstdlib>
#include <ctime>
#include <fstream>
#include <iostream>
#include <iterator>
#include <sstream>
#include <string>
#include <vector>
#include <unistd.h>

#include "bridge_client.hpp"
#include "mini_http.hpp"
#include "util.h"
#include "world_init.hpp"

namespace {

bool parse_bool_param(const std::string& v) {
  return v == "1" || v == "true" || v == "yes" || v == "on";
}

bool read_json_string_token(const std::string& text, size_t* pos, std::string* out) {
  if (!pos || !out || *pos >= text.size() || text[*pos] != '"') {
    return false;
  }
  ++(*pos);
  out->clear();
  while (*pos < text.size()) {
    char ch = text[*pos];
    if (ch == '"') {
      ++(*pos);
      return true;
    }
    if (ch == '\\') {
      ++(*pos);
      if (*pos >= text.size()) return false;
      char esc = text[*pos];
      switch (esc) {
        case '"':
        case '\\':
        case '/':
          out->push_back(esc);
          break;
        case 'b':
          out->push_back('\b');
          break;
        case 'f':
          out->push_back('\f');
          break;
        case 'n':
          out->push_back('\n');
          break;
        case 'r':
          out->push_back('\r');
          break;
        case 't':
          out->push_back('\t');
          break;
        default:
          return false;
      }
      ++(*pos);
      continue;
    }
    out->push_back(ch);
    ++(*pos);
  }
  return false;
}

std::string frontend_static_dir(const std::string& static_page) {
  size_t slash = static_page.find_last_of('/');
  return slash == std::string::npos ? std::string(".") : static_page.substr(0, slash);
}

std::string read_frontend_file_near_static_page(const std::string& static_page, const std::string& relative_path) {
  std::string dir = frontend_static_dir(static_page);
  std::string content = read_file_all(dir + "/" + relative_path);
  if (content.empty() && static_page == "frontend/bridge_test.html") {
    content = read_file_all("../frontend/" + relative_path);
  }
  return content;
}

std::string guess_mime_type(const std::string& path) {
  if (path.size() >= 5 && path.substr(path.size() - 5) == ".json") return "application/json; charset=utf-8";
  if (path.size() >= 4 && path.substr(path.size() - 4) == ".css") return "text/css; charset=utf-8";
  if (path.size() >= 3 && path.substr(path.size() - 3) == ".js") return "application/javascript; charset=utf-8";
  if (path.size() >= 4 && path.substr(path.size() - 4) == ".svg") return "image/svg+xml";
  if (path.size() >= 5 && path.substr(path.size() - 5) == ".html") return "text/html; charset=utf-8";
  return "text/plain; charset=utf-8";
}

bool serve_frontend_asset(int fd, const std::string& static_page, const std::string& request_path) {
  using mini_http::send_response;
  if (request_path.empty() || request_path[0] != '/' || request_path.find("..") != std::string::npos) {
    return false;
  }
  const std::string relative = request_path.substr(1);
  const std::string body = read_frontend_file_near_static_page(static_page, relative);
  if (body.empty()) {
    send_response(fd, 404, "Not Found", "text/plain; charset=utf-8", request_path + " not found", true);
    return true;
  }
  send_response(fd, 200, "OK", guess_mime_type(relative), body, true);
  return true;
}

bool copy_snapshot_to_bundled_world_file(std::string& err_out, size_t* out_bytes) {
  std::ifstream in("snapshotPersist0.txt", std::ios::binary);
  if (!in) {
    err_out = "cannot_read_snapshotPersist0.txt";
    return false;
  }
  std::string data((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
  if (data.empty()) {
    err_out = "snapshotPersist0.txt_is_empty";
    return false;
  }
  std::ofstream out("config/world_init_snapshot.txt", std::ios::binary);
  if (!out) {
    err_out = "cannot_write_config/world_init_snapshot.txt";
    return false;
  }
  out.write(data.data(), static_cast<std::streamsize>(data.size()));
  if (out_bytes) *out_bytes = data.size();
  return true;
}

void append_bundled_snapshot_fields(std::string& jout, BridgeState& st) {
  using mini_http::json_escape;
  std::string persist_json = json_persist_all(st, true);
  std::string cerr;
  size_t nbytes = 0;
  bool copied = copy_snapshot_to_bundled_world_file(cerr, &nbytes);
  if (jout.empty() || jout.back() != '}') return;
  jout.pop_back();
  jout += ",\"bundled_snapshot_updated\":" + std::string(copied ? "true" : "false");
  if (copied) {
    jout += ",\"bundled_snapshot_bytes\":" + std::to_string(nbytes);
  } else {
    jout += ",\"bundled_snapshot_error\":\"" + json_escape(cerr) + "\"";
  }
  jout += ",\"persist_state\":" + persist_json + "}";
}

/** POST /api/mget 请求体：application/json 的字符串数组，或每行一个 key 的纯文本。 */
std::vector<std::string> parse_mget_keys(const std::string& body) {
  using mini_http::trim;
  std::vector<std::string> out;
  std::string s = trim(body);
  if (s.empty()) return out;
  if (s.size() >= 2 && s.front() == '[' && s.back() == ']') {
    size_t pos = 1;
    while (pos + 1 < s.size()) {
      while (pos + 1 < s.size() &&
             (s[pos] == ' ' || s[pos] == '\n' || s[pos] == '\r' || s[pos] == '\t' || s[pos] == ',')) {
        ++pos;
      }
      if (pos + 1 >= s.size() || s[pos] == ']') break;
      std::string item;
      if (!read_json_string_token(s, &pos, &item)) {
        out.clear();
        return out;
      }
      out.push_back(std::move(item));
    }
    return out;
  }
  std::istringstream iss(body);
  std::string line;
  while (std::getline(iss, line)) {
    line = trim(line);
    if (!line.empty()) out.push_back(line);
  }
  return out;
}

}  // namespace

int main(int argc, char** argv) {
  std::string config = "test.conf";
  uint16_t port = 8765;
  std::string static_page = "frontend/bridge_test.html";
  std::string pool_path = "config/lord_name_pool.jsonl";
  bool auto_init_world = false;

  int opt;
  while ((opt = getopt(argc, argv, "c:p:s:w:ih")) != -1) {
    switch (opt) {
      case 'c':
        config = optarg;
        break;
      case 'p':
        port = static_cast<uint16_t>(atoi(optarg));
        break;
      case 's':
        static_page = optarg;
        break;
      case 'w':
        pool_path = optarg;
        break;
      case 'i':
        auto_init_world = true;
        break;
      case 'h':
      default:
        std::cout << "用法: " << argv[0]
                  << " [-c test.conf] [-p 8765] [-s frontend/bridge_test.html] [-w config/lord_name_pool.jsonl] [-i]\n"
                  << "  -i  启动后阻塞尝试初始化沙盘世界（需 Raft 已就绪；已存在 meta/world_version 则跳过）\n"
                  << "  -w  名人池 JSON Lines 路径（默认 config/lord_name_pool.jsonl）\n"
                  << "  API: GET|POST /api/init_world?seed=&force=1&update_bundled_snapshot=1\n"
                  << "      POST /api/mget?client_id=…  body: JSON 字符串数组或每行一个 key（批量 Get）\n"
                  << "      force=1 时即使已有 meta/world_version 也重新写入；update_bundled_snapshot=1 时在成功后\n"
                  << "      对各节点 persist_state(force_kv) 并将 snapshotPersist0.txt 拷入 config/world_init_snapshot.txt\n"
                  << "  GET /api/force_election?index=0\n";
        return opt == 'h' ? 0 : 1;
    }
  }

  BridgeState st;
  LoadServers(st, config);
  if (st.servers.empty()) {
    std::cerr << "未加载任何 Raft 节点（请检查 -c 配置文件是否存在且含 node0ip 等）。\n";
  } else {
    std::cout << "已连接 " << st.servers.size() << " 个 Raft 节点，HTTP 监听端口 " << port << std::endl;
  }

  if (auto_init_world && !st.servers.empty()) {
    std::cout << "等待 Raft 并就绪后初始化世界（-i）…\n";
    for (int attempt = 0; attempt < 90; ++attempt) {
      std::string ge, gv;
      if (!do_get(st, "meta/world_version", "world_init_probe", 4242000 + attempt, ge, gv)) {
        sleep(1);
        continue;
      }
      if (ge == OK && !gv.empty()) {
        std::cout << "世界已存在 meta/world_version，跳过初始化。\n";
        break;
      }
      if (ge == ErrNoKey) {
        std::string jout, err;
        unsigned seed = static_cast<unsigned>(std::time(nullptr));
        if (run_world_init(st, pool_path, seed, false, jout, err)) {
          std::cout << jout << std::endl;
        } else {
          std::cerr << "世界初始化失败: " << err << "（可稍后使用 GET /api/init_world 重试）\n";
        }
        break;
      }
      sleep(1);
    }
  }

  auto handler = [&](int fd, const mini_http::Request& req) {
    using mini_http::json_escape;
    using mini_http::parse_form_urlencoded;
    using mini_http::parse_query;
    using mini_http::send_response;

    if (req.method == "OPTIONS") {
      send_response(fd, 204, "No Content", "text/plain", "", true);
      return;
    }

    if (req.path == "/api/nodes") {
      std::string body = "{\"config_path\":\"" + json_escape(st.config_path) + "\",\"nodes\":" +
                         json_nodes_from_config(st.config_path) + "}";
      send_response(fd, 200, "OK", "application/json; charset=utf-8", body, true);
      return;
    }

    if (req.path == "/api/cluster_status" && req.method == "GET") {
      if (st.servers.empty()) {
        send_response(fd, 200, "OK", "application/json; charset=utf-8", "{\"nodes\":[],\"recent_leader_hint\":-1}",
                      true);
      } else {
        send_response(fd, 200, "OK", "application/json; charset=utf-8", json_cluster_status(st), true);
      }
      return;
    }

    if (req.path == "/api/persist_state" && req.method == "GET") {
      auto q = parse_query(req.query_string);
      bool force_kv = q.count("force_kv_snapshot") && (q["force_kv_snapshot"] == "1" || q["force_kv_snapshot"] == "true");
      if (st.servers.empty()) {
        send_response(fd, 200, "OK", "application/json; charset=utf-8", "{\"results\":[]}", true);
      } else {
        send_response(fd, 200, "OK", "application/json; charset=utf-8", json_persist_all(st, force_kv), true);
      }
      return;
    }

    if (req.path == "/api/force_election" && req.method == "GET") {
      auto q = parse_query(req.query_string);
      if (!q.count("index")) {
        send_response(fd, 400, "Bad Request", "text/plain; charset=utf-8", "missing index", true);
        return;
      }
      int idx = atoi(q["index"].c_str());
      if (st.servers.empty() || idx < 0 || idx >= static_cast<int>(st.servers.size())) {
        send_response(fd, 400, "Bad Request", "text/plain; charset=utf-8", "invalid index", true);
        return;
      }
      send_response(fd, 200, "OK", "application/json; charset=utf-8", json_force_election(st, idx), true);
      return;
    }

    if (req.path == "/health") {
      send_response(fd, 200, "OK", "application/json; charset=utf-8", "{\"ok\":true}", true);
      return;
    }

    if (req.path == "/api/init_world" && (req.method == "GET" || req.method == "POST")) {
      unsigned seed = static_cast<unsigned>(std::time(nullptr));
      bool force = false;
      bool update_bundled = false;
      if (req.method == "GET" && !req.query_string.empty()) {
        auto q = parse_query(req.query_string);
        if (q.count("seed")) seed = static_cast<unsigned>(atoi(q["seed"].c_str()));
        if (q.count("force")) force = parse_bool_param(q["force"]);
        if (q.count("update_bundled_snapshot")) update_bundled = parse_bool_param(q["update_bundled_snapshot"]);
      } else if (req.method == "POST" && !req.body.empty()) {
        auto q = parse_form_urlencoded(req.body);
        if (q.count("seed")) seed = static_cast<unsigned>(atoi(q["seed"].c_str()));
        if (q.count("force")) force = parse_bool_param(q["force"]);
        if (q.count("update_bundled_snapshot")) update_bundled = parse_bool_param(q["update_bundled_snapshot"]);
      }
      std::string jout, err;
      if (run_world_init(st, pool_path, seed, force, jout, err)) {
        if (update_bundled) {
          append_bundled_snapshot_fields(jout, st);
        }
        send_response(fd, 200, "OK", "application/json; charset=utf-8", jout, true);
      } else {
        send_response(fd, 500, "Error", "application/json; charset=utf-8",
                      std::string("{\"ok\":false,\"err\":\"") + json_escape(err) + "\"}", true);
      }
      return;
    }

    if (req.path == "/api/get" && req.method == "GET") {
      auto q = parse_query(req.query_string);
      std::string key = q["key"];
      std::string client_id = q.count("client_id") ? q["client_id"] : "http_bridge";
      int rid = ++st.request_seq;
      if (q.count("request_id")) {
        rid = atoi(q["request_id"].c_str());
      }
      std::string err;
      std::string val;
      bool ok = do_get(st, key, client_id, rid, err, val);
      std::ostringstream js;
      js << "{\"ok\":" << (ok ? "true" : "false") << ",\"err\":\"" << json_escape(err) << "\"";
      if (ok && (err == OK || err == ErrNoKey)) {
        js << ",\"value\":\"" << json_escape(val) << "\""
           << ",\"value_b64\":\"" << json_escape(base64_encode(val)) << "\"";
      }
      js << "}";
      send_response(fd, 200, "OK", "application/json; charset=utf-8", js.str(), true);
      return;
    }

    if (req.path == "/api/mget" && req.method == "POST") {
      std::string client_id = "http_bridge";
      if (!req.query_string.empty()) {
        auto q = parse_query(req.query_string);
        if (q.count("client_id")) client_id = q["client_id"];
      }
      const std::vector<std::string> keys = parse_mget_keys(req.body);
      constexpr size_t kMaxKeys = 8192;
      if (keys.size() > kMaxKeys) {
        send_response(fd, 400, "Bad Request", "application/json; charset=utf-8",
                      "{\"ok\":false,\"err\":\"too_many_keys\"}", true);
        return;
      }
      if (keys.empty()) {
        send_response(fd, 200, "OK", "application/json; charset=utf-8", "{\"ok\":true,\"n\":0,\"items\":[]}", true);
        return;
      }
      int rid = ++st.request_seq;
      raftKVRpcProctoc::MGetReply mreply;
      bool bridge_ok = do_mget(st, keys, client_id, rid, mreply);
      const std::string& rpc_err = mreply.err();
      if (bridge_ok && rpc_err == ErrInvalidPayload) {
        send_response(fd, 400, "Bad Request", "application/json; charset=utf-8",
                      "{\"ok\":false,\"err\":\"too_many_keys\"}", true);
        return;
      }
      std::ostringstream js;
      js << "{\"ok\":" << (bridge_ok ? "true" : "false") << ",\"err\":\"" << json_escape(rpc_err) << "\",\"n\":"
         << mreply.items_size() << ",\"items\":[";
      for (int i = 0; i < mreply.items_size(); ++i) {
        if (i) js << ",";
        const auto& it = mreply.items(i);
        const std::string& ke = it.err();
        const bool item_ok = (ke == OK || ke == ErrNoKey);
        js << "{\"key\":\"" << json_escape(it.key()) << "\",\"ok\":" << (item_ok ? "true" : "false") << ",\"err\":\""
           << json_escape(ke) << "\"";
        if (item_ok) {
          const std::string& val = it.value();
          js << ",\"value\":\"" << json_escape(val) << "\""
             << ",\"value_b64\":\"" << json_escape(base64_encode(val)) << "\"";
        }
        js << "}";
      }
      js << "]}";
      send_response(fd, 200, "OK", "application/json; charset=utf-8", js.str(), true);
      return;
    }

    if (req.path == "/api/putappend" && req.method == "POST") {
      auto form = parse_form_urlencoded(req.body);
      std::string key = form["key"];
      std::string value = form["value"];
      std::string op = form["op"];
      std::string client_id = form.count("client_id") ? form["client_id"] : "http_bridge";
      int rid = ++st.request_seq;
      if (form.count("request_id")) {
        rid = atoi(form["request_id"].c_str());
      }
      std::string err;
      bool ok = do_put_append(st, key, value, op, client_id, rid, err);
      std::ostringstream js;
      js << "{\"ok\":" << (ok && err == OK ? "true" : "false") << ",\"err\":\"" << json_escape(err) << "\"}";
      send_response(fd, 200, "OK", "application/json; charset=utf-8", js.str(), true);
      return;
    }

    if (req.method == "GET" && req.path == "/styles.css") {
      serve_frontend_asset(fd, static_page, req.path);
      return;
    }

    if (req.method == "GET" && req.path == "/lord_avatar_urls.json") {
      serve_frontend_asset(fd, static_page, req.path);
      return;
    }

    if (req.method == "GET" && req.path == "/slg-theme.css") {
      serve_frontend_asset(fd, static_page, req.path);
      return;
    }

    if (req.method == "GET" &&
        (req.path == "/map.js" || req.path.rfind("/pixel_avatars/", 0) == 0 || req.path == "/bridge_test.html")) {
      serve_frontend_asset(fd, static_page, req.path);
      return;
    }

    if (req.method == "GET" && (req.path == "/" || req.path == "/bridge_test.html")) {
      std::string html = read_file_all(static_page);
      if (html.empty() && static_page == "frontend/bridge_test.html") {
        html = read_file_all("../frontend/bridge_test.html");
      }
      if (html.empty()) {
        send_response(fd, 404, "Not Found", "text/plain", "static page not found: " + static_page, true);
      } else {
        send_response(fd, 200, "OK", "text/html; charset=utf-8", html, true);
      }
      return;
    }

    if (req.method == "GET" && (req.path == "/map" || req.path == "/map.html")) {
      serve_frontend_asset(fd, static_page, "/map.html");
      return;
    }

    send_response(fd, 404, "Not Found", "text/plain", "not found", true);
  };

  std::cout << "打开浏览器访问: http://127.0.0.1:" << port << "/" << std::endl;
  mini_http::serve_forever(port, handler);
  return 0;
}
