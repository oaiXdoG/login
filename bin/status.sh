#!/usr/bin/env bash
# 查看登录服是否在运行：在运行退出码为 0，没运行为 1
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
APP_DIR="$(pwd -P)"

# 没有 app.pid 就是没启动过
if [ ! -f app.pid ]; then
  echo "not running"
  exit 1
fi

# 进程号可能已被别的程序占用，核对命令行里的目录标记
PID="$(cat app.pid)"
ARGS="$(ps -ww -o args= -p "$PID" 2>/dev/null || true)"
if [[ "$ARGS" != *"-Dhost.app.dir=$APP_DIR "* ]]; then
  echo "not running"
  exit 1
fi
echo "running, pid=$PID"
