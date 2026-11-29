package com.mimu.ui.pro.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import com.mimu.ui.pro.core.IslandCfg
import com.mimu.ui.pro.core.Root
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * IslandBg —— 灵动通知「自定义背景」的落地逻辑（三套界面共用）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要绕一圈写到 /data/local/tmp
 * ══════════════════════════════════════════════════════════════════════
 *  画背景的是 **SystemUI 进程**（uid 1000），它读不到
 *  `/data/data/com.mimu.ui.pro/...` 这种应用私有目录（660 + SELinux）。
 *  所以使用者选的图必须先复制到一个两个进程都能读的地方：
 *    `/data/local/tmp/mimu_island_bg.png`（0771 目录 + 0644 文件，
 *    shell 写入、system 可读，这是项目里验证过的通道）。
 *
 *  ★ 为什么用 root 拷而不直接 FileOutputStream：
 *    App 进程写 /data/local/tmp 会被 SELinux 拒绝（app_data_file → shell_data_file）。
 *    走 `su -c cp` 才有正确的标签。
 *
 *  ★ 图片先落 App 的 cache 再拷：Uri 是 content:// 的，su 读不到；
 *    先在 App 权限内读出来写成普通文件，再让 root 搬过去。
 */
object IslandBg {

    /** 从相册选一张图 → 复制给 SystemUI 用。 */
    fun importImage(ctx: Context, uri: Uri, onDone: (Boolean, String) -> Unit) {
        Thread {
            var ok = false
            var msg = ""
            try {
                val tmp = File(ctx.cacheDir, "island_bg_src.png")
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("读不到这张图片")
                if (tmp.length() <= 0) throw IllegalStateException("图片是空的")

                val dest = IslandCfg.BG_FILE
                // 先删掉旧的：某些 SELinux 配置下覆盖写会失败
                Root.execAndWait("rm -f $dest")
                val out = Root.execAndWait(
                    "cp \"${tmp.absolutePath}\" $dest; " +
                            "chmod 644 $dest; " +
                            "restorecon $dest 2>/dev/null; " +
                            "ls -l $dest"
                )
                ok = out.contains("mimu_island_bg.png")
                if (ok) {
                    // 告诉 SystemUI 侧去哪读（下次心跳生效）
                    Root.setProp(IslandCfg.P_BG_PATH, dest)
                    Root.setProp(IslandCfg.P_BG_ON, 1)
                    msg = "背景已更新"
                } else {
                    msg = "写入失败：" + out.take(120)
                }
                tmp.delete()
            } catch (t: Throwable) {
                msg = t.message ?: "选择背景失败"
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(ok, msg) }
        }.start()
    }

    /** 清除背景（回到纯色卡片）。 */
    fun clear(ctx: Context, onDone: (Boolean, String) -> Unit) {
        Thread {
            try {
                Root.execAndWait("rm -f ${IslandCfg.BG_FILE}")
            } catch (_: Throwable) {
            }
            Root.setProp(IslandCfg.P_BG_ON, 0)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                onDone(true, "已关闭背景")
            }
        }.start()
    }
}

/**
 * 选背景图的 launcher（Compose 侧）。
 *
 * 用法：`val pick = rememberIslandBgPicker(a) { ok, msg -> ... }` → `pick()`
 */
@Composable
fun rememberIslandBgPicker(
    a: com.mimu.ui.pro.MainActivity,
    onDone: (Boolean, String) -> Unit
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            IslandBg.importImage(a, uri) { ok, msg -> onDone(ok, msg) }
        }
    }
    return { launcher.launch("image/*") }
}

/** 供非 Compose 场景（比如后台任务）复用的空实现占位，避免误用。 */
@Suppress("unused")
private suspend fun noop() = withContext(Dispatchers.IO) { }
