#!/usr/bin/env bash
# 启动服务：进程号写入 app.pid，日志写入 logs/server.log 和 logs/error.log
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
APP_DIR="$(pwd -P)"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"

# 已经在运行就不重复启动
if bash bin/status.sh >/dev/null; then
  echo "already running, pid=$(cat app.pid)"
  exit 0
fi

# lib 下只能有一个程序 jar，启动类和依赖路径写在它的 MANIFEST 里
JARS=(lib/*.jar)
if [ "${#JARS[@]}" -ne 1 ] || [ ! -f "${JARS[0]}" ]; then
  echo "lib must contain exactly one jar, found: ${JARS[*]}" >&2
  exit 1
fi

# 后台启动，断开终端不影响运行；host.app.dir 用来确认 app.pid 里的进程是本服务
mkdir -p logs
nohup "$JAVA" @conf/jvm.options "-Dhost.app.dir=$APP_DIR" -jar "${JARS[0]}" </dev/null >/dev/null 2>&1 &
echo $! >app.pid

# 等 3 秒，进程已退出就算启动失败
sleep 3
if ! bash bin/status.sh >/dev/null; then
  rm -f app.pid
  echo "start failed, check logs/error.log" >&2
  if [ -f logs/error.log ]; then
    tail -n 30 logs/error.log >&2
  fi
  exit 1
fi
echo "started, pid=$(cat app.pid)"
