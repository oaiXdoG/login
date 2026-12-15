#!/usr/bin/env bash
# 停止登录服：先正常停止，30 秒还没退出就强制结束
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

# 没在运行就直接结束
if ! bash bin/status.sh >/dev/null; then
  rm -f app.pid
  echo "not running"
  exit 0
fi

# 通知进程正常退出
PID="$(cat app.pid)"
echo "stopping, pid=$PID"
kill -TERM "$PID"

# 最多等 30 秒
for ((i = 0; i < 30; i++)); do
  sleep 1
  if ! bash bin/status.sh >/dev/null; then
    rm -f app.pid
    echo "stopped"
    exit 0
  fi
done

# 强制结束
echo "still running after 30 seconds, killing"
kill -KILL "$PID"
sleep 1
if bash bin/status.sh >/dev/null; then
  echo "could not kill process $PID" >&2
  exit 1
fi
rm -f app.pid
echo "stopped"
