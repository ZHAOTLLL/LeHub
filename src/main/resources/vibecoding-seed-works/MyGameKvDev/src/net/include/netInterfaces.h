#ifndef NET_INTERFACES_H
#define NET_INTERFACES_H

#include <functional>
#include <memory>
#include <string>
#include <vector>

namespace net {

using OnMessage = std::function<void(const std::string&)>;
using OnClosed = std::function<void()>;

// 网络连接统一抽象（支持 TCP/WS 等实现）
class IConnection {
 public:
  virtual ~IConnection() = default;
  virtual bool send(const std::string& payload) = 0;
  virtual void close() = 0;
  virtual bool isAlive() const = 0;
};

// 会话抽象（战斗会话、治理会话等）
class ISession {
 public:
  virtual ~ISession() = default;
  virtual std::string sessionId() const = 0;
  virtual bool join(const std::string& clientId, std::shared_ptr<IConnection> conn) = 0;
  virtual void leave(const std::string& clientId) = 0;
  virtual void broadcast(const std::string& payload) = 0;
};

// 连接管理抽象（高并发入口可接线程池/协程调度器）
class IConnectionManager {
 public:
  virtual ~IConnectionManager() = default;
  virtual bool registerConnection(const std::string& connId, std::shared_ptr<IConnection> conn) = 0;
  virtual void unregisterConnection(const std::string& connId) = 0;
  virtual std::shared_ptr<IConnection> getConnection(const std::string& connId) = 0;
  virtual std::size_t size() const = 0;
};

}  // namespace net

#endif  // NET_INTERFACES_H
