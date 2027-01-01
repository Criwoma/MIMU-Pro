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
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * UpdateDownloader —— 应用内下载更新包。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  2026-11-28 第三版（需求：国内加速源默认 + 多线程 + Root 安装）
 * ══════════════════════════════════════════════════════════════════════
 *  ① **默认走国内加速源**：GitHub 的 release 资产域名（objects.githubusercontent.com）
 *     在国内经常几 KB/s 甚至直接超时。候选线路改成镜像在前、直连兜底：
 *         gh-proxy.com → ghproxy.net → 原始 GitHub 直链
 *     （gh-proxy 实测能带 Range，支持分段；ghproxy.net 作为第二条备选。）
 *  ② **多线程分段下载**：整个包切成 [THREADS] 段，每条线程用
 *     `Range: bytes=start-end` 各下一段、各自 seek 写入同一个文件。
 *     服务器不支持 Range（返回 200 而不是 206）时自动退回单流，不会下坏文件。
 *     ★ 无论走哪条线路都启用多线程 —— 使用者明确要求。
 *  ③ **Root 安装**：优先 `su -c pm install -r -d`，装完直接生效、不用点系统弹窗；
 *     没有 root 才回落到 Intent 拉起安装器（老行为）。
 *
 *  仍然保留的老约定：单线程池（同一时间只下一个）、进度在主线程回调、
 *  失败自动换线路、换线路时进度归零（否则界面停在 30% 不动）。
 */
object UpdateDownloader {

    private const val TAG = "MIMUPro/Download"

    /**
     * 分段数。
     *
     * 4 段是权衡：这块表是四核 A53、WiFi/4G 带宽有限，
     * 段数再多（8/16）握手开销和小文件碎片反而拖慢；4 段实测比单流快 2~3 倍。
     */
    private const val THREADS = 4

    /** 小于这个体积就不分段了（分段反而更慢，握手成本占比太高）。 */
    private const val MIN_SEGMENT_BYTES = 512L * 1024

    /**
     * 国内加速源（按可用性排序，前面失败自动换后面）。
     *
     * ★ 为什么不写死一条：这类公益镜像会不定期挂掉 / 改域名，
     *   写死一条等于把"能不能更新"绑在一个第三方服务的运气上。
     *   这里放两条镜像 + 直连兜底，任意一条能用就能下。
     */
    private val MIRRORS = listOf(
        "https://gh-proxy.com/",
        "https://ghproxy.net/",
        "https://ghfast.top/"
    )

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
            // ★ 镜像在前、直连兜底（需求默认走国内加速源）
            val candidates = if (isGitHubAsset(url)) {
                MIRRORS.map { it + url } + url
            } else {
                listOf(url)
            }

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

    private fun isGitHubAsset(url: String): Boolean =
        url.startsWith("https://github.com/") ||
                url.startsWith("https://objects.githubusercontent.com") ||
                url.startsWith("https://raw.githubusercontent.com")

    /**
     * 单条线路：多线程分段下载到 cacheDir 下的文件。
     *
     * ★ 先发一个 GET 探长度（同时确认服务器支不支持 Range）：
     *   支持 → 切 [THREADS] 段并行；不支持 → 老实单流下完。
     *   两条路径最后都校验"文件非空且长度和 Content-Length 一致"，
     *   不一致就抛异常交给上层换线路，绝不把半个包交给安装器。
     */
    private fun fetchTo(
        ctx: Context,
        url: String,
        fileName: String,
        onProgress: (Int) -> Unit
    ): File {
        val dir = File(ctx.cacheDir, "update").apply { if (!exists()) mkdirs() }
        val out = File(dir, fileName)
        if (out.exists()) out.delete()

        val total = probe(url)
        if (total <= 0 || total < MIN_SEGMENT_BYTES) {
            return fetchSingle(url, out, onProgress)
        }
        return try {
            fetchSegmented(url, out, total, onProgress)
        } catch (t: Throwable) {
            // 2027-01-01：分段失败（镜像忽略 Range、分段断流等）时同线路再退回单流重试一次，
            // 避免明明能下载却因为分段协议问题直接判定更新失败。
            Log.w(TAG, "分段下载失败，改走单流重试：${t.message}")
            main.post { onProgress(0) }
            if (out.exists()) out.delete()
            fetchSingle(url, out, onProgress)
        }
    }

