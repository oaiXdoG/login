#!/usr/bin/env bash
# 重启登录服：先停止，再启动
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

bash bin/stop.sh
bash bin/start.sh
