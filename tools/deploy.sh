#!/usr/bin/env bash
# ============================================================================
#  deploy.sh —— 安装 + 同步作用域 + 重启目标进程
#
#  以前「装完不生效」的两次事故都出在作用域上：
#    ① register-lsposed.sh 把 systemui / phone 从包里排除了；
#    ② adb pull 在 MSYS_NO_PATHCONV=1 下拿到 0 字节数据库。
#  这里把这套流程固化，并且：
#    · 自动把 android（system_server）加进作用域 —— 无障碍守护必须注入它
#    · 每次从设备重读真实 apk_path，不再猜
#    · 改库前先停 lspd，改完删 WAL/SHM，避免读到旧快照
#
#  用法：
#    bash tools/deploy.sh              # 安装 + 同步 + 只重启 SystemUI
#    bash tools/deploy.sh --reboot     # 同上，并软重启系统（让 system_server 生效）
# ============================================================================
set -uo pipefail
export MSYS_NO_PATHCONV=1

ADB="${ADB:-D:/DevTools/android/android-sdk/platform-tools/adb.exe}"
PKG="com.mimu.ui.pro"
WORK="$(mktemp -d)"
APK="$(cd "$(dirname "$0")/.." && pwd -W 2>/dev/null)/app/build/outputs/apk/release/app-release.apk"

# 手动补 Windows 路径（pwd -W 在不支持时会退化成 unix 路径，adb 收不了）
if [ ! -f "$APK" ]; then
  APK="D:/MIMU Pro/app/build/outputs/apk/release/app-release.apk"
fi

# ---------------------------------------------------------------------------
#  选设备
#  ★ 现在经常两台同时在线（手表 + 手机），不指定序列号时 adb 会直接报
#    "more than one device"，脚本看起来像「安装失败」。这里：
#      · 显式给了 ANDROID_SERIAL 就用它；
#      · 只有一台在线就自动用；
#      · 多台又没指定 → 直接报错并列出候选，不瞎猜。
# ---------------------------------------------------------------------------
if [ -z "${ANDROID_SERIAL:-}" ]; then
  LIST="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}')"
  CNT="$(printf '%s\n' "$LIST" | grep -c . || true)"
  if [ "$CNT" = "1" ]; then
    export ANDROID_SERIAL="$LIST"
    echo "  自动选择设备: $ANDROID_SERIAL"
  elif [ "$CNT" = "0" ]; then
    echo "✗ 没有在线设备"; exit 1
  else
    echo "✗ 有多台设备，请先 export ANDROID_SERIAL=<序列号>"
    printf '  %s\n' $LIST
    exit 1
  fi
fi

# ---------------------------------------------------------------------------
#  等系统就绪
#  ★ 血泪教训：开机过程中 `pm install` 会报
#    "cmd: Can't find service: package"，那不是安装失败，是系统还没起完。
#    这里等到 boot_completed=1 且 package 服务有响应再装。
# ---------------------------------------------------------------------------
wait_ready() {
  local i B R
  for i in $(seq 1 36); do
    B="$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')"
    R="$("$ADB" shell "cmd package 2>/dev/null | head -1" 2>/dev/null | tr -d '\r')"
    if [ "$B" = "1" ] && [ -n "$R" ]; then return 0; fi
    sleep 5
  done
  return 1
}
wait_ready || { echo "✗ 系统 3 分钟内没就绪（boot_completed 或 package 服务）"; exit 1; }

echo "── 1/4 安装 ──"
[ -f "$APK" ] || { echo "✗ 找不到 $APK，先跑 tools/build.sh"; exit 1; }
"$ADB" wait-for-device
# 这台机器偶发 "failed to install（空错误）"，重试一次基本都能过
"$ADB" install -r -d "$APK" >/dev/null 2>&1 || {
  echo "  安装重试…"
  sleep 2
  "$ADB" install -r -d "$APK" || { echo "✗ 安装失败"; exit 1; }
}

APK_PATH="$("$ADB" shell "pm path $PKG" | tr -d '\r' | head -1 | sed 's/^package://')"
echo "  apk_path = $APK_PATH"

echo "── 2/4 停 lspd（让 WAL 落盘）──"
"$ADB" shell "su -c 'kill \$(pidof lspd)'" >/dev/null 2>&1 || true
sleep 1

echo "── 3/4 同步模块路径与作用域 ──"
DB_DIR="/data/adb/lspd/config"
"$ADB" shell "su -c 'cp $DB_DIR/modules_config.db /data/local/tmp/m.db; cp $DB_DIR/modules_config.db-wal /data/local/tmp/m.db-wal 2>/dev/null; cp $DB_DIR/modules_config.db-shm /data/local/tmp/m.db-shm 2>/dev/null; chmod 644 /data/local/tmp/m.db*'" >/dev/null 2>&1

for f in m.db m.db-wal m.db-shm; do
  "$ADB" pull "/data/local/tmp/$f" "$WORK/$f" >/dev/null 2>&1 || true
done
[ -s "$WORK/m.db" ] || { echo "✗ 数据库拉取失败（0 字节）"; exit 1; }

python - "$WORK/m.db" "$APK_PATH" <<'PY'
import sqlite3, sys
db, apk = sys.argv[1], sys.argv[2]
c = sqlite3.connect(db)
try:
    c.execute("PRAGMA journal_mode=DELETE")
except Exception:
    pass
row = c.execute("select mid from modules where module_pkg_name='com.mimu.ui.pro'").fetchone()
if not row:
    print("  ! 模块尚未在框架里注册：先在 Vector 管理器里启用一次 MIMU Pro")
    sys.exit(0)
