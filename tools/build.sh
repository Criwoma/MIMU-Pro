#!/usr/bin/env bash
# ============================================================================
#  build.sh —— 构建 + 签名（MIMU Pro 唯一构建入口）
#
#  以前这些步骤散在 /d/temp/mix4/rebuild.sh 里，而且有个致命坑：
#  gradle 失败时脚本不检查退出码，继续把**上一次的旧 APK** 签名安装上去，
#  结果「明明改代码了但设备上没变化」。这里全程 set -e + 显式校验产物。
#
#  用法：
#    bash tools/build.sh            # 构建 + 签名
#    bash tools/build.sh --clean    # 先 clean
# ============================================================================
set -euo pipefail

PROJ_UNIX="$(cd "$(dirname "$0")/.." && pwd)"
# Gradle（JVM）只认 Windows 路径；Git Bash 的 /d/... 会让它抛
# "文件名、目录名或卷标语法不正确"。统一用 cygpath -m 转成 D:/...
PROJ="$(cygpath -m "$PROJ_UNIX" 2>/dev/null || echo "$PROJ_UNIX")"

export JAVA_HOME="${JAVA_HOME:-D:/DevTools/jdk/jdk-21}"
export PATH="$JAVA_HOME/bin:$PATH"

GRADLE="D:/DevTools/gradle/gradle-9.8.2/bin/gradle"
GRADLE_HOME_CACHE="D:/DevTools/caches/gradle-home"

OUT_DIR="$PROJ_UNIX/app/build/outputs/apk/release"
UNSIGNED="$OUT_DIR/app-release-unsigned.apk"
SIGNED="$OUT_DIR/app-release.apk"

KS="C:\\Users\\Administrator\\.android\\debug.keystore"
KS_PASS="android"
KS_ALIAS="androiddebugkey"
BT="D:/DevTools/android/android-sdk/build-tools/36.0.0"

echo "── 0/4 iOS 动效模块资源 ──"
# 「MIMU iOS 动效」是打进 App 的可选 Magisk 模块（App 里一键装/卸）。
# 模块本体 = **209 个动画**的 RRO APK（已和「全局IOS过度动画」官方模块合并，
# 见 modules/ios-motion/merge_official.py），**必须签名**才能被 PackageManager 认
# （实测：不签名则 idmap 会生成但 overlay 永远不生效）。
# ★ 不再调用 gen_res.py：那是我早期手写的 25 个动画，已经合并版取代；
#   每次调用都会把 overlay/res/anim 里合并好的 209 个文件覆盖回 25 个。
# ★ 2026-11-22：加一个跳过开关。
#   模块构建会起 aapt2 + apksigner 两个独立 JVM，在内存吃紧的机器上
#   它们和主构建抢内存，签名那步经常因为"页面文件太小"直接崩。
#   已经构建过一次之后，SKIP_MODULE=1 可以直接复用 assets 里的旧产物。
if [ "${SKIP_MODULE:-0}" = "1" ] && [ -f app/src/main/assets/iosmotion/IosMotion.apk ]; then
  echo "── 0/4 跳过 iOS 动效模块（复用已有产物）──"
else
python modules/ios-motion/build.py
mkdir -p app/src/main/assets/iosmotion
cp modules/ios-motion/build/IosMotion.apk app/src/main/assets/iosmotion/IosMotion.apk
cp modules/ios-motion/module.prop          app/src/main/assets/iosmotion/module.prop
cp modules/ios-motion/service.sh           app/src/main/assets/iosmotion/service.sh
ls -lh app/src/main/assets/iosmotion/
fi

echo "── 1/4 构建 ──"
# ★ 2026-11-20 低内存调优（用户要求：构建时别再吃 2.8G）
#   以前这里用 -Dorg.gradle.parallel=false / -Dkotlin...=in-process 去覆盖默认值，
#   但 gradle.properties 才是「谁 clone 下来都生效」的地方，两处各写一份迟早不一致。
#   现在配置统一收敛到 gradle.properties，这里只保留一项命令行级的：
#     · --max-workers=1   强制单 worker（并行任务是最肥的内存来源）
#
#   ★ 不要写 `-x lintVitalRelease`：
#     lint 已经在 app/build.gradle.kts 里用 `lint { checkReleaseBuilds = false }` 关掉了，
#     AGP 因此**不再注册** lintVitalRelease 这个任务。
#     这时再传 -x 会直接报
#       "Task 'lintVitalRelease' not found in root project"
#     整个构建 1 分钟就挂（这个坑踩过一次，记在这里）。
# ★ 2026-11-21 极速模式（用户要求加快）：离线 + 构建缓存 + 4 worker。
#   --offline：依赖全在本地缓存里，跳过所有网络校验，省掉几十秒的"检查更新"；
#   如果哪天换了依赖，去掉这个参数再跑一次，否则会报依赖找不到。
ARGS=(:app:assembleRelease --no-daemon --console=plain --offline --build-cache
      --max-workers=1)
if [ "${1:-}" = "--clean" ]; then ARGS=(clean "${ARGS[@]}"); fi

# 这里必须让失败直接冒出来：不加 || true
"$GRADLE" -g "$GRADLE_HOME_CACHE" -p "$PROJ" "${ARGS[@]}" 2>&1 | tee /tmp/mimu_build.log | \
  grep -E "^e:|BUILD|FAILURE|^> Task .*FAILED|daemon disappeared" || true

if ! grep -q "BUILD SUCCESSFUL" /tmp/mimu_build.log; then
  echo "✗ 构建失败，已停止（不会把旧包装上去）"
  exit 1
fi
[ -f "$UNSIGNED" ] || { echo "✗ 没有 unsigned 产物"; exit 1; }

echo "── 2/4 签名 ──"
rm -f "$SIGNED"
"$BT/apksigner.bat" sign \
  --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --ks-key-alias "$KS_ALIAS" \
  --out "$SIGNED" "$UNSIGNED"
"$BT/apksigner.bat" verify --print-certs "$SIGNED" 2>&1 | grep "SHA-256" || true

echo "── 3/4 产物 ──"
ls -lh "$SIGNED"
echo "$SIGNED"