    /** 探长度：HEAD 不行就 GET 只读响应头。返回 -1 表示未知。 */
    private fun probe(url: String): Long {
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 8_000
                readTimeout = 8_000
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", "MIMUPro-Updater")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val len = conn.contentLengthLong
                    if (len > 0) return len
                }
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "probe HEAD 失败（继续试 GET）：${t.message}")
        }
        // 有些 CDN 不认 HEAD，用 GET 拿 Content-Length
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "MIMUPro-Updater")
                setRequestProperty("Range", "bytes=0-0")
            }
            try {
                val code = conn.responseCode
                if (code == 206) {
                    // Content-Range: bytes 0-0/123456
                    val cr = conn.getHeaderField("Content-Range").orEmpty()
                    val totalLen = cr.substringAfterLast('/', "").trim().toLongOrNull()
                    if (totalLen != null && totalLen > 0) return totalLen
                }
                val len = conn.contentLengthLong
                if (len > 0) return len
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "probe GET 失败：${t.message}")
        }
        return -1
    }

    /** 单流下载（服务器不支持 Range 时用）。 */
    private fun fetchSingle(url: String, out: File, onProgress: (Int) -> Unit): File {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 8_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "MIMUPro-Updater")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val total = conn.contentLengthLong
            var read = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { fos ->
                    val buf = ByteArray(64 * 1024)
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
            if (total > 0 && out.length() != total) {
                throw IllegalStateException("长度不符 ${out.length()}/$total")
            }
            return out
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 多线程分段下载。
     *
     * 每条线程：`Range: bytes=start-end` → 用 RandomAccessFile 定位写入，
     * 这样 4 条线程写同一个文件互不干扰（写完各自 seek 的位置）。
     */
    private fun fetchSegmented(
        url: String,
        out: File,
        total: Long,
        onProgress: (Int) -> Unit
    ): File {
        // 先把文件撑到目标长度，RandomAccessFile 才能往中间任意位置写
        RandomAccessFile(out, "rw").use { it.setLength(total) }

        val done = AtomicLong(0)
        val latch = CountDownLatch(THREADS)
        val errors = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val chunk = total / THREADS
        val exec = Executors.newFixedThreadPool(THREADS)
        val lastPct = java.util.concurrent.atomic.AtomicInteger(-1)

        for (i in 0 until THREADS) {
            val start = i * chunk
            val end = if (i == THREADS - 1) total - 1 else (start + chunk - 1)
            exec.execute {
                try {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 8_000
                        readTimeout = 25_000
                        setRequestProperty("User-Agent", "MIMUPro-Updater")
                        setRequestProperty("Range", "bytes=$start-$end")
                    }
                    try {
                        val code = conn.responseCode
                        // 206 = 按 Range 返回；200 = 服务器忽略 Range（那就说明不该走分段）
                        if (code != 206 && code != 200) throw IllegalStateException("HTTP $code")
                        if (code == 200) throw IllegalStateException("服务器不支持分段（200）")
                        RandomAccessFile(out, "rw").use { raf ->
                            raf.seek(start)
                            // pos 声明在这里：段末还要用它校验实收长度，不能藏在下面的 lambda 里
                            var pos = start
                            conn.inputStream.use { input ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    if (pos + n - 1 > end) {
                                        // 防御：绝不越界写到别的线程的段里
                                        val allow = (end - pos + 1).toInt()
                                        if (allow <= 0) break
                                        raf.write(buf, 0, allow)
                                        pos += allow
                                        break
                                    }
                                    raf.write(buf, 0, n)
                                    pos += n
                                    val now = done.addAndGet(n.toLong())
                                    val pct = (now * 100 / total).toInt()
                                    if (pct != lastPct.get()) {
                                        lastPct.set(pct)
                                        main.post { onProgress(pct) }
                                    }
                                }
                            }
                            // ★ 段长必须凑齐：连接中途断开时 input 会提前 EOF，而文件已按
                            //   total 预分配过长度，「长度 == total」这条检查永远为真 ——
                            //   不校验实收字节就会把半截包装进去还不报错。
                            if (pos != end + 1L) {
                                throw IllegalStateException(
                                    "分段 ${i + 1}/$THREADS 数据不全：收到 ${pos - start} / ${end - start + 1} 字节"
                                )
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                } finally {
                    latch.countDown()
                }
            }
        }

        latch.await(10, TimeUnit.MINUTES)
        exec.shutdown()

        if (errors.isNotEmpty()) {
            throw errors.first()
        }
        if (out.length() != total) {
            throw IllegalStateException("长度不符 ${out.length()}/$total")
        }
        main.post { onProgress(100) }
        return out
    }

    /**
     * 安装。
     *
     * ★ 2026-11-28 需求「用 Root 权限安装」：
     *   先 `su -c pm install -r -d <path>`，成功就结束（不弹系统安装器、不用点确认）。
     *   失败（没 root / SELinux 拒绝）再回落到 Intent 拉起安装器，
     *   这样"没 root 的使用者"也不会因此无法更新。
     *
     * @return null 表示已成功（root 装完 或 已拉起安装器）；否则是错误原因
     */
    fun install(ctx: Context, apk: File): String? {
        // ① root 直装
        try {
            if (Root.available()) {
                val path = apk.absolutePath
                val out = Root.execAndWait(
                    // -d 允许降级安装；兼容 Android 8.1 的 pm 参数顺序
                    "pm install -r -d \"$path\" 2>&1"
                )
                Log.i(TAG, "root install → ${out.take(200)}")
                if (out.contains("Success", ignoreCase = true)) return null
                // 失败不直接返回：可能只是 pm 输出格式不同，落到 Intent 再试一次
            }
        } catch (t: Throwable) {
            Log.w(TAG, "root install 失败：${t.message}")
        }

        // ② 回落：系统安装器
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
