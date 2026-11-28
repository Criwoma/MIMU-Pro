#!/usr/bin/env bash
# ============================================================================
#  feel.sh —— 体感验证：录屏 + 抽关键帧
#
#  动效这类东西截图看不出来（一帧只是一张静态图），必须看运动本身。
#  这个脚本把设备屏幕录成 mp4 拉回项目，配合 2–5× 慢放逐帧看：
#    · 子页进入 / 返回是不是严格镜像（去路要匹配回路）
#    · tab 连点时弹簧有没有从当前值接管，而不是排队播完
#    · 侧边栏滑到一半反向拖，有没有速度断崖
#    · 灵动岛甩卡片有没有动量、有没有回弹错觉
#    · 换风格时两棵树交接会不会闪一帧
#
#  用法：
#    bash tools/feel.sh            # 录 10 秒
#    bash tools/feel.sh 20         # 录 20 秒
#    bash tools/feel.sh 15 --frames  # 录完再用 ffmpeg 每 100ms 抽一帧（装了 ffmpeg 才有）
# ============================================================================
set -uo pipefail
export MSYS_NO_PATHCONV=1

ADB="${ADB:-D:/DevTools/android/android-sdk/platform-tools/adb.exe}"
SEC="${1:-10}"
WANT_FRAMES="${2:-}"

PROJ_UNIX="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="$PROJ_UNIX/build/feel"
mkdir -p "$OUT_DIR"

STAMP="$(date '+%H%M%S')"
MP4="$OUT_DIR/feel_$STAMP.mp4"

echo "── 录屏 ${SEC}s（现在去操作想看的手势）──"
timeout $((SEC + 25)) "$ADB" shell "screenrecord --time-limit $SEC --bit-rate 4000000 /sdcard/feel.mp4" || true
sleep 1

echo "── 拉回 ──"
"$ADB" pull /sdcard/feel.mp4 "$MP4" >/dev/null 2>&1 || { echo "✗ 拉取失败"; exit 1; }
"$ADB" shell "rm -f /sdcard/feel.mp4" >/dev/null 2>&1 || true
ls -lh "$MP4"

if [ "$WANT_FRAMES" = "--frames" ]; then
  if command -v ffmpeg >/dev/null 2>&1; then
    FD="$OUT_DIR/frames_$STAMP"
    mkdir -p "$FD"
    ffmpeg -loglevel error -i "$MP4" -vf "fps=10" "$FD/f_%03d.png"
    echo "── 抽帧到 $FD（10fps，逐帧看缓动）──"
    ls "$FD" | wc -l
  else
    echo "! 没装 ffmpeg，跳过抽帧。用播放器 0.25× 慢放看同样有效。"
  fi
fi

echo
echo "产物：$MP4"
echo "看什么：对照 README「动效规范」里的 4 条——"
echo "  1) 去路匹配回路（进/出方向镜像）  2) 可中断（反向拖不断崖）"
echo "  3) 反馈在按下那一帧发生            4) 只动 transform/alpha，不抖布局"
