package com.mimu.ui.pro.core.market

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * MarketSubmit —— 应用内投稿（2026-12-18 迁移到 Cloudflare Worker）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么改由 Worker 承接
 * ══════════════════════════════════════════════════════════════════════
 *  投稿的人是手表用户，不是开发者。之前是把表单写进 GitHub 市场仓库的待审目录，
 *  需要带一枚能写仓库的 GitHub 凭据；现在市场整体托管在 Cloudflare Worker
 *  （mimu-market），投稿、状态查询都走同一个域：
 *
 *    · POST /market/submit  （multipart/form-data）—— 元信息 + 可选 APK 一次提交
 *    · GET  /market/status  —— 一次返回待审名单 / 被拒原因 / 已上架名单
 *
 *  应用里仍带一枚只够调用投稿接口的口令（X-Submit-Key）：
 *    · 它只能往待审区写，写不进线上清单；
 *    · 投稿要维护者在管理端人工确认后才会进清单，没通过的东西市场里看不到；
 *    · 口令在包里是混淆存的（随机盐 + 密钥流异或），不是明文 ——
 *      这挡不住有意的反编译，但能把"随手扒包就能拿到"变成一件要动手的事。
 *
 *  ★ 这枚口令的能力边界是**待审区**，不是"整站可信"。真正的安全来自流程：
 *    投稿 → 审核 → 上架，中间那道人工判断不能省。
 */
object MarketSubmit {

    private const val SUBMIT_PATH = "/market/submit"
    private const val STATUS_PATH = "/market/status"

    // 投稿口令的混淆存储（与旧版同一套方案：盐 + SHA-256 密钥流异或）
    private const val SALT = "uSPtrVz6C2iKp7nrrBWf6g=="
    private const val BLOB =
        "2XYM2S06bjvaOLAkZHrYO5rAwROKI1ZnEC7ZdAPeLA+IewjZK2kyPdI94HVgfYg7"

    /** 解出投稿口令（只在请求头里用一次，不落盘、不写日志）。 */
    private fun submitKey(): String {
        val salt = Base64.decode(SALT, Base64.NO_WRAP)
        val enc = Base64.decode(BLOB, Base64.NO_WRAP)
        val key = MessageDigest.getInstance("SHA-256")
            .digest("mimu-submit-v1".toByteArray() + salt)
        val out = ByteArray(enc.size)
        for (i in enc.indices) out[i] = (enc[i].toInt() xor key[i % key.size].toInt()).toByte()
        return String(out)
    }

    private fun baseUrl(): String = Market.WORKER_BASE.trimEnd('/')

    private const val PREF = "market_submit"
    private const val KEY = "records"

