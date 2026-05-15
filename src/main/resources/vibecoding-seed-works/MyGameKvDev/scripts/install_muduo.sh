#!/usr/bin/env bash
# 在 Ubuntu/Debian 上从源码编译 muduo 到 third_party/build/release-install-cpp11
# 需已安装: cmake, g++, libprotobuf-dev, libboost-dev, zlib1g-dev, libcurl4-openssl-dev
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MUDUO_SRC="${ROOT}/third_party/muduo"
if [[ ! -f "${MUDUO_SRC}/build.sh" ]]; then
  mkdir -p "${ROOT}/third_party"
  git clone --depth 1 https://github.com/chenshuo/muduo.git "${MUDUO_SRC}"
fi
cd "${MUDUO_SRC}"
./build.sh install
echo "完成。请重新运行 cmake，工程会识别 ${ROOT}/third_party/build/release-install-cpp11"
