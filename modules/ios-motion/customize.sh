#!/system/bin/sh
# 模块文件权限：overlay APK 必须 0644，否则 OverlayManagerService 读不到
set_perm_recursive "$MODPATH" 0 0 0755 0644
