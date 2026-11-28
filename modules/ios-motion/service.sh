#!/system/bin/sh
# ============================================================================
#  service.sh —— 开机后确认 RRO 已启用（仅做校验与兜底，失败也不影响系统）
#
#  静态 overlay（AndroidManifest 里 isStatic=true）放在 /system/overlay 下时，
#  OverlayManagerService 会在开机扫描阶段自动启用它；但有些定制 ROM 会跳过
#  非 /vendor 的 overlay。这里用 cmd overlay 兜底一次，并把结果写进日志，
#  方便判断「模块装了但没生效」到底是扫描没扫到，还是动画本来就没被用到。
# ============================================================================
LOG=/data/local/tmp/mimu_ios_motion.log

until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 2; done
sleep 8

{
  echo "--- $(date) ---"
  if command -v cmd >/dev/null 2>&1; then
    echo "overlay list:"
    cmd overlay list 2>/dev/null | grep -i "iosmotion\|com.mimu" || echo "  (未出现在列表里)"
    if cmd overlay list 2>/dev/null | grep -q "com.mimu.iosmotion"; then
      echo "状态：已注册"
    else
      echo "尝试启用…"
      cmd overlay enable com.mimu.iosmotion 2>&1 || echo "  enable 失败（该 ROM 可能不支持动态启用）"
    fi
  else
    echo "没有 cmd 命令，无法校验"
  fi
} >> "$LOG" 2>&1
