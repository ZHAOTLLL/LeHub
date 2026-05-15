// RPC通道：负责RPC客户端的网络通信，连接远程服务器并发送请求
// 主要方法：Call、建立TCP连接、序列化请求、发送和接收数据
#include "mprpcchannel.h"
#include <arpa/inet.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>
#include <cerrno>
#include <cstdint>
#include <string>
#include "mprpccontroller.h"
#include "rpcheader.pb.h"
#include "util.h"

namespace {

bool recv_all(int fd, void* buf, size_t n) {
  auto* p = static_cast<char*>(buf);
  size_t off = 0;
  while (off < n) {
    int r = ::recv(fd, p + off, n - off, 0);
    if (r <= 0) {
      return false;
    }
    off += static_cast<size_t>(r);
  }
  return true;
}

// 与 RpcProvider::SendRpcResponse 一致：4 字节大端正文长度 + protobuf 序列化字节流
constexpr size_t kMaxRpcResponseBytes = 64u * 1024u * 1024u;

}  // namespace

/*
header_size + service_name method_name args_size + args
*/
// 所有通过stub代理对象调用的rpc方法，都会走到这里了，
// 统一通过rpcChannel来调用方法
// 统一做rpc方法调用的数据数据序列化和网络发送
void MprpcChannel::CallMethod(const google::protobuf::MethodDescriptor* method,
                              google::protobuf::RpcController* controller, const google::protobuf::Message* request,
                              google::protobuf::Message* response, google::protobuf::Closure* done) {
  if (m_clientFd == -1) {
    std::string errMsg;
    bool rt = newConnect(m_ip.c_str(), m_port, &errMsg);
    if (!rt) {
      DPrintf("[func-MprpcChannel::CallMethod]重连接ip：{%s} port{%d}失败", m_ip.c_str(), m_port);
      controller->SetFailed(errMsg);
      return;
    } else {
      DPrintf("[func-MprpcChannel::CallMethod]连接ip：{%s} port{%d}成功", m_ip.c_str(), m_port);
    }
  }

  const google::protobuf::ServiceDescriptor* sd = method->service();
  std::string service_name = sd->name();     // service_name
  std::string method_name = method->name();  // method_name

  // 获取参数的序列化字符串长度 args_size
  uint32_t args_size{};
  std::string args_str;
  if (request->SerializeToString(&args_str)) {
    args_size = args_str.size();
  } else {
    controller->SetFailed("serialize request error!");
    return;
  }
  RPC::RpcHeader rpcHeader;
  rpcHeader.set_service_name(service_name);
  rpcHeader.set_method_name(method_name);
  rpcHeader.set_args_size(args_size);

  std::string rpc_header_str;
  if (!rpcHeader.SerializeToString(&rpc_header_str)) {
    controller->SetFailed("serialize rpc header error!");
    return;
  }

  // 使用protobuf的CodedOutputStream来构建发送的数据流
  std::string send_rpc_str;  // 用来存储最终发送的数据
  {
    // 创建一个StringOutputStream用于写入send_rpc_str
    google::protobuf::io::StringOutputStream string_output(&send_rpc_str);
    google::protobuf::io::CodedOutputStream coded_output(&string_output);

    // 先写入header的长度（变长编码）
    coded_output.WriteVarint32(static_cast<uint32_t>(rpc_header_str.size()));

    // 不需要手动写入header_size，因为上面的WriteVarint32已经包含了header的长度信息
    // 然后写入rpc_header本身
    coded_output.WriteString(rpc_header_str);
  }

  // 最后，将请求参数附加到send_rpc_str后面
  send_rpc_str += args_str;

  // 打印调试信息
  //    std::cout << "============================================" << std::endl;
  //    std::cout << "header_size: " << header_size << std::endl;
  //    std::cout << "rpc_header_str: " << rpc_header_str << std::endl;
  //    std::cout << "service_name: " << service_name << std::endl;
  //    std::cout << "method_name: " << method_name << std::endl;
  //    std::cout << "args_str: " << args_str << std::endl;
  //    std::cout << "============================================" << std::endl;

  // 发送rpc请求
  //失败会重试连接再发送，重试连接失败会直接return
  while (-1 == send(m_clientFd, send_rpc_str.c_str(), send_rpc_str.size(), 0)) {
    std::cout << "send error errno:" << errno << "，尝试重新连接，对方ip：" << m_ip << " 对方端口" << m_port
              << std::endl;
    close(m_clientFd);
    m_clientFd = -1;
    std::string errMsg;
    bool rt = newConnect(m_ip.c_str(), m_port, &errMsg);
    if (!rt) {
      controller->SetFailed(errMsg);
      return;
    }
  }
  /*
  从时间节点来说，这里将请求发送过去之后rpc服务的提供者就会开始处理，返回的时候就代表着已经返回响应了
  */

  // 接收 RPC 响应：先 4 字节大端长度，再读满正文（避免单次 recv 截断大 Get 返回值导致解析失败，
  // 以及错误分支里 sprintf 把二进制当 C 串写入栈缓冲区造成 stack smashing）
  unsigned char lenbuf[4]{};
  if (!recv_all(m_clientFd, lenbuf, 4)) {
    close(m_clientFd);
    m_clientFd = -1;
    controller->SetFailed(std::string("recv response header error, errno:") + std::to_string(errno));
    return;
  }
  const uint32_t body_len = (static_cast<uint32_t>(lenbuf[0]) << 24) |
                            (static_cast<uint32_t>(lenbuf[1]) << 16) |
                            (static_cast<uint32_t>(lenbuf[2]) << 8) | static_cast<uint32_t>(lenbuf[3]);
  if (body_len > kMaxRpcResponseBytes) {
    controller->SetFailed("rpc response body too large");
    return;
  }
  std::string recv_body(static_cast<size_t>(body_len), '\0');
  if (body_len > 0 && !recv_all(m_clientFd, recv_body.data(), static_cast<size_t>(body_len))) {
    close(m_clientFd);
    m_clientFd = -1;
    controller->SetFailed(std::string("recv response body error, errno:") + std::to_string(errno));
    return;
  }

  if (!response->ParseFromArray(recv_body.data(), static_cast<int>(recv_body.size()))) {
    controller->SetFailed("parse error, response_len=" + std::to_string(body_len));
    return;
  }
}

