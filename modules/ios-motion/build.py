#!/usr/bin/env python3
# ============================================================================
#  build.py —— 打包「MIMU iOS 动效」Magisk 模块
#
#  产物：modules/ios-motion/build/MIMU-iOS-Motion.zip
#  组成：module.prop + system/overlay/IosMotion.apk（RRO 覆盖 android 的 anim 资源）
#
#  为什么用 RRO 而不是改 framework-res.apk：
#    ① 不用重打包 system 里的 APK，卸载模块即完全恢复，风险最低；
#    ② 只覆盖 anim/*.xml 这几个资源，不碰代码，系统其余动画保持原样；
#    ③ 这台机器的 /vendor/overlay 本来就有一个 framework-res 的 RRO，
#       说明本 ROM 的 OverlayManagerService 正常工作。
#
#  用法：python modules/ios-motion/build.py
# ============================================================================
import os
import shutil
import subprocess
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "build")
AAPT2 = r"D:/DevTools/android/android-sdk/build-tools/36.0.0/aapt2.exe"
JAR = r"D:/DevTools/android/android-sdk/platforms/android-36/android.jar"


def run(cmd):
    print("  $", " ".join(os.path.basename(c) if i == 0 else c for i, c in enumerate(cmd)))
    r = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if r.returncode != 0:
        print(r.stdout)
        print(r.stderr)
        raise SystemExit(f"✗ 失败：{cmd[0]}")
    return r.stdout


def main():
    if not os.path.isfile(AAPT2):
        raise SystemExit(f"✗ 找不到 aapt2：{AAPT2}")
    if not os.path.isfile(JAR):
        raise SystemExit(f"✗ 找不到 android.jar：{JAR}")

    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(OUT, exist_ok=True)

    # 1) 编译资源
    compiled = os.path.join(OUT, "compiled.zip")
    run([AAPT2, "compile", "--dir", os.path.join(HERE, "overlay", "res"), "-o", compiled])

    # 2) 链接成 RRO APK（不需要签名：静态 overlay 走 /system 不需签名校验）
    apk = os.path.join(OUT, "IosMotion.apk")
    run([
        AAPT2, "link",
        "-o", apk,
        "-I", JAR,
        "--manifest", os.path.join(HERE, "overlay", "AndroidManifest.xml"),
        "--auto-add-overlay",
        compiled,
    ])

    # 2.5) ★ 必须签名，否则 PackageManager 在解析阶段直接丢弃这个包：
    #      实测 unsigned 的 RRO 会被扫到、idmap 也会生成，但 `pm` 里查不到包，
    #      OMS 的 PackageInfo 缓存里也没有它，`cmd overlay list` 永远空 —— 表现就是
    #      「模块装了怎么没效果」。AOSP 构建出来的 RRO 也是用平台密钥签过的。
    apksigner = os.path.join(os.path.dirname(AAPT2), "apksigner.bat")
    keystore = os.path.join(HERE, "keys", "overlay.jks")
    if os.path.isfile(apksigner) and os.path.isfile(keystore):
        run([
            apksigner, "sign",
            "--ks", keystore,
            "--ks-pass", "pass:mimupro",
            "--key-pass", "pass:mimupro",
            "--ks-key-alias", "overlay",
            apk,
        ])
    else:
        print("  ! 跳过签名（缺 apksigner 或 keys/overlay.jks）—— 模块大概率不会生效")

    # 3) 组装 Magisk 模块目录
    stage = os.path.join(OUT, "stage")
    # ★ 放 /vendor/overlay 而不是 /system/overlay：
    #   这台机器的系统镜像里**没有** /system/overlay 目录，Magisk 只会替换已存在的
    #   路径，新建的目录不会被挂载出来（实测 /system/overlay 一直不存在）；
    #   而 /vendor/overlay 一直存在，厂商自己的 framework RRO 就放在那里。
    os.makedirs(os.path.join(stage, "system", "vendor", "overlay"), exist_ok=True)
    shutil.copy(os.path.join(HERE, "module.prop"), stage)
    shutil.copy(apk, os.path.join(stage, "system", "vendor", "overlay", "IosMotion.apk"))
    for extra in ("service.sh", "customize.sh", "post-fs-data.sh"):
        p = os.path.join(HERE, extra)
        if os.path.isfile(p):
            shutil.copy(p, stage)

    # 4) 打 zip（用 Python 的 zipfile，避免依赖系统的 zip 命令）
    zpath = os.path.join(OUT, "MIMU-iOS-Motion.zip")
    with zipfile.ZipFile(zpath, "w", zipfile.ZIP_DEFLATED) as z:
        for root, _, files in os.walk(stage):
            for f in files:
                full = os.path.join(root, f)
                rel = os.path.relpath(full, stage)
                z.write(full, rel)

    size = os.path.getsize(zpath) / 1024
    print(f"\n✓ {zpath}  ({size:.0f} KB)")
    print(f"✓ RRO: {apk}  ({os.path.getsize(apk)/1024:.0f} KB)")
    print("\n安装：Magisk / Vector 管理器里刷入这个 zip，然后重启。")
    print("回滚：删掉模块 + 重启即可，system 分区没有被改动。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