mid = row[0]
c.execute("update modules set enabled=1, apk_path=? where mid=?", (apk, mid))
# ★ 2026-11-14 实测：让 system_server 注入生效的 scope 名字是 system（Vector 2.1 / API 101）。
#   只写 android 时框架不会尝试装载本模块，且不报错 —— 表现成「hook 装了但拦不住」。
#   两个都加：不同框架版本认的名字不一样。
for pkg in ("android", "system", "com.android.systemui", "com.android.settings",
            "com.android.phone", "com.hsc.launcher3", "com.hsc.launchers"):
    c.execute("insert or ignore into scope(mid,app_pkg_name,user_id) values(?,?,0)", (mid, pkg))
c.commit()
rows = [r[0] for r in c.execute("select app_pkg_name from scope where mid=?", (mid,)).fetchall()]
print("  mid =", mid)
print("  scope =", ", ".join(sorted(rows)))
print("  android in scope =", "android" in rows)
PY

# 没有差异就不折腾设备
"$ADB" push "$WORK/m.db" /data/local/tmp/m_new.db >/dev/null 2>&1 || { echo "✗ push 失败"; exit 1; }
"$ADB" shell "su -c 'C=$DB_DIR; cp /data/local/tmp/m_new.db \$C/modules_config.db; rm -f \$C/modules_config.db-wal \$C/modules_config.db-shm; chmod 660 \$C/modules_config.db; chown 0:0 \$C/modules_config.db'" || exit 1

# ★ 2026-11-13 事故：直接跑 `daemon --from-service` 会让 lspd 缺 framework/lspd.dex
#   （它按相对路径找工作目录），框架看似在跑、实际一个进程都没注入。
#   必须照模块自己的 service.sh：先 cd 到模块目录，再用 busybox 的 unshare。
MODDIR="$("$ADB" shell "su -c 'ls -d /data/adb/modules/zygisk_vector /data/adb/modules/zygisk_lsposed 2>/dev/null | head -1'" | tr -d '\r')"
if [ -n "$MODDIR" ]; then
  timeout 20 "$ADB" shell "su -c 'cd $MODDIR && /data/adb/magisk/busybox unshare --propagation slave -m $MODDIR/daemon --system-server-max-retry=3 >/dev/null 2>&1 &'" >/dev/null 2>&1 || true
  sleep 6
  echo "  moddir = $MODDIR"
  echo "  lspd pid = $(timeout 10 "$ADB" shell 'pidof lspd' | tr -d '\r')"
else
  echo "  ! 没找到 Vector/LSPosed 模块目录，需要重启设备让框架自己拉起"
fi

echo "── 4/4 重启目标进程 ──"
"$ADB" logcat -c >/dev/null 2>&1 || true
# SystemUI（灵动岛）、设置（注入卡片）、电话（PhoneFix）都要重新走一遍 onHook
for P in com.android.systemui com.android.settings com.android.phone; do
  "$ADB" shell "su -c 'kill \$(pidof $P)'" >/dev/null 2>&1 || true
done
sleep 12

# ★ 这台 ROM 的 SystemUI 被 kill 之后不一定自己回来（实测多次：进程没了、
#   状态栏和灵动岛一起消失、屏幕只剩表盘）。这里兜一层：没回来就手动拉起，
#   否则部署完会以为「注入失败」，其实是宿主进程根本没起。
if [ -z "$("$ADB" shell 'pidof com.android.systemui' | tr -d '\r')" ]; then
  echo "  SystemUI 没自动重启，手动拉起…"
  "$ADB" shell "su -c 'am start-service -n com.android.systemui/.SystemUIService'" >/dev/null 2>&1 || true
  sleep 8
  echo "  systemui pid = $("$ADB" shell 'pidof com.android.systemui' | tr -d '\r')"
fi

if [ "${1:-}" = "--reboot" ]; then
  echo "  system_server 也要带上新作用域 → 软重启"
  "$ADB" shell "su -c 'kill \$(pidof system_server)'" >/dev/null 2>&1 || true
  sleep 25
  "$ADB" wait-for-device
fi

echo "── 注入日志 ──"
sleep 3
"$ADB" logcat -d -t 8000 2>/dev/null | grep -aE "MIMUPro|Loading Vector|Failed to instantiate class com.mimu" | tail -25

echo "── 框架日志（最可靠）──"
LATEST="$("$ADB" shell "su -c 'ls -t /data/adb/lspd/log/modules_*.log | head -1'" | tr -d '\r')"
if [ -n "$LATEST" ]; then
  timeout 20 "$ADB" shell "su -c 'tail -120 $LATEST'" 2>/dev/null | tr -d '\r' | grep -aE "mimu|instantiate" | tail -15
fi

echo "── 版本核对 ──"
# ★ 之前出现过「明明改了代码，设备上跑的还是旧包」（gradle 失败但脚本继续签名旧产物）。
#   这里把 build.gradle 里的版本号和应用实际装的版本比一次，不一致就直接喊出来。
WANT="$(grep -oE 'versionName = "[^"]+"' "$(dirname "$APK")/../../../../build.gradle.kts" 2>/dev/null | head -1 | sed 's/.*"\(.*\)"/\1/')"
GOT="$("$ADB" shell "dumpsys package $PKG | grep versionName" 2>/dev/null | tr -d '\r' | head -1 | sed 's/.*=//')"
echo "  期望 $WANT / 实际 $GOT"
if [ -n "$WANT" ] && [ "$WANT" != "$GOT" ]; then
  echo "  ⚠️ 版本不一致：设备上不是这次构建的包"
fi

rm -rf "$WORK"
