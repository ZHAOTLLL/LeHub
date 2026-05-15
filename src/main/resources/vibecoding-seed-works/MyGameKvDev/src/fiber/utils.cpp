// 协程工具函数：获取线程ID、协程ID等辅助功能
// 主要方法：GetThreadId、GetFiberId等
#include "utils.hpp"

namespace monsoon {
pid_t GetThreadId() { return syscall(SYS_gettid); }

u_int32_t GetFiberId() {
  // TODO
  return 0;
}
}  // namespace monsoon