    /**
     * 本机提交记录（只存 base 与名称，够用来查状态）。
     *
     * 为什么不存"状态"：状态会变，落本地就会过期。这里只记"我提过哪些"，
     * 每次打开页面再去问一次 Worker，永远显示当下的真实结果。
     */
    fun records(c: Context): List<Pair<String, String>> {
        val raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                o.optString("base") to o.optString("name")
            }
        }.getOrDefault(emptyList())
    }

    private fun remember(c: Context, base: String, name: String) {
        val cur = records(c).toMutableList()
        cur.add(0, base to name)
        val arr = org.json.JSONArray()
        cur.take(30).forEach { (b, n) ->
            arr.put(JSONObject().put("base", b).put("name", n))
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, arr.toString()).apply()
    }

    /** 一条投稿的当前状态。 */
    data class Status(val name: String, val state: String, val reason: String)

    /**
     * 查本机提交过的投稿现在处于什么状态。
     *
     * 一次请求拿到三张表：待审名单 / 被拒（名称→原因）/ 已上架名单；
     * 名称是本地记录与清单之间唯一能对上的字段。
     */
    fun statusOf(c: Context): List<Status> {
        val recs = records(c)
        if (recs.isEmpty()) return emptyList()
        val jo = runCatching {
            JSONObject(httpGet(baseUrl() + STATUS_PATH) ?: "{}")
        }.getOrNull()
        if (jo == null || !jo.optBoolean("ok", false)) {
            // 仓库不可用时如实告知，不要把条目误判成「已失效」
            return recs.map { (_, name) -> Status(name, "查询失败", "") }
        }
        val pending = jo.optJSONArray("pending").toNameSet()
        val published = jo.optJSONArray("published").toNameSet()
        val rejectedJo = jo.optJSONObject("rejected") ?: JSONObject()
        return recs.map { (_, name) ->
            when {
                rejectedJo.has(name) -> Status(name, "被拒绝", rejectedJo.optString(name))
                published.contains(name) -> Status(name, "已通过", "")
                pending.contains(name) -> Status(name, "待审核", "")
                else -> Status(name, "已失效", "")
            }
        }
    }

    private fun JSONArray?.toNameSet(): Set<String> {
        val arr = this ?: return emptySet()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i).takeIf { it.isNotBlank() }
        }.toSet()
    }

    /** 一条投稿。 */
    data class Draft(
        val name: String,
        val summary: String,
        val category: String,
        val version: String,
        val author: String,
        val url: String,
        /** 本地安装包路径；空串表示只交链接。 */
        val apkPath: String = ""
    )

    /**
     * 提交投稿。[onDone] 一定在主线程回调。
     *
     * 用 multipart/form-data 一次把元信息与附件一起传给 Worker：
     * 服务端先落附件、再落元信息，审核端不会先看到一条「有附件」但附件还没到的投稿。
     * 附件按 64KB 分块流式写出，避免把几十 MB 的包整个读进内存。
     */
    fun submit(
        c: Context,
        d: Draft,
        onProgress: (Int) -> Unit = {},
        onDone: (Boolean, String) -> Unit
    ) {
        thread(name = "market-submit") {
            var ok = false
            var msg = ""
            try {
                onProgress(5)
                val name = d.name.trim()
                val summary = d.summary.trim()
                val version = d.version.trim()
                val author = d.author.trim().ifBlank { "匿名" }
                val url = d.url.trim()
                if (name.isBlank()) throw IllegalStateException("缺少名称")
                if (summary.isBlank()) throw IllegalStateException("缺少简介")
                if (url.isNotBlank() && !url.startsWith("http://") && !url.startsWith("https://")) {
                    throw IllegalStateException("下载直链需以 http(s) 开头")
                }
                val file: File? = if (d.apkPath.isNotBlank()) File(d.apkPath) else null
                if (file != null) {
                    if (!file.exists() || file.length() == 0L) throw IllegalStateException("选中的文件读不到")
                    if (file.length() > 40L * 1024 * 1024) throw IllegalStateException("安装包超过 40MB")
                }
                if (file == null && !url.startsWith("http")) throw IllegalStateException("没有附件时必须填写下载直链")

                val boundary = "----MimuSubmit" + System.currentTimeMillis().toString(36) +
                        Integer.toHexString((Math.random() * 1e8).toInt())
                val conn = URL(baseUrl() + SUBMIT_PATH).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 15000
                conn.readTimeout = 180000
                conn.doOutput = true
                conn.setChunkedStreamingMode(64 * 1024)
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                conn.setRequestProperty("X-Submit-Key", submitKey())
                conn.setRequestProperty("User-Agent", "MIMU-Pro")
                conn.outputStream.use { out ->
                    fun field(key: String, value: String) {
                        out.write(("--$boundary\r\n" +
                                "Content-Disposition: form-data; name=\"$key\"\r\n\r\n").toByteArray(Charsets.UTF_8))
                        out.write(value.toByteArray(Charsets.UTF_8))
                        out.write("\r\n".toByteArray(Charsets.UTF_8))
                    }
                    field("name", name)
                    field("summary", summary)
                    field("category", d.category)
                    field("version", version)
                    field("author", author)
                    field("url", url)
                    if (file != null) {
                        out.write(("--$boundary\r\n" +
                                "Content-Disposition: form-data; name=\"apk\"; filename=\"upload.apk\"\r\n" +
                                "Content-Type: application/vnd.android.package-archive\r\n\r\n")
                            .toByteArray(Charsets.UTF_8))
                        file.inputStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            val total = file.length().coerceAtLeast(1L)
                            var sent = 0L
                            var lastPct = -1
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                sent += n
                                val pct = (15 + sent * 75 / total).toInt().coerceIn(15, 90)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        out.write("\r\n".toByteArray(Charsets.UTF_8))
                    }
                    out.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                onProgress(95)
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                val jo = runCatching { JSONObject(text) }.getOrNull()
                if (code !in 200..299 || jo == null || !jo.optBoolean("ok")) {
                    error(
                        jo?.optString("error")?.takeIf { it.isNotBlank() }?.let { "提交失败：$it" }
                            ?: (if (code == 503) "仓库不可用" else "提交失败：HTTP $code")
                    )
                }
                val id = jo.optString("id")
                remember(c, id, name)
                onProgress(100)
                ok = true
                msg = jo.optString("message").ifBlank { "已提交，审核通过后会出现在市场里" }
            } catch (t: Throwable) {
                msg = t.message?.take(120) ?: "提交失败"
            }
            Handler(Looper.getMainLooper()).post { onDone(ok, msg) }
        }
    }

    /** 读状态接口的简单 GET（15 秒超时，失败返回 null）。 */
    private fun httpGet(url: String): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", "MIMU-Pro")
        if (conn.responseCode in 200..299) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else {
            null
        }
    } catch (_: Throwable) {
        null
    }
}
