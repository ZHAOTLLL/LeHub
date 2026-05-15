// 应用消息：定义Raft日志应用到状态机的消息格式，包含命令类型、索引、任期号等信息
// 支持普通命令、快照安装、配置变更等多种消息类型，用于Raft层与KVServer层之间的通信
// 主要字段：CommandValid、Command、CommandIndex、CommandTerm、SnapshotValid、Snapshot等
#ifndef APPLYMSG_H
#define APPLYMSG_H
#include <string>
class ApplyMsg {
 public:
  bool CommandValid;
  std::string Command;
  int CommandIndex;
  bool SnapshotValid;
  std::string Snapshot;
  int SnapshotTerm;
  int SnapshotIndex;

 public:
  //两个valid最开始要赋予false！！
  ApplyMsg()
      : CommandValid(false),
        Command(),
        CommandIndex(-1),
        SnapshotValid(false),
        SnapshotTerm(-1),
        SnapshotIndex(-1){

        };
};

#endif  // APPLYMSG_H