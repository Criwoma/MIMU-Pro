package com.mimu.ui.pro.core

import android.content.Context
import java.io.File

/**
 * IosMotionModule —— 「MIMU iOS 动效」Magisk 模块的**安装 / 卸载 / 状态**。
 *
 * ★ 为什么这个模块要由 App 来装，而不是让用户自己刷 zip：
 *   用户装的是 MIMU Pro 这个 App，不是刷机玩家。所以模块本体（一个签好名的
 *   RRO APK + module.prop + service.sh）直接**打进 App 的 assets**，
 *   App 用 root 把它写进 /data/adb/modules/mimu_ios_motion/，
 *   用户只需要点一下「安装」再重启 —— 和「快充加速」那种 App 内开关同一体验。
 *
 * ★ 为什么要签名（这是实测踩出来的坑）：
 *   未签名的 RRO 会被 PackageManager 直接丢弃 —— idmap 会生成、
 *   overlays.list 里有记录，但 `pm` 里查不到包，OMS 的 PackageInfo 缓存里也没有它，
 *   `cmd overlay list` 永远看不到，表现就是「模块装了怎么没效果」。
 *   所以 assets 里放的是**已经用 apksigner 签过名**的那一份。
 *
 * ★ 为什么放在 system/vendor/overlay 而不是 system/overlay：
 *   这台机器的系统镜像里没有 /system/overlay 目录，Magisk 只替换已存在的路径；
 *   /vendor/overlay 一直存在，厂商自己的 framework-res RRO 就放在那儿。
 *
 * 安装后需要**重启**才会生效：静态 overlay 是开机时由 OverlayManagerService 扫描并启用的。
 */
object IosMotionModule {

    const val MOD_ID = "mimu_ios_motion"

    /** Magisk 模块目录。 */
    const val MOD_DIR = "/data/adb/modules/$MOD_ID"

    /** overlay APK 在模块内的相对路径（与 build.py 的打包路径保持一致）。 */
    const val OVERLAY_REL = "system/vendor/overlay/IosMotion.apk"

    /** assets 里的子目录。 */
    private const val ASSET_DIR = "iosmotion"
    private const val ASSET_APK = "$ASSET_DIR/IosMotion.apk"
    private const val ASSET_PROP = "$ASSET_DIR/module.prop"
    private const val ASSET_SERVICE = "$ASSET_DIR/service.sh"

    /** overlay 在系统里注册用的包名（RRO 的 manifest package）。 */
    private const val OVERLAY_PKG = "com.mimu.iosmotion"

    // ---------------- 状态 ----------------

    /** 模块文件是否已经落到 /data/adb/modules 下。 */
    fun isInstalled(): Boolean = File("$MOD_DIR/$OVERLAY_REL").exists()

    /** 模块是否被 Magisk 手动停用（存在 disable 标记文件）。 */
    fun isDisabled(): Boolean = File("$MOD_DIR/disable").exists()

    /** 已安装且没被停用。 */
    fun isActive(): Boolean = isInstalled() && !isDisabled()

    /**
     * 系统是否真的把 overlay 启用了。
     * 这是**最终判据**：文件在 ≠ 生效，只有 `cmd overlay list` 里出现
     * `[x] com.mimu.iosmotion` 才说明 OverlayManagerService 已经接管。
     * 只能在后台线程调用（会起一个 su 进程）。
     */
    fun isOverlayEnabled(): Boolean {
        val out = Root.execAndWait("cmd overlay list")
        return out.contains(OVERLAY_PKG)
    }

    // ---------------- 安装 / 卸载 ----------------

    /**
     * 安装模块：把 assets 里的文件写进 /data/adb/modules/mimu_ios_motion/。
     *
     * @param onDone (成功?, 说明) —— 回调在主线程。
     */
    fun install(c: Context, onDone: (Boolean, String) -> Unit) {
        Thread {
            val result = runCatching {
                // 1) 先把 assets 落到 App 自己的 cache（App 有写权限，root 再去取）
                val cache = c.cacheDir
                val apkTmp = File(cache, "IosMotion.apk")
                val propTmp = File(cache, "module.prop")
                val svcTmp = File(cache, "service.sh")
                c.assets.open(ASSET_APK).use { ins -> apkTmp.outputStream().use { ins.copyTo(it) } }
                c.assets.open(ASSET_PROP).use { ins -> propTmp.inputStream().let { propTmp.writeBytes(it.readBytes()) } }
                c.assets.open(ASSET_SERVICE).use { ins -> svcTmp.writeBytes(ins.readBytes()) }

                // 2) 让 root 把文件搬到 Magisk 模块目录
                val cmd = """
                    M=$MOD_DIR
                    rm -rf ${'$'}M
                    mkdir -p ${'$'}M/system/vendor/overlay
                    cp ${apkTmp.absolutePath} ${'$'}M/$OVERLAY_REL
                    cp ${propTmp.absolutePath} ${'$'}M/module.prop
                    cp ${svcTmp.absolutePath} ${'$'}M/service.sh
                    chmod 755 ${'$'}M ${'$'}M/system ${'$'}M/system/vendor ${'$'}M/system/vendor/overlay
                    chmod 644 ${'$'}M/$OVERLAY_REL
                    chmod 755 ${'$'}M/service.sh
                    chmod 644 ${'$'}M/module.prop
                    rm -f ${'$'}M/disable ${'$'}M/remove
                    ls -l ${'$'}M/system/vendor/overlay
                """.trimIndent()
                val out = Root.execAndWait(cmd)
                if (!out.contains("IosMotion.apk")) {
                    throw IllegalStateException("写入失败：${out.take(200)}")
                }
                // 3) 清理临时文件
                apkTmp.delete(); propTmp.delete(); svcTmp.delete()
                true
            }
            val ok = result.getOrDefault(false)
            val msg = when {
                !ok -> "安装失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                else -> "已安装，重启后生效"
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(ok, msg) }
        }.start()
    }

    /**
     * 卸载模块：删掉整个模块目录，重启后系统动画恢复原样。
     * （system 分区从未被改动过，删模块即完全回滚。）
     */
    fun uninstall(onDone: (Boolean, String) -> Unit) {
        Thread {
            val out = Root.execAndWait("rm -rf $MOD_DIR; ls -d $MOD_DIR 2>/dev/null || echo GONE")
            val ok = out.contains("GONE")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                onDone(ok, if (ok) "已卸载，重启后恢复系统原生动画" else "卸载失败：${out.take(160)}")
            }
        }.start()
    }
}
