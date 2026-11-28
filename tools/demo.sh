#!/usr/bin/env bash
# =============================================================================
#  demo.sh —— 录演示片段（真机 screenrecord，不是渲染图）
#
#  用法：
#    bash tools/demo.sh              # 录 6 段，每段 ~7 秒
#    bash tools/demo.sh --only 03    # 只录 03_island
#
#  产物：D:\MIMU Pro\demo\*.mp4
#
#  为什么用脚本而不是手点：坐标、时长、顺序都要可复现，
#  而且这台设备 USB 偶尔掉线，脚本能一条命令重录。
# =============================================================================
set -u
export MSYS_NO_PATHCONV=1

export ADB="${ADB:-D:/DevTools/android/android-sdk/platform-tools/adb.exe}"
PKG="com.mimu.ui.pro"
PROJ="$(cd "$(dirname "$0")/.." && pwd -W 2>/dev/null || cd "$(dirname "$0")/.." && pwd)"
OUT="$PROJ/demo"
ONLY="${2:-}"

mkdir -p "$OUT"

say() { echo "  $*"; }
need_device() {
  "$ADB" devices | tr -d '\r' | grep -q "device$" || { echo "✗ 设备不在线（adb devices 为空）"; exit 1; }
}

# 屏幕参数：不同批次的手表可能不一样，全部现取，不写死
need_device
SIZE="$("$ADB" shell wm size | tr -d '\r' | awk -F'[: ]+' '{print $NF}')"
W="${SIZE%x*}"
H="${SIZE#*x}"
say "屏幕 $W x $H"

# 首页第一行、分类页第一行的 y 坐标（顶栏 46dp 之后）
TOP_Y=$(( H * 22 / 100 ))
ROW2_Y=$(( H * 38 / 100 ))
CENT_X=$(( W / 2 ))

record() {
  local name="$1"; shift
  echo "── $name ──"
  "$ADB" shell "rm -f /sdcard/$name.mp4" >/dev/null 2>&1
  # screenrecord 最长 180 秒，这里 8 秒足够演一个动作
  "$ADB" shell "screenrecord --time-limit 8 --bit-rate 4000000 --size ${W}x${H} /sdcard/$name.mp4" &
  local rec=$!
  sleep 1
  "$@"
  wait $rec
  "$ADB" pull "/sdcard/$name.mp4" "$OUT/$name.mp4" >/dev/null 2>&1
  "$ADB" shell "rm -f /sdcard/$name.mp4" >/dev/null 2>&1
  if [ -f "$OUT/$name.mp4" ]; then
    say "✓ $(du -h "$OUT/$name.mp4" | cut -f1)  demo/$name.mp4"
  else
    say "✗ 没录到（screenrecord 可能被系统拒绝）"
  fi
}

launch() {
  "$ADB" shell "am start -n $PKG/.MainActivity" >/dev/null 2>&1
  sleep 2
}

# ------------------------------- 01 首页 -------------------------------------
if [ -z "$ONLY" ] || [ "$ONLY" = "01" ]; then
  record 01_home bash -c "true"
fi

# ------------------------------- 02 分类 → 功能 -------------------------------
if [ -z "$ONLY" ] || [ "$ONLY" = "02" ]; then
  launch
  record 02_category bash -c "
    "$ADB" shell input tap $CENT_X $TOP_Y; sleep 1;
    "$ADB" shell input tap $CENT_X $TOP_Y; sleep 2
  "
fi

# ------------------------------- 03 灵动岛 -----------------------------------
if [ -z "$ONLY" ] || [ "$ONLY" = "03" ]; then
  launch
  record 03_island bash -c "
    $ADB shell 'am broadcast -a com.mimu.ui.pro.TEST_NOTI --es t 演示通知 --es c 堆叠检查' >/dev/null 2>&1;
    $ADB shell 'am broadcast -a com.mimu.ui.pro.TEST_NOTI --es t 第二条 --es c 层叠' >/dev/null 2>&1;
    sleep 2;
    $ADB shell input tap $CENT_X $(( H * 12 / 100 )); sleep 2
  "
fi

# ------------------------------- 04 无障碍 -----------------------------------
if [ -z "$ONLY" ] || [ "$ONLY" = "04" ]; then
  "$ADB" shell "am start -n $PKG/.MainActivity --es route a11y" >/dev/null 2>&1
  sleep 2
  record 04_a11y bash -c "true"
fi

# ------------------------------- 05 关于 -------------------------------------
if [ -z "$ONLY" ] || [ "$ONLY" = "05" ]; then
  "$ADB" shell "am start -n $PKG/.MainActivity --es route about" >/dev/null 2>&1
  sleep 2
  record 05_about bash -c "true"
fi

# ------------------------------- 06 AI 风格 ----------------------------------
if [ -z "$ONLY" ] || [ "$ONLY" = "06" ]; then
  "$ADB" shell "setprop persist.mimupro.ui_style ai" >/dev/null 2>&1
  launch
  record 06_ai_style bash -c "true"
fi

echo
echo "全部完成，产物在：$OUT"
