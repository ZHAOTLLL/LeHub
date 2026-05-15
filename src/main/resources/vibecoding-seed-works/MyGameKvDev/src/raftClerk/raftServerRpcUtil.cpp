// Raft客户端RPC工具：封装KVServer的RPC调用，用于客户端与KV服务器通信
// 主要方法：Get、PutAppend、MGet、PersistState、ForceElection等
#include "raftServerRpcUtil.h"

// kvserver不同于raft节点之间，kvserver的rpc是用于clerk向kvserver调用，不会被调用，因此只用写caller功能，不用写callee功能
//先开启服务器，再尝试连接其他的节点，中间给一个间隔时间，等待其他的rpc服务器节点启动
raftServerRpcUtil::raftServerRpcUtil(std::string ip, short port) {
  //*********************************************  */
  // 接收rpc设置
  //*********************************************  */
  //发送rpc设置
  stub = new raftKVRpcProctoc::kvServerRpc_Stub(new MprpcChannel(ip, port, false));
}

raftServerRpcUtil::~raftServerRpcUtil() { delete stub; }

bool raftServerRpcUtil::Get(raftKVRpcProctoc::GetArgs *GetArgs, raftKVRpcProctoc::GetReply *reply) {
  MprpcController controller;
  stub->Get(&controller, GetArgs, reply, nullptr);
  return !controller.Failed();
}

bool raftServerRpcUtil::MGet(raftKVRpcProctoc::MGetArgs *args, raftKVRpcProctoc::MGetReply *reply) {
  MprpcController controller;
  stub->MGet(&controller, args, reply, nullptr);
  return !controller.Failed();
}

bool raftServerRpcUtil::PutAppend(raftKVRpcProctoc::PutAppendArgs *args, raftKVRpcProctoc::PutAppendReply *reply) {
  MprpcController controller;
  stub->PutAppend(&controller, args, reply, nullptr);
  if (controller.Failed()) {
    std::cout << controller.ErrorText() << endl;
  }
  return !controller.Failed();
}

bool raftServerRpcUtil::PersistState(raftKVRpcProctoc::PersistStateArgs *args,
                                     raftKVRpcProctoc::PersistStateReply *reply) {
  MprpcController controller;
  stub->PersistState(&controller, args, reply, nullptr);
  if (controller.Failed()) {
    std::cout << controller.ErrorText() << endl;
  }
  return !controller.Failed();
}

bool raftServerRpcUtil::ForceElection(raftKVRpcProctoc::ForceElectionArgs *args,
                                      raftKVRpcProctoc::ForceElectionReply *reply) {
  MprpcController controller;
  stub->ForceElection(&controller, args, reply, nullptr);
  if (controller.Failed()) {
    std::cout << controller.ErrorText() << endl;
  }
  return !controller.Failed();
}