bool MprpcChannel::newConnect(const char* ip, uint16_t port, string* errMsg) {
  int clientfd = socket(AF_INET, SOCK_STREAM, 0);
  if (-1 == clientfd) {
    m_clientFd = -1;
    *errMsg = std::string("create socket error! errno:") + std::to_string(errno);
    return false;
  }

  struct sockaddr_in server_addr;
  server_addr.sin_family = AF_INET;
  server_addr.sin_port = htons(port);
  server_addr.sin_addr.s_addr = inet_addr(ip);
  // 连接rpc服务节点
  if (-1 == connect(clientfd, (struct sockaddr*)&server_addr, sizeof(server_addr))) {
    close(clientfd);
    m_clientFd = -1;
    *errMsg = std::string("connect fail! errno:") + std::to_string(errno);
    return false;
  }
  m_clientFd = clientfd;
  return true;
}

MprpcChannel::MprpcChannel(string ip, short port, bool connectNow) : m_ip(ip), m_port(port), m_clientFd(-1) {
  // 使用tcp编程，完成rpc方法的远程调用，使用的是短连接，因此每次都要重新连接上去，待改成长连接。
  // 没有连接或者连接已经断开，那么就要重新连接呢,会一直不断地重试
  // 读取配置文件rpcserver的信息
  // std::string ip = MprpcApplication::GetInstance().GetConfig().Load("rpcserverip");
  // uint16_t port = atoi(MprpcApplication::GetInstance().GetConfig().Load("rpcserverport").c_str());
  // rpc调用方想调用service_name的method_name服务，需要查询zk上该服务所在的host信息
  //  /UserServiceRpc/Login
  if (!connectNow) {
    return;
  }  //可以允许延迟连接
  std::string errMsg;
  auto rt = newConnect(ip.c_str(), port, &errMsg);
  int tryCount = 3;
  while (!rt && tryCount--) {
    std::cout << errMsg << std::endl;
    rt = newConnect(ip.c_str(), port, &errMsg);
  }
}