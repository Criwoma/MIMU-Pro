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
 *   清单托管在仓库 market/market.json，通过后台管理页维护，
 *   手机填一下地址就能拉到。App 里只负责「看 + 装」。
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
     * 数据源（2026-11-27 改造：市场清单托管到 GitHub 仓库）。
     *
     * ★ 三个源的区别：
     *   SRC_GITHUB —— 直连 raw.githubusercontent.com，境外网络或代理正常时最快
     *   SRC_MIRROR —— 走 GitHub 镜像加速（前缀拼接），国内网络更稳
     *   SRC_CUSTOM —— 使用者自填地址（自建清单或第三方 JSON）
     *
     * 常量沿用旧名 SRC_BUILTIN 的语义位置（值为 0），避免已有配置失效。
     */
    const val SRC_GITHUB = 0
    const val SRC_MIRROR = 1
    const val SRC_CUSTOM = 2

    /** 兼容旧代码/配置：原来的"内置清单"现在指 GitHub 官方源。 */
    const val SRC_BUILTIN = SRC_GITHUB
    const val SRC_REMOTE = SRC_CUSTOM

    // ── 仓库与清单路径 ──
    private const val GH_OWNER = "Criwoma"
    private const val GH_REPO = "MIMU-Pro"
    private const val GH_BRANCH = "main"

    /**
     * 市场清单放在**独立公开仓库**（2026-12-05 迁出）。
     *
     * ★ 为什么拆出去：
     *   ① 清单是运营数据，跟代码发布节奏无关 —— 混在主仓库里，加一个条目就要动
     *      主仓库历史，应用还得等发版；
     *   ② 投稿要「外人能提、但删不了任何东西」：投稿人不碰仓库，只交表单，
     *      写清单的动作只发生在维护者本机。
     *
     * ★ 公开仓库的好处：读取就是普通 raw，不需要 token，也不依赖任何服务在跑。
     */
    private const val MARKET_REPO = "MIMU-Market"
    private const val MARKET_PATH = "market/market.json"

    /**
     * 投稿表单地址。
     *
     * ★ 投稿走仓库自带的 Issue 表单，不再需要另外部署一个服务：
     *   提交人用 GitHub 账号填表 → 维护者人工过目 → 通过才写进清单。
     *   少一个要维护的东西，也少一份要保管的密钥。
     */
    val SUBMIT_URL: String = "https://github.com/$GH_OWNER/$MARKET_REPO/issues/new?template=submit.yml"

    /** 清单仓库的 raw 根（相对链接按这个解析）。 */
    private const val RAW_BASE =
        "https://raw.githubusercontent.com/$GH_OWNER/$MARKET_REPO/$GH_BRANCH/"

    /** 旧位置：清单迁移前的地址，仅作为最后一道兜底。 */
    private const val LEGACY_RAW_BASE =
        "https://raw.githubusercontent.com/$GH_OWNER/$GH_REPO/$GH_BRANCH/"

    /**
     * Cloudflare Workers 市场托管域（2026-12-18 启用）。
     *
     * ★ 迁移原因：raw.githubusercontent.com 在国内经常超时，镜像前缀也会失效；
     *   市场清单与 APK 改由自建 Worker（mimu-market）在 Cloudflare 边缘统一提供：
     *     · /market/market.json —— 清单（Worker 从源仓拉取并改写下载地址到本域 + 边缘缓存）
     *     · /market/apk/        —— 安装包目录（同域代理 + 24h 边缘缓存）
     *   源仓仍是公开的 Criwoma/MIMU-Market，投稿与审核流程不变；
     *   若 Worker 不可达，下方候选列表会自动回退到 raw 直连与镜像前缀。
     */
    private const val WORKER_BASE = "https://mimu-market.prj180.workers.dev"

    /** 官方源的实际地址：优先 Worker 托管，未配置时回退 raw 直连。 */
    private fun officialUrl(): String =
        if (WORKER_BASE.isNotBlank()) WORKER_BASE.trimEnd('/') + "/market/market.json"
        else RAW_BASE + MARKET_PATH

    /**
     * GitHub 镜像加速前缀（2026-11 实测可用）。
     * 用法：前缀 + 完整 GitHub 链接，其余原样。
     * 第一个失效时换下一个即可 —— 顺序按国内实测速度排。
     */
    val MIRRORS = arrayOf(
        "https://ghfast.top/",
        "https://gh-proxy.com/",
        "https://ghproxy.net/"
    )

    /** 按当前源给出清单地址；自定义源返回使用者填的地址。 */
    fun resolvedUrl(c: Context): String = when (source(c)) {
        SRC_MIRROR -> MIRRORS[0] + RAW_BASE + MARKET_PATH
        SRC_CUSTOM -> remoteUrl(c)
        else -> officialUrl()
    }

    /** 把任意 GitHub 链接套上镜像前缀（市场里的 APK 下载链接也用它）。 */
    fun mirrorize(url: String, mirror: String = MIRRORS[0]): String =
        if (url.startsWith("https://github.com/") || url.startsWith("https://raw.githubusercontent.com/"))
            mirror + url else url

    private const val PREF = "market"
    private const val KEY_SOURCE = "source"
    private const val KEY_URL = "url"
    private const val KEY_CACHE = "cache_json"

    private const val UA = "MIMUPro/3.2 (Android)"

    private val pool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "mimu-market").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------------
    //  数据源配置
    // ------------------------------------------------------------------

    fun source(c: Context): Int =
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_SOURCE, SRC_BUILTIN)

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

    /** 内置清单（assets/market.json）。 */
    fun builtin(c: Context): List<MarketItem> = try {
        val txt = c.assets.open("market.json").bufferedReader().use { it.readText() }
        parse(txt)
    } catch (_: Throwable) {
        emptyList()
    }

    /** 上次成功拉取的缓存。 */
    fun cached(c: Context): List<MarketItem>? = try {
        val txt = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_CACHE, null) ?: return null
        parse(txt).takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    /** 当前应展示的列表：远端缓存优先，否则内置。 */
    fun load(c: Context): List<MarketItem> =
        cached(c) ?: builtin(c)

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
        // ★ 2026-11-28 修复「网络超时」：原来只试一个地址，国内直连 raw.githubusercontent.com
        //   经常超时。现在按候选列表依次尝试，第一个成功的就用：
        //     官方源   → 先直连，失败换第一个镜像
        //     镜像源   → 先镜像，失败回退直连
        //     自定义源 → 只试使用者填的那一个（不擅自换线）
        val src = source(c)
        val candidates: List<String> = when (src) {
            SRC_GITHUB -> listOf(
                // ★ 2026-12-18：官方源 = Cloudflare Worker 托管（清单 + APK 同域）。
                //   后面两条依次兜底：镜像前缀、旧位置（清单迁走前那份）。
                officialUrl(),
                MIRRORS[0] + RAW_BASE + MARKET_PATH,
                LEGACY_RAW_BASE + MARKET_PATH
            ).filter { it.isNotBlank() }.distinct()
            SRC_MIRROR -> listOf(
                MIRRORS[0] + RAW_BASE + MARKET_PATH,
                MIRRORS.getOrNull(1)?.plus(RAW_BASE + MARKET_PATH) ?: "",
                RAW_BASE + MARKET_PATH
            ).filter { it.isNotBlank() }
            else -> listOf(remoteUrl(c)).filter { it.isNotBlank() }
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
                android.util.Log.w("MIMUPro/Market", "拉取失败，换下一条：" + u)
            }
            val text = txt
            if (text.isNullOrBlank()) {
                main.post { cb(false, "所有线路都拉不到清单，请检查网络或换一个数据源", load(c)) }
                return@execute
            }
            // 先按 JSON 清单解析；不是 JSON 就当成「APK 目录页」扫链接
            val isJson = text.trimStart().startsWith("{") || text.trimStart().startsWith("[")
            val list = if (isJson) parse(text) else parseLinks(text, used)
            if (list.isEmpty()) {
                main.post {
                    cb(
                        false,
                        if (isJson) "清单为空或格式不对（需要 {items:[...]}）"
                        else "这个地址里没找到 .apk 链接：要么填清单 JSON，要么填列出了 APK 的目录页",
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
            val mirrorTag = if (used.startsWith(MIRRORS[0])) " · 镜像" else ""
            val hint = (if (isJson) "已更新 ${list.size} 项" else "目录扫描：找到 ${list.size} 个 APK") + mirrorTag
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
     * 后台「上传」按钮回填的是仓库内相对路径（如 market/apk/foo.apk），
     * 这里统一拼成仓库 raw 地址；已经是完整链接的原样返回。
     */
    private fun resolveDownloadUrl(raw: String): String {
        val u = raw.trim()
        val full = when {
            // 同上：明文一律升级为 https
            u.startsWith("http://") || u.startsWith("https://") ->
                u.replaceFirst(Regex("^http://"), "https://")
            u.startsWith("/") -> RAW_BASE + u.drop(1)
            else -> RAW_BASE + u
        }
        return viaWorker(full)
    }

    /**
     * 把源仓 raw 地址改写到 Worker 域（2026-12-18）。
     *
     * 旧缓存清单或手填清单里仍是 raw.githubusercontent 链接，统一换成
     * `WORKER_BASE + 相对路径`，让安装包下载也走 Cloudflare 边缘缓存；
     * 不是源仓地址（第三方直链等）原样返回。
     */
    private fun viaWorker(full: String): String {
        if (WORKER_BASE.isBlank() || !full.startsWith(RAW_BASE)) return full
        return WORKER_BASE.trimEnd('/') + "/" + full.removePrefix(RAW_BASE)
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
        pool.execute {
            val dir = File(c.cacheDir, "market").apply { mkdirs() }
            val safeId = item.id.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val f = File(dir, "$safeId.apk")
            var conn: HttpURLConnection? = null
            try {
                // ★ 2026-11-28 修复（反馈「后台上传 APK 之后没用」）：
                //   后台「上传」按钮回填的是仓库内相对路径（market/apk/xxx.apk），
                //   原来这里直接 URL(item.url) —— 相对路径不是合法 URL，下载必失败。
                //   现在相对路径自动拼成 raw 地址；直连失败再套镜像。
                val fullUrl = resolveDownloadUrl(item.url)
                conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", UA)
                }
                var code = conn.responseCode
                // 主地址不通就换镜像再试一次：
                //   · raw 直连 → 镜像前缀 + 原地址
                //   · Worker 托管 → 去掉 Worker 前缀，改走「镜像 + 源仓 raw」
                // ★ 2026-12-18：迁移 Cloudflare 后新增 Worker 回退分支，
                //   避免 Worker 偶发不可达时整条下载链路直接失败。
                val fallback: String? = when {
                    code in 200..299 -> null
                    fullUrl.startsWith("https://raw.githubusercontent.com") -> MIRRORS[0] + fullUrl
                    WORKER_BASE.isNotBlank() && fullUrl.startsWith(WORKER_BASE.trimEnd('/') + "/") ->
                        MIRRORS[0] + RAW_BASE + fullUrl.removePrefix(WORKER_BASE.trimEnd('/') + "/")
                    else -> null
                }
                if (fallback != null) {
                    runCatching { conn.disconnect() }
                    android.util.Log.w("MIMUPro/Market", "主地址失败 $code，改走回退线路")
                    conn = (URL(fallback).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 20000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", UA)
                    }
                    code = conn.responseCode
                }
                if (code !in 200..299) {
                    main.post { onDone(null, "HTTP $code") }
                    return@execute
                }
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    FileOutputStream(f).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        var last = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0) {
                                val pct = (read * 100 / total).toInt().coerceIn(0, 100)
                                if (pct != last) {
                                    last = pct
                                    main.post { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                if (f.length() <= 0L) {
                    f.delete()
                    main.post { onDone(null, "下载到 0 字节，可能被跳转页拦了") }
                    return@execute
                }
                if (item.sha256.isNotBlank() && !sha256(f).equals(item.sha256, true)) {
                    f.delete()
                    main.post { onDone(null, "SHA-256 不一致，已删除（可能被篡改或没下完）") }
                    return@execute
                }
                main.post { onDone(f, null) }
            } catch (t: Throwable) {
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
                    "root 安装失败：" + out.lineSequence()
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
