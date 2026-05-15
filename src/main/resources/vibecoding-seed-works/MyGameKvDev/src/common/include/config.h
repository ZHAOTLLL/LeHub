//
// Created by swx on 23-12-23.
//

#ifndef CONFIG_H
#define CONFIG_H

const bool Debug = true;

const int debugMul = 1;  // 时间单位：time.Millisecond，不同网络环境rpc速度不同，因此需要乘以一个系数

// 本地联调/演示：拉长选举窗口（约 20～30s 随机），无故障时很少换主；生产环境请改回数百毫秒级并调小 HeartBeatTimeout
const int HeartBeatTimeout = 100 * debugMul;  // Leader 心跳周期（须远小于选举超时）
const int ApplyInterval = 50 * debugMul;       // applier 轮询间隔，略增大可减少空转日志

const int minRandomizedElectionTime = 200000 * debugMul;  // ms，Follower 多久收不到心跳则发起选举
const int maxRandomizedElectionTime = 3000000* debugMul;  // ms

// KvServer 等待 Raft 提交客户端读写命令的超时（应大于一次心跳复制典型延迟）
const int CONSENSUS_TIMEOUT = 15000 * debugMul;  // ms

// 若为 false，不打印 electionTimeOutTicker / leaderHearBeatTicker 的每次睡眠毫秒（避免终端刷屏）
const bool kLogRaftTickerSleep = false;

// 协程相关设置

const int FIBER_THREAD_NUM = 1;              // 协程库中线程池大小
const bool FIBER_USE_CALLER_THREAD = false;  // 是否使用caller_thread执行调度任务

#endif  // CONFIG_H
