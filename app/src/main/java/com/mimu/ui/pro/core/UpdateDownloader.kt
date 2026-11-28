package com.mimu.ui.pro.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * UpdateDownloader —— 应用内下载更新包。
 *
 * ★ 2026-11-28 新增（用户要求）：
 *   原来检查到新版本只能「用浏览器打开下载页」，得跳出应用、再手动装。
 *   现在直接在应用内下载到缓存目录，完成后拉起系统安装器。
 *
 * 设计要点：
 *   - 单线程池：同一时间只下一个包，避免重复点击下出两个文件
 *   - 进度回调在主线程，UI 可以直接改 state
 *   - 下载完调 PackageInstaller（Android 8+ 需要 REQUEST_INSTALL_PACKAGES 权限）
 *   - 走多线路：GitHub releases 直链在国内也常超时，失败自动换 gh-proxy 镜像
 */
object UpdateDownloader {

    private const val TAG = "MIMUPro/Download"

    /** 下载线路前缀：直链失败就套镜像。 */
    private val MIRROR_PREFIX = "https://gh-proxy.com/"

    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mimu-update-dl").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var downloading = false

    fun isDownloading(): Boolean = downloading

    /**
     * 开始下载。
     *
     * @param url       APK 直链（通常是 GitHub release 的 browser_download_url）
     * @param fileName  保存的文件名，建议带版本号避免覆盖
     * @param onProgress 0..100，主线程回调
     * @param onDone    成功给 File，失败给原因
     */
    fun download(
        ctx: Context,
        url: String,
        fileName: String,
        onProgress: (Int) -> Unit,
        onDone: (File?, String?) -> Unit
    ) {
        if (downloading) {
            onDone(null, "已有一个下载在进行")
            return
        }
        downloading = true
        val app = ctx.applicationContext
        pool.execute {
            var lastErr: String? = null
            // 两条线路：原链接 → 镜像；任一成功就结束
            val candidates = if (url.startsWith("https://github.com/") || url.startsWith("https://objects.githubusercontent.com"))
                listOf(url, MIRROR_PREFIX + url)
            else listOf(url)

            for ((index, u) in candidates.withIndex()) {
                try {
                    val file = fetchTo(app, u, fileName, onProgress)
                    downloading = false
                    main.post { onDone(file, null) }
                    return@execute
                } catch (t: Throwable) {
                    lastErr = t.message ?: t.javaClass.simpleName
                    Log.w(TAG, "线路 ${index + 1} 失败：$u → $lastErr")
                    // 切线路时把进度归零，避免界面停在 30% 不动
                    main.post { onProgress(0) }
                }
            }
            downloading = false
            main.post { onDone(null, lastErr ?: "下载失败") }
        }
    }

    /** 单条线路：下载到 cacheDir 下的文件。 */
    private fun fetchTo(
        ctx: Context,
        url: String,
        fileName: String,
        onProgress: (Int) -> Unit
    ): File {
        val dir = File(ctx.cacheDir, "update").apply { if (!exists()) mkdirs() }
        val out = File(dir, fileName)
        if (out.exists()) out.delete()

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "MIMUPro-Updater")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val total = conn.contentLengthLong
            var read = 0L
            conn.inputStream.use { input ->
                FileOutputStream(out).use { fos ->
                    val buf = ByteArray(32 * 1024)
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = (read * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                main.post { onProgress(pct) }
                            }
                        }
                    }
                }
            }
            if (out.length() <= 0) throw IllegalStateException("下载到的文件是空的")
            return out
        } finally {
            conn.disconnect()
        }
    }

    /** 拉起系统安装器装这个 APK。 */
    fun install(ctx: Context, apk: File): String? {
        return try {
            val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", apk)
            } else {
                Uri.fromFile(apk)
            }
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(i)
            null
        } catch (t: Throwable) {
            Log.w(TAG, "install fail: ${t.message}")
            t.message ?: "无法拉起安装器（请检查「安装未知应用」权限）"
        }
    }

    /** 清理旧包，避免缓存目录堆积。 */
    fun clearCache(ctx: Context) {
        try {
            File(ctx.cacheDir, "update").listFiles()?.forEach { it.delete() }
        } catch (t: Throwable) {
            Log.w(TAG, "clearCache fail: ${t.message}")
        }
    }
}
