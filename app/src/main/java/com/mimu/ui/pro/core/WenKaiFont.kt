package com.mimu.ui.pro.core

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * WenKaiFont —— 霞鹜文楷（楷体）的按需下载与缓存。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要下载，而不是塞进 APK
 * ══════════════════════════════════════════════════════════════════════
 *  文楷的完整字重单文件约 26 MB，比整个模块 dex 还大。为了几个标题把安装包
 *  撑大三成不值得，而且这块表平时并不总有网 —— 所以做成"联网时静默下一份，
 *  下完就长期留在私有目录"，装的时候不背这个包袱。
 *
 * ★ 为什么不放 assets 而放 filesDir：
 *   字体是 Later 才可能替换的资源（换版本、换字重），放私有目录可以直接替换；
 *   assets 里的东西要动就得重新发版。
 *
 * ★ 只在**标题层**生效：
 *   应用里的正文大量用 BasicText 画，它不读 LocalTextStyle，
 *   全局换字体得逐处改样式 —— 那是大面积改动，风险比收益大。
 *   标题是"看一眼就能感到不同"的地方，先在这里落地。
 */
object WenKaiFont {

    /**
     * 下载源，按顺序尝试。
     *
     * ★ 为什么不是只留官方直链：实测直连 GitHub 在这台表上只有几 KB/s，
     *   26 MB 要下近一个半小时；前面两个镜像同一个文件能到几百 KB/s。
     *   镜像都不通了再回官方，慢总比没有强。
     */
    private val URLS = listOf(
        "https://ghfast.top/https://github.com/lxgw/LxgwWenKai/releases/download/v1.530/LXGWWenKai-Regular.ttf",
        "https://gh-proxy.com/https://github.com/lxgw/LxgwWenKai/releases/download/v1.530/LXGWWenKai-Regular.ttf",
        "https://github.com/lxgw/LxgwWenKai/releases/download/v1.530/LXGWWenKai-Regular.ttf"
    )

    /** 小于这个体积视为下载不完整（完整文件约 26 MB）。 */
    private const val MIN_BYTES = 8L * 1024 * 1024

    @Volatile private var cached: FontFamily? = null
    @Volatile private var downloading = false

    private fun file(ctx: Context) = File(File(ctx.filesDir, "fonts"), "LXGWWenKai-Regular.ttf")

    /** 已下好可用？ */
    fun ready(ctx: Context): Boolean {
        val f = file(ctx)
        return f.exists() && f.length() > MIN_BYTES
    }

    /**
     * 取字体族；没准备好就返回 null（调用方回落到原来的字体，绝不阻塞首帧）。
     *
     * ★ 结果做静态缓存：Compose 每帧都可能问一次，
     *   每次新建 FontFamily 会让字体引擎反复做一次文件映射，白掉帧。
     */
    fun familyOrNull(ctx: Context): FontFamily? {
        cached?.let { return it }
        if (!ready(ctx)) return null
        return runCatching {
            FontFamily(Font(file(ctx))).also { cached = it }
        }.getOrNull()
    }


    /** 字体是否已就绪（给界面显示状态用）。 */
    fun isReady(ctx: Context): Boolean = ready(ctx)

    /** 已就绪时的本地文件路径；未就绪返回 null。 */
    fun localPath(ctx: Context): String? = if (ready(ctx)) file(ctx).absolutePath else null

    /**
     * 把字体复制到公共下载目录，方便在别的应用/桌面上用。
     *
     * ★ 为什么复制而不是让系统直接读应用私有目录：
     *   filesDir 下的文件只有本应用能读，别的程序拿不到；
     *   公共目录（Download/MIMUPro）才能在文件管理器里看到、拷走。
     */
    fun saveToDownloads(ctx: Context): String? {
        if (!ready(ctx)) return null
        return runCatching {
            val dir = java.io.File(
                android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                ),
                "MIMUPro"
            )
            dir.mkdirs()
            val out = java.io.File(dir, "LXGWWenKai-Regular.ttf")
            file(ctx).copyTo(out, overwrite = true)
            out.absolutePath
        }.getOrNull()
    }

    /**
     * 从下载目录导入一份字体（已存在就跳过联网下载）。
     *
     * ★ 为什么要这条路：直连 GitHub 在这类设备上只有几 KB/s，
     *   26 MB 能下很久。把文件放进 下载/ 再打开应用，一秒就能用上；
     *   也顺带支持"自己换一份字重"的用法。
     *
     * 选这个文件名是为了和「保存到本地」产出的名字对齐：
     * 从本机导出一份、换台设备再导入，名字不用改。
     */
    private fun importFromDownloads(ctx: Context): Boolean {
        return runCatching {
            val pub = java.io.File(
                android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                ),
                "LXGWWenKai-Regular.ttf"
            )
            if (!pub.exists() || pub.length() <= MIN_BYTES) return false
            val dst = file(ctx)
            dst.parentFile?.mkdirs()
            pub.copyTo(dst, overwrite = true)
            cached = null
            true
        }.getOrDefault(false)
    }

    /**
     * 联网时静默下载（幂等，可重复调用）。
     *
     * 失败不抛、不提示：字体是锦上添花的东西，下载失败不该打断任何人。
     * 下一次启动会再试。
     */
    fun ensure(ctx: Context) {
        if (ready(ctx) || downloading) return
        // 本地已有现成的就先用本地，省掉一次几十兆的下载
        if (importFromDownloads(ctx)) return
        downloading = true
        Thread({
            try {
                val dir = file(ctx).parentFile
                dir?.mkdirs()
                val tmp = File(dir, "LXGWWenKai-Regular.ttf.part")
                for (url in URLS) {
                    var ok = false
                    try {
                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15_000
                            readTimeout = 30_000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "MIMUPro")
                        }
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.use { input ->
                                tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                            }
                            ok = tmp.length() > MIN_BYTES
                        }
                        conn.disconnect()
                    } catch (_: Throwable) {
                    }
                    if (ok) break
                    tmp.delete()
                }
                if (tmp.length() > MIN_BYTES) {
                    // 先写临时文件再改名：中途断网不会留下一个"看起来存在"的半截字体
                    if (file(ctx).exists()) file(ctx).delete()
                    tmp.renameTo(file(ctx))
                    cached = null
                    // 下好就立刻换成全局字族，不用等下次启动
                    KaiTypeface.apply(ctx)
                } else {
                    tmp.delete()
                }
            } catch (_: Throwable) {
            } finally {
                downloading = false
            }
        }, "wenkai-dl").start()
    }
}
