#!/usr/bin/env bash
# ============================================================================
#  diag.sh —— 命令行版一键诊断（和 App 内「诊断与测试」页采的是同一批数据）
#
#  用法：
#    bash tools/diag.sh          # 打印到终端
#    bash tools/diag.sh out.txt  # 同时写文件
# ============================================================================
set -uo pipefail
export MSYS_NO_PATHCONV=1

ADB="${ADB:-D:/DevTools/android/android-sdk/platform-tools/adb.exe}"
OUT="${1:-}"

run() {
  echo
  echo "==================== $1 ===================="
  shift
  "$ADB" shell "$*" 2>&1 | tr -d '\r'
}

{
echo "MIMU Pro 诊断 $(date '+%Y-%m-%d %H:%M:%S')"

run "root"            "su -c id"
run "设备"            "getprop ro.product.model; getprop ro.build.display.id; getprop sys.boot_completed"
run "模块路径"        "pm path com.mimu.ui.pro"
run "框架"            "su -c 'ls -d /data/adb/lspd /data/adb/modules/zygisksu /data/adb/modules/zygisk_vector 2>/dev/null; pidof lspd'"
run "注入日志"        "su -c \"logcat -d -t 10000 2>/dev/null | grep -aE 'MIMUPro|Failed to instantiate class com.mimu|Loading xposed' | tail -40\""
run "无障碍服务列表"  "settings get secure enabled_accessibility_services"
run "无障碍总开关"    "settings get secure accessibility_enabled"
run "dumpsys"         "dumpsys accessibility | head -20"
run "守护属性"        "getprop persist.mimupro.a11y_guard; getprop persist.mimupro.a11y_interval"
run "已记住快照"      "su -c 'cat /data/system/mimu_a11y_snapshot.txt 2>/dev/null'"
run "被谁关掉"        "su -c 'cat /data/system/mimu_a11y_trace.txt 2>/dev/null'"
run "灵动岛配置"      "getprop persist.mimupro.island_on; getprop persist.mimupro.island_max; getprop persist.mimupro.island_item"
run "进程"            "pidof com.android.systemui; pidof com.android.settings; pidof com.android.phone"
run "崩溃"            "su -c \"logcat -d -t 10000 2>/dev/null | grep -aE 'FATAL EXCEPTION|ANR in|Watchdog' | tail -10\""
} | if [ -n "$OUT" ]; then tee "$OUT"; else cat; fi
