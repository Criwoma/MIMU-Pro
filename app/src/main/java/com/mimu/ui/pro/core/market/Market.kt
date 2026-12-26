package com.mimu.ui.pro.core.market

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.mimu.ui.pro.core.Root
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * 市场数据层。
 *
 * ★ 三条数据来源，按优先级：
 *   ① 远端清单（自己搭的后台 / 任意静态 JSON / 蓝奏云解析后的直链）
 *   ② 本地缓存（上一次成功拉取的结果，离线也能看）
 *   ③ 内置清单（assets/market.json，只有几条引导条目）
 *
 * ★ 为什么不做「应用内直接改市场」：手表上编辑 JSON 不现实。
 *   清单与安装包统一由 Cloudflare Pages 高级模式后端（mimu-market，绑定 KV 命名空间）托管，数据存放在 KV 空间，
 *   投稿、审核、上下架都通过同一套后端接口完成（2026-12-18 起不再依赖 GitHub 市场仓库）。
 *   App 里只负责「看 + 装」。
 *
 * ★ 下载与安装：
 *   · 下载走 HttpURLConnection 流式写盘，回调百分比；
 *   · 有 sha256 就校验，不一致直接删文件；
 *   · 安装优先 root 静默（pm install -r -d），失败才给出提示。
 *     没有用 ACTION_VIEW + Uri.fromFile —— targetSdk 24+ 会抛 FileUriExposedException。
 */
data class MarketItem(
    val id: String,
    val name: String,
    val summary: String,
    val version: String = "",
    val sizeKb: Int = 0,
    val category: String = "工具",
    val url: String = "",
    /** apk = 直链安装包；link = 普通网页（用浏览器打开） */
    val type: String = "apk",
    val sha256: String = "",
    val author: String = "",
    /** 一个字符或 emoji，手表上比远程图标省事也更稳 */
    val icon: String = "",
    val updatedAt: Long = 0L
) {
    val sizeText: String
        get() = when {
            sizeKb <= 0 -> ""
            sizeKb < 1024 -> "$sizeKb KB"
            else -> String.format("%.1f MB", sizeKb / 1024f)
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("summary", summary)
        put("version", version)
        put("sizeKb", sizeKb)
        put("category", category)
        put("url", url)
        put("type", type)
        put("sha256", sha256)
        put("author", author)
        put("icon", icon)
        put("updatedAt", updatedAt)
    }

    companion object {
        fun from(o: JSONObject): MarketItem? {
            val id = o.optString("id").ifBlank { o.optString("name") }
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) return null
            return MarketItem(
                id = id,
                name = name,
                summary = o.optString("summary"),
                version = o.optString("version"),
                sizeKb = o.optInt("sizeKb", 0),
                category = o.optString("category").ifBlank { "工具" },
                url = o.optString("url"),
                type = o.optString("type").ifBlank { "apk" },
                sha256 = o.optString("sha256"),
                author = o.optString("author"),
                icon = o.optString("icon"),
                updatedAt = o.optLong("updatedAt", 0L)
            )
        }
    }
}

object Market {

    /**
     * 数据源（2026-12-18 收敛为两个）。
     *
     * ★ 两个源的区别：
     *   SRC_GITHUB —— 官方源：自建 Cloudflare Worker（mimu-market），清单、安装包、投稿状态同域提供
     *   SRC_CUSTOM —— 使用者自填地址（自建清单或第三方 JSON）
     *
     * ★ SRC_MIRROR 已废弃：GitHub 镜像前缀随源仓下线一并移除，旧配置读到它时归一到官方源。
     * 常量沿用旧名 SRC_BUILTIN 的语义位置（值为 0），避免已有配置失效。
     */
    const val SRC_GITHUB = 0
    const val SRC_MIRROR = 1
    const val SRC_CUSTOM = 2

    /** 兼容旧代码/配置：原来的"内置清单"现在指官方源。 */
    const val SRC_BUILTIN = SRC_GITHUB
    const val SRC_REMOTE = SRC_CUSTOM

    /**
     * 市场托管域（Cloudflare Pages 高级模式 `_worker.js` + KV，2026-12-19 上线）。
     *
     * ★ 市场整条链路都在 Cloudflare：清单、APK、待审队列、被拒记录全部在 KV 空间里，
     *   后端脚本同时提供公开读取接口与投稿接口；不再从 GitHub 仓库拉取或写入任何内容。
     *     · /market/market.json —— 清单（KV 原样返回 + 60s 边缘缓存）
     *     · /market/apk/        —— 安装包（KV 二进制 + 24h 边缘缓存）
     *     · /market/status      —— 投稿状态快照（待审 / 被拒 / 已上架）
     *     · POST /market/submit —— 应用内投稿（见 MarketSubmit）
     *
     * 为什么不用 workers.dev：该域名在部分网络会被 DNS 投毒并重置 TLS，设备根本连不上；
     * pages.dev 实测可达，且 Pages 高级模式能直接绑定同一个 KV 命名空间，接口与数据完全不变。
     */
    const val WORKER_BASE = "https://mimu-market.pages.dev"

