#!/usr/bin/env bash
# ============================================================================
#  market-server.sh —— 启动 MIMU 市场本地后台
#
#  零注册、零依赖：只用系统里的 Python 标准库，在你自己的电脑上跑。
#  手机和电脑连同一个 Wi-Fi，在 App 的市场页填上面打印的地址即可。
#
#  用法：
#    bash tools/market-server.sh          # 默认 8787
#    bash tools/market-server.sh 9000     # 换端口
# ============================================================================
set -uo pipefail

PORT="${1:-8787}"
DIR="$(cd "$(dirname "$0")" && pwd)"

PY=""
for c in python python3 py; do
  if command -v "$c" >/dev/null 2>&1; then PY="$c"; break; fi
done

if [ -z "$PY" ]; then
  echo "✗ 找不到 Python。装一个 3.x（勾选 Add to PATH）再回来。"
  exit 1
fi

mkdir -p "$DIR/market/apk"
if [ ! -f "$DIR/market/market.json" ]; then
  printf '{\n  "name": "MIMU 市场",\n  "items": []\n}\n' > "$DIR/market/market.json"
fi

echo "用 $PY 启动…"
exec "$PY" "$DIR/market_server.py" "$PORT"
