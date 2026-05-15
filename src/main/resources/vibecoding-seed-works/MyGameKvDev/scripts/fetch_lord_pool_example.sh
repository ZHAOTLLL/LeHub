#!/usr/bin/env bash
# 可选：从 URL 下载 JSON Lines 名人池，覆盖到 config/lord_name_pool.jsonl
# 每行格式：{"name":"昵称","bio":"一句介绍"}
# 用法：bash scripts/fetch_lord_pool_example.sh 'https://你的托管地址/pool.jsonl'
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${ROOT}/config/lord_name_pool.jsonl"
if [[ $# -lt 1 ]]; then
  echo "用法: $0 <jsonl_url>" >&2
  echo "示例（请换成你自己的可访问地址）:" >&2
  echo "  $0 'https://example.com/lord_name_pool.jsonl'" >&2
  exit 1
fi
curl -fsSL "$1" -o "$OUT"
echo "已写入 $OUT （共 $(wc -l <"$OUT") 行）"
