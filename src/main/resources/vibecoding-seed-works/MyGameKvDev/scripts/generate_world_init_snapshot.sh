#!/usr/bin/env bash
# 生成本仓库「沙盘世界」初始化用的 KV 快照文件，供 config/world_init_snapshot.txt 提交或分发。
# 依赖：Raft 集群已启动、HTTP 桥已连上 test.conf；会调用 init_world 与 persist_state，再拷贝 node0 的快照。
#
# 用法（在项目根目录）：
#   ./scripts/generate_world_init_snapshot.sh [http://127.0.0.1:8765]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BASE="${1:-http://127.0.0.1:8765}"
cd "$ROOT"

echo "1) GET $BASE/api/init_world"
curl -fsS "$BASE/api/init_world" -o /tmp/world_init_resp.json
cat /tmp/world_init_resp.json
echo ""

echo "2) GET $BASE/api/persist_state?force_kv_snapshot=1"
curl -fsS "$BASE/api/persist_state?force_kv_snapshot=1" -o /tmp/persist_resp.json
cat /tmp/persist_resp.json
echo ""

echo "3) 拷贝 snapshotPersist0.txt -> config/world_init_snapshot.txt"
if [[ ! -f snapshotPersist0.txt ]]; then
  echo "错误: 未找到 snapshotPersist0.txt（请确认 raft 节点 0 在工作目录下已落盘）" >&2
  exit 1
fi
cp -f snapshotPersist0.txt config/world_init_snapshot.txt
echo "已写入 $(wc -c < config/world_init_snapshot.txt) 字节 -> config/world_init_snapshot.txt"
echo "可将该文件提交到 Git；新集群启动时若本地 snapshotPersist*.txt 为空，会自动加载此快照。"