    /**
     * 旧版清单里的 GitHub raw 前缀（2026-12-18 前的历史地址）。
     * 只用于把设备上尚存的旧缓存清单改写到 Worker 域，不再发起任何 GitHub 请求。
     */
    private const val LEGACY_RAW_PREFIX =
        "https://raw.githubusercontent.com/Criwoma/MIMU-Market/main/"

    /** 官方源的实际地址：Cloudflare 市场后端的清单接口。 */
    private fun officialUrl(): String =
        WORKER_BASE.trimEnd('/') + "/market/market.json"

    /** 兼容旧调用：官方源地址即 Worker 清单地址。 */
    val SUBMIT_URL: String get() = officialUrl()

    /** 按当前源给出清单地址；自定义源返回使用者填的地址。 */
    fun resolvedUrl(c: Context): String = when (source(c)) {
        SRC_CUSTOM -> remoteUrl(c)
        else -> officialUrl()
    }

    private const val PREF = "market"
    private const val KEY_SOURCE = "source"
    private const val KEY_URL = "url"
    private const val KEY_CACHE = "cache_json"

    private const val UA = "MIMUPro/3.2 (Android)"

    private val pool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "mimu-market").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    /** 3.1.2：下载暂停开关。暂停时下载线程原地停住，不丢已下载的字节，继续后接着读。 */
    @Volatile
    private var paused = false

    fun isPaused(): Boolean = paused

    fun pauseDownload() {
        paused = true
    }

    fun resumeDownload() {
        paused = false
    }

    /** 返回切换后的状态：true = 已暂停，false = 继续下载。 */
    fun togglePause(): Boolean {
        paused = !paused
        return paused
    }

    // ------------------------------------------------------------------
    //  数据源配置
    // ------------------------------------------------------------------

    fun source(c: Context): Int {
        val v = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_SOURCE, SRC_BUILTIN)
        // ★ 2026-12-18：旧的「GitHub 镜像加速」已随源仓下线移除，旧配置归一到官方源
        return if (v == SRC_MIRROR) SRC_GITHUB else v
    }

    fun remoteUrl(c: Context): String =
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_URL, "").orEmpty()

    fun setSource(c: Context, source: Int, url: String = remoteUrl(c)) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putInt(KEY_SOURCE, source)
            .putString(KEY_URL, url)
            .apply()
    }

    // ------------------------------------------------------------------
    //  读取
    // ------------------------------------------------------------------

    /**
     * ★ 2026-12-18 按需求移除内置清单兜底：远端不可用时不再展示一份打包在包里的旧清单，
     *   而是由 refresh 明确返回「仓库不可用」，避免把内置示例当成线上仓库内容。
     */

    /** 上次成功拉取的缓存。 */
    fun cached(c: Context): List<MarketItem>? = try {
        val txt = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_CACHE, null) ?: return null
        parse(txt).takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    /** 当前应展示的列表：只有上次成功拉取的缓存，没有就为空（界面显示仓库不可用/空态）。 */
    fun load(c: Context): List<MarketItem> = cached(c) ?: emptyList()

    fun parse(txt: String): List<MarketItem> = try {
        val root = JSONObject(txt)
        val arr = root.optJSONArray("items") ?: JSONArray(txt)
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { MarketItem.from(it) }
        }
    } catch (_: Throwable) {
        emptyList()
    }

    /**
     * 「目录源」：地址给的不是 JSON，而是一个**列出了 .apk 链接的页面**时，直接从页面里扫条目。
     *
     * ★ 为什么要这个（2026-11-14 加）：
     *   使用者最省事的做法是把 APK 丢到一个静态目录（自己的服务器目录列表、GitHub Release 页、
     *   任意列出 .apk 链接的目录页），而不是手写一份清单 JSON。
     *   蓝奏云那条路不行（只存文件、还有 JS 反爬，见 Lanzou.kt），走「静态目录」才是正解。
     *   这里只认 href 里的 .apk，不执行页面脚本，也不跟随目录外的路径。
     *
     * 已知取舍：拿不到「简介」和图标，摘要就用包名/文件名 + 大小；这不影响下载安装。
     */
    fun parseLinks(html: String, baseUrl: String): List<MarketItem> {
        val out = LinkedHashMap<String, MarketItem>()
        // ★ 先把所有 href 捞出来再判断「路径是否以 .apk 结尾」，而不是把 .apk 写进正则：
        //   GitHub Release / CDN 的链接常带 ?v=2、#frag 这类尾巴，写进正则就会漏掉。
        val re = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        re.findAll(html).forEach { m ->
            val raw = m.groupValues[1].trim()
            if (raw.isEmpty()) return@forEach
            // 片段（#...）对服务器没意义，直接丢掉；查询串要保留（有些 CDN 靠它鉴权）
            val noFrag = raw.substringBefore('#')
            val pathOnly = noFrag.substringBefore('?')
            if (!pathOnly.endsWith(".apk", ignoreCase = true)) return@forEach

            val url = absoluteUrl(baseUrl, noFrag)
            if (url.isBlank()) return@forEach
            if (out.containsKey(url)) return@forEach

            val file = pathOnly.substringAfterLast('/')
            val title = file.removeSuffix(".apk").removeSuffix(".APK")
                // 文件名里的下划线/短横线换成空格，看起来像应用名
                .replace('_', ' ').replace('-', ' ').trim()
                .ifEmpty { file }
            out[url] = MarketItem(
                id = url,
                name = title,
                summary = "目录自动发现 · $file",
                version = "",
                category = "目录",
                type = "apk",
                url = url,
                author = "",
                icon = title.take(1).uppercase()
            )
        }
        return out.values.toList()
    }

    /** 把页面里的相对链接补成绝对地址；页面本身是目录（以 / 结尾）时按目录拼。 */
    private fun absoluteUrl(base: String, href: String): String = try {
        when {
            // ★ 2026-11-29 安全：清单里如果给的是 http，一律升级成 https 再下载，
            //   不给明文链路留口子（中间人换包 = 装进一个假应用）。
            href.startsWith("http://", true) || href.startsWith("https://", true) ->
                href.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
            href.startsWith("//") -> "https:" + href
            href.startsWith("/") -> {
                val root = Regex("""^(https?://[^/]+)""").find(base)?.groupValues?.get(1).orEmpty()
                root + href
            }
            else -> {
                val dir = if (base.endsWith("/")) base else base.substringBeforeLast('/', base) + "/"
                dir + href
            }
        }
    } catch (_: Throwable) {
        ""
    }

    // ------------------------------------------------------------------
    //  刷新
    // ------------------------------------------------------------------

    fun refresh(c: Context, cb: (Boolean, String, List<MarketItem>) -> Unit) {
        // ★ 2026-12-18：清单只走官方 Worker（或使用者自填的自定义地址），不再拼接 GitHub 镜像/旧位置。
        //   官方源不可用时统一报「仓库不可用」，不退回任何内置清单。
        val src = source(c)
        val candidates: List<String> = when (src) {
            SRC_CUSTOM -> listOf(remoteUrl(c)).filter { it.isNotBlank() }
            else -> listOf(officialUrl())
        }
        if (candidates.isEmpty()) {
            cb(false, "自定义源还没填地址：先在市场页里设置", load(c))
            return
        }
        pool.execute {
            var txt: String? = null
            var used = ""
            for (u in candidates) {
                val t = httpGet(u)
                if (!t.isNullOrBlank()) { txt = t; used = u; break }
                android.util.Log.w("MIMUPro/Market", "拉取失败：" + u)
            }
            val text = txt
            if (text.isNullOrBlank()) {
                main.post { cb(false, "仓库不可用", load(c)) }
                return@execute
            }
            // 先按 JSON 清单解析；不是 JSON 就当成「APK 目录页」扫链接（自定义目录源）
            val isJson = text.trimStart().startsWith("{") || text.trimStart().startsWith("[")
            val list = if (isJson) parse(text) else parseLinks(text, used)
            if (list.isEmpty()) {
                main.post {
                    cb(
                        false,
                        if (isJson) "仓库不可用：清单为空或格式不对" else "这个地址里没找到安装包链接：要么填清单 JSON，要么填列出了安装包的目录页",
                        load(c)
                    )
                }
                return@execute
            }
            // 目录源也有缓存价值；但只在是 JSON 时缓存原文（HTML 缓存下来没意义且会长）
            if (isJson) {
                c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CACHE, text).apply()
            }
            val hint = if (isJson) "已更新 ${list.size} 项" else "目录扫描：找到 ${list.size} 个安装包"
            main.post { cb(true, hint, list) }
        }
    }

    fun clearCache(c: Context) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .remove(KEY_CACHE).apply()
    }

    // ------------------------------------------------------------------
    //  下载 / 安装
    // ------------------------------------------------------------------

    /**
     * 把清单里的下载地址解析成真正的 URL。
     *
     * 清单里的 APK 地址现在是 Worker 相对路径（/market/apk/<file>），统一补上 WORKER_BASE；
     * 旧缓存清单里若还留着 GitHub raw 绝对地址，也改写到 Worker 域（源仓已不再托管文件）。
     * 已经是完整外链（第三方直链等）的原样返回。
     */
    private fun resolveDownloadUrl(raw: String): String {
        val u = raw.trim()
        val base = WORKER_BASE.trimEnd('/')
        return when {
            // 明文一律升级为 https
            u.startsWith("http://") || u.startsWith("https://") -> {
                val https = u.replaceFirst(Regex("^http://"), "https://")
                if (https.startsWith(LEGACY_RAW_PREFIX)) base + "/" + https.removePrefix(LEGACY_RAW_PREFIX)
                else https
            }
            u.startsWith("/") -> base + u
            else -> base + "/" + u
        }
    }

    fun download(
        c: Context,
        item: MarketItem,
        onProgress: (Int) -> Unit,
        onDone: (File?, String?) -> Unit
    ) {
        if (item.type != "apk") {
            onDone(null, "这不是安装包直链")
            return
        }
        if (item.url.isBlank()) {
            onDone(null, "这一条没有下载地址")
            return
        }
        paused = false
        pool.execute {
            val dir = File(c.cacheDir, "market").apply { mkdirs() }
            val safeId = item.id.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val f = File(dir, "$safeId.apk")
            var conn: HttpURLConnection? = null
            try {
                // ★ 2026-12-18：所有 APK 都由 Cloudflare Worker 提供，不再有 GitHub 镜像回退链；
                //   相对路径 / 旧 raw 地址都在 resolveDownloadUrl 里归一到 Worker 域。
                val fullUrl = resolveDownloadUrl(item.url)
                conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", UA)
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    paused = false
                    main.post { onDone(null, if (code == 404) "仓库不可用（文件不存在）" else "下载失败：HTTP $code") }
                    return@execute
                }
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    FileOutputStream(f).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        var last = -1
                        while (true) {
                            // 暂停：停在这里等继续，已写盘的数据保留，连接不重连
                            while (paused) {
                                try {
                                    Thread.sleep(50L)
                                } catch (_: InterruptedException) {
                                }
                            }
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0) {
                                val pct = (read * 100 / total).toInt().coerceIn(0, 100)
                                if (pct != last) {
                                    last = pct
                                    if (!paused) main.post { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                if (f.length() <= 0L) {
                    f.delete()
                    paused = false
                    main.post { onDone(null, "下载到 0 字节，可能被跳转页拦了") }
                    return@execute
                }
                if (item.sha256.isNotBlank() && !sha256(f).equals(item.sha256, true)) {
                    f.delete()
                    paused = false
                    main.post { onDone(null, "SHA-256 不一致，已删除（可能被篡改或没下完）") }
                    return@execute
                }
                paused = false
                main.post { onDone(f, null) }
            } catch (t: Throwable) {
                paused = false
                try {
                    f.delete()
                } catch (_: Throwable) {
                }
                main.post { onDone(null, "下载失败：${t.message ?: t.javaClass.simpleName}") }
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** 优先 root 静默安装；没有 root 就把文件路径交回去，由界面提示使用者。 */
    fun install(c: Context, apk: File, cb: (Boolean, String) -> Unit) {
        if (!apk.exists()) {
            cb(false, "文件不存在")
            return
        }
        Root.exec(
            "pm install -r -d '${apk.absolutePath}'",
            dedupKey = "market:install"
        ) { out ->
            val ok = out.contains("Success", true)
            if (ok) {
                cb(true, "已安装")
            } else {
                cb(
                    false,
                    "Root 安装失败：" + out.lineSequence()
                        .firstOrNull { it.isNotBlank() }?.take(120).orEmpty()
                )
            }
        }
    }

    // ------------------------------------------------------------------
    //  工具
    // ------------------------------------------------------------------

    fun httpGet(url: String, referer: String = ""): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                // ★ 2026-11-28：多线路重试后单次超时要收紧，否则两条线加起来等太久
                connectTimeout = 5000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
                if (referer.isNotBlank()) setRequestProperty("Referer", referer)
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { r ->
                r.readText()
            }
        } catch (_: Throwable) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    fun sha256(f: File): String = try {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Throwable) {
        ""
    }
}
