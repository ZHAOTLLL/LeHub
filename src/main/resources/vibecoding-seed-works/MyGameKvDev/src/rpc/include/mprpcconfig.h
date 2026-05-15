// RPC配置管理：解析和加载RPC服务的配置文件，支持键值对格式配置
// 主要方法：LoadConfigFile、Load
#pragma once

#include <string>
#include <unordered_map>

// rpcserverip   rpcserverport    zookeeperip   zookeeperport
// 框架读取配置文件类
class MprpcConfig {
 public:
  // 负责解析加载配置文件
  void LoadConfigFile(const char *config_file);
  // 查询配置项信息
  std::string Load(const std::string &key);

 private:
  std::unordered_map<std::string, std::string> m_configMap;
  // 去掉字符串前后的空格
  void Trim(std::string &src_buf);
};