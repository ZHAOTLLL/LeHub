// 仅用于本地联调的最小 HTTP/1.1 服务（POSIX），无第三方依赖。
#pragma once

#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include <cctype>
#include <cstring>
#include <cstdio>
#include <cstdlib>
#include <functional>
#include <map>
#include <sstream>
#include <string>
#include <vector>

namespace mini_http {

inline void set_reuseaddr(int fd) {
  int opt = 1;
  setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &opt, sizeof(opt));
}

inline std::string trim(std::string s) {
  while (!s.empty() && (s.back() == ' ' || s.back() == '\r' || s.back() == '\n')) s.pop_back();
  size_t i = 0;
  while (i < s.size() && (s[i] == ' ' || s[i] == '\r' || s[i] == '\n')) i++;
  return s.substr(i);
}

inline int hex_digit(char c) {
  if (c >= '0' && c <= '9') return c - '0';
  if (c >= 'a' && c <= 'f') return c - 'a' + 10;
  if (c >= 'A' && c <= 'F') return c - 'A' + 10;
  return -1;
}

inline std::string url_decode(const std::string& in) {
  std::string out;
  for (size_t i = 0; i < in.size(); ++i) {
    if (in[i] == '%' && i + 2 < in.size()) {
      int h = hex_digit(in[i + 1]);
      int l = hex_digit(in[i + 2]);
      if (h >= 0 && l >= 0) {
        out.push_back(static_cast<char>((h << 4) | l));
        i += 2;
        continue;
      }
    }
    if (in[i] == '+')
      out.push_back(' ');
    else
      out.push_back(in[i]);
  }
  return out;
}

inline std::map<std::string, std::string> parse_query(const std::string& q) {
  std::map<std::string, std::string> m;
  size_t pos = 0;
  while (pos < q.size()) {
    size_t amp = q.find('&', pos);
    std::string pair = q.substr(pos, amp == std::string::npos ? std::string::npos : amp - pos);
    pos = (amp == std::string::npos) ? q.size() : amp + 1;
    size_t eq = pair.find('=');
    if (eq == std::string::npos) continue;
    std::string k = url_decode(pair.substr(0, eq));
    std::string v = url_decode(pair.substr(eq + 1));
    m[k] = v;
  }
  return m;
}

inline std::map<std::string, std::string> parse_form_urlencoded(const std::string& body) {
  return parse_query(body);
}

inline std::string json_escape(const std::string& s) {
  std::string o;
  o.reserve(s.size() + 8);
  for (unsigned char c : s) {
    switch (c) {
      case '"':
        o += "\\\"";
        break;
      case '\\':
        o += "\\\\";
        break;
      case '\b':
        o += "\\b";
        break;
      case '\f':
        o += "\\f";
        break;
      case '\n':
        o += "\\n";
        break;
      case '\r':
        o += "\\r";
        break;
      case '\t':
        o += "\\t";
        break;
      default:
        if (c < 0x20) {
          char buf[8];
          snprintf(buf, sizeof(buf), "\\u%04x", c);
          o += buf;
        } else
          o += static_cast<char>(c);
    }
  }
  return o;
}

struct Request {
  std::string method;
  std::string path;
  std::string query_string;
  std::map<std::string, std::string> headers;
  std::string body;
};

inline bool read_full(int fd, void* buf, size_t n) {
  char* p = static_cast<char*>(buf);
  size_t got = 0;
  while (got < n) {
    ssize_t r = ::recv(fd, p + got, n - got, 0);
    if (r <= 0) return false;
    got += static_cast<size_t>(r);
  }
  return true;
}

inline bool parse_http_request(int fd, Request& req) {
  std::string raw;
  char ch[4096];
  while (raw.find("\r\n\r\n") == std::string::npos) {
    ssize_t r = ::recv(fd, ch, sizeof(ch), 0);
    if (r <= 0) return false;
    raw.append(ch, static_cast<size_t>(r));
    if (raw.size() > 1024 * 1024) return false;
  }

  size_t hdr_end = raw.find("\r\n\r\n");
  std::string head = raw.substr(0, hdr_end);
  req.body = raw.substr(hdr_end + 4);

  std::istringstream hs(head);
  std::string line;
  if (!std::getline(hs, line)) return false;
  line = trim(line);
  std::istringstream ls(line);
  std::string path_full;
  ls >> req.method >> path_full;
  size_t q = path_full.find('?');
  if (q == std::string::npos) {
    req.path = path_full;
    req.query_string.clear();
  } else {
    req.path = path_full.substr(0, q);
    req.query_string = path_full.substr(q + 1);
  }

  while (std::getline(hs, line)) {
    line = trim(line);
    if (line.empty()) break;
    size_t c = line.find(':');
    if (c == std::string::npos) continue;
    std::string k = trim(line.substr(0, c));
    std::string v = trim(line.substr(c + 1));
    for (auto& x : k) x = static_cast<char>(::tolower(x));
    req.headers[k] = v;
  }

  auto it = req.headers.find("content-length");
  if (it != req.headers.end()) {
    size_t len = static_cast<size_t>(std::stoul(it->second));
    if (req.body.size() < len) {
      size_t need = len - req.body.size();
      std::vector<char> extra(need);
      if (!read_full(fd, extra.data(), need)) return false;
      req.body.append(extra.data(), need);
    } else if (req.body.size() > len) {
      req.body.resize(len);
    }
  }

  return true;
}

inline void send_response(int fd, int status, const std::string& status_text, const std::string& content_type,
                          const std::string& body, bool cors = true) {
  std::ostringstream os;
  os << "HTTP/1.1 " << status << " " << status_text << "\r\n"
     << "Content-Type: " << content_type << "\r\n"
     << "Content-Length: " << body.size() << "\r\n"
     << "Connection: close\r\n";
  if (cors) {
    os << "Access-Control-Allow-Origin: *\r\n"
       << "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
       << "Access-Control-Allow-Headers: Content-Type\r\n";
  }
  os << "\r\n";
  std::string head = os.str();
#ifdef MSG_NOSIGNAL
  ::send(fd, head.data(), head.size(), MSG_NOSIGNAL);
  if (!body.empty()) ::send(fd, body.data(), body.size(), MSG_NOSIGNAL);
#else
  ::send(fd, head.data(), head.size(), 0);
  if (!body.empty()) ::send(fd, body.data(), body.size(), 0);
#endif
}

using Handler = std::function<void(int fd, const Request&)>;

inline void serve_forever(uint16_t port, Handler handler) {
  int listen_fd = ::socket(AF_INET, SOCK_STREAM, 0);
  if (listen_fd < 0) {
    perror("socket");
    std::exit(1);
  }
  set_reuseaddr(listen_fd);
  sockaddr_in addr {};
  addr.sin_family = AF_INET;
  addr.sin_addr.s_addr = htonl(INADDR_ANY);
  addr.sin_port = htons(port);
  if (::bind(listen_fd, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) < 0) {
    perror("bind");
    ::close(listen_fd);
    std::exit(1);
  }
  if (::listen(listen_fd, 16) < 0) {
    perror("listen");
    ::close(listen_fd);
    std::exit(1);
  }

  for (;;) {
    int client = ::accept(listen_fd, nullptr, nullptr);
    if (client < 0) continue;
    Request req;
    if (!parse_http_request(client, req)) {
      ::close(client);
      continue;
    }
    handler(client, req);
    ::close(client);
  }
}

}  // namespace mini_http
