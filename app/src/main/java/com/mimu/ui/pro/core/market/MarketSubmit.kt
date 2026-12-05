package com.mimu.ui.pro.core.market

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * MarketSubmit —— 应用内投稿（2026-12-05）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要在应用里传，而不是跳浏览器登录 GitHub
 * ══════════════════════════════════════════════════════════════════════
 *  投稿的人是手表用户，不是开发者。让人为了传一个主题去注册 GitHub、
 *  过一遍网页表单，等于把门槛设在了"根本不会用"的位置。
 *
 *  所以应用里自带一枚**只够写待审区**的凭据：
 *    · 它只能往 `pending/` 写文件，写不进线上清单；
 *    · 投稿要维护者人工确认之后才会进清单，没通过的东西应用根本看不到；
 *    · 凭据在包里是加密存的（随机盐 + 密钥流异或），不是明文 ——
 *      这挡不住有意的反编译，但能把"随手扒包就能拿到"变成一件要动手的事。
 *
 *  ★ 这枚凭据的能力边界是**待审区**，不是"整站可信"。真正的安全来自流程：
 *    投稿 → 审核 → 上架，中间那道人工判断不能省。
 */
object MarketSubmit {

    private const val OWNER = "Criwoma"
    private const val REPO = "MIMU-Market"
    private const val BRANCH = "main"
    private const val BASE = "https://api.github.com/repos/$OWNER/$REPO/contents/"
    private const val PENDING = "pending"

    private const val SALT = "AqWA7ToDF4iHq2aAS3U7yQ=="
    private const val BLOB =
        "AIHhRx+VxGKD2Xy5yLsFqJ9mEKfTFTJR2aRtrBi6RQ9Vt6RaGZ72cYf7V+a/qBaPvEwgxIk8ek/7617LapVteCK/0GYtsOhVh9Qb+6GwHLSWexu4sx97WY/fZc4T"

    /** 解出凭据（只在内存里用，不落盘、不写日志）。 */
    private fun token(): String {
        val salt = Base64.decode(SALT, Base64.NO_WRAP)
        val enc = Base64.decode(BLOB, Base64.NO_WRAP)
        val key = MessageDigest.getInstance("SHA-256")
            .digest("mimu-market-v1".toByteArray() + salt)
        val out = ByteArray(enc.size)
        for (i in enc.indices) out[i] = (enc[i].toInt() xor key[i % key.size].toInt()).toByte()
        return String(out)
    }

    private const val PREF = "market_submit"
    private const val KEY = "records"

    /**
     * 本机提交记录（只存 base 与名称，够用来查状态）。
     *
     * 为什么不存"状态"：状态会变，落本地就会过期。这里只记"我提过哪些"，
     * 每次打开页面再去问一次仓库，永远显示当下的真实结果。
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
     * 一次读三处：待审区、被拒区、线上清单 —— 三个 GET，不按条目循环。
     * 用名称匹配（清单里没有 base 字段，名称是唯一能对上的东西）。
     */
    fun statusOf(c: Context): List<Status> {
        val recs = records(c)
        if (recs.isEmpty()) return emptyList()
        val pendingNames = jsonNames("pending")
        val rejected = rejectedMap()
        val marketNames = marketItemNames()
        return recs.map { (_, name) ->
            when {
                rejected.containsKey(name) -> Status(name, "被拒绝", rejected[name].orEmpty())
                marketNames.contains(name) -> Status(name, "已通过", "")
                pendingNames.contains(name) -> Status(name, "待审核", "")
                else -> Status(name, "已失效", "")
            }
        }
    }

    /** 某个目录下所有投稿 JSON 里的 name 集合。 */
    private fun jsonNames(dir: String): Set<String> = try {
        val arr = JSONArray(getJson("$BASE$dir") ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val n = arr.optJSONObject(i)?.optString("name") ?: return@mapNotNull null
            if (n.endsWith(".json")) readName("$dir/$n") else null
        }.toSet()
    } catch (_: Throwable) {
        emptySet()
    }

    private fun readName(path: String): String? = try {
        val jo = JSONObject(getJson("$BASE$path") ?: "{}")
        val content = jo.optString("content")
        if (content.isBlank()) null
        else JSONObject(String(Base64.decode(content, Base64.NO_WRAP)))
            .optString("name").takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }

    private fun rejectedMap(): Map<String, String> = try {
        val arr = JSONArray(getJson("${BASE}rejected") ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val n = arr.optJSONObject(i)?.optString("name") ?: return@mapNotNull null
            if (!n.endsWith(".json")) return@mapNotNull null
            val jo = JSONObject(getJson("${BASE}rejected/$n") ?: "{}")
            val content = jo.optString("content")
            if (content.isBlank()) return@mapNotNull null
            val obj = JSONObject(String(Base64.decode(content, Base64.NO_WRAP)))
            obj.optString("name") to obj.optString("reason")
        }.toMap()
    } catch (_: Throwable) {
        emptyMap()
    }

    private fun marketItemNames(): Set<String> = try {
        val jo = JSONObject(getJson("${BASE}market/market.json") ?: "{}")
        val items = jo.optJSONArray("items") ?: JSONArray()
        (0 until items.length()).mapNotNull { items.optJSONObject(it)?.optString("name") }.toSet()
    } catch (_: Throwable) {
        emptySet()
    }

    private fun getJson(url: String): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.setRequestProperty("Authorization", "token " + token())
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "MIMU-Pro")
        if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().readText() else null
    } catch (_: Throwable) {
        null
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
     * 顺序：先传附件、再传条目 —— 反过来的话审核端会先看到一条"有附件"的投稿，
     * 点开却发现附件还没传上去。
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
                val base = "s" + System.currentTimeMillis().toString(36) +
                        Integer.toHexString((Math.random() * 1e6).toInt())
                var apkName = ""
                if (d.apkPath.isNotBlank()) {
                    val f = File(d.apkPath)
                    if (!f.exists() || f.length() == 0L) throw IllegalStateException("选中的文件读不到")
                    if (f.length() > 40L * 1024 * 1024) throw IllegalStateException("安装包超过 40MB")
                    apkName = base + ".apk"
                    onProgress(20)
                    put("$PENDING/$apkName", f.readBytes(), "chore(pending): 投稿附件「${d.name}」")
                    onProgress(70)
                }

                val item = JSONObject()
                    .put("name", d.name.trim())
                    .put("summary", d.summary.trim())
                    .put("category", d.category)
                    .put("version", d.version.trim())
                    .put("author", d.author.trim().ifBlank { "匿名" })
                    .put("url", d.url.trim())
                    .put("type", if (apkName.isNotBlank()) "apk" else "link")
                    .put("apk", apkName)
                    .put("submittedAt", System.currentTimeMillis())
                val bytes = (item.toString(2) + "\n").toByteArray()
                put("$PENDING/$base.json", bytes, "feat(pending): 收到投稿「${d.name}」")
                onProgress(100)
                remember(c, base, d.name.trim())

                ok = true
                msg = "已提交，审核通过后会出现在市场里"
            } catch (t: Throwable) {
                msg = t.message?.take(120) ?: "提交失败"
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(ok, msg) }
        }
    }

    /** 往仓库写一个文件（新建，不覆盖）。 */
    private fun put(path: String, bytes: ByteArray, message: String) {
        val body = JSONObject()
            .put("message", message)
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("branch", BRANCH)
            .toString()

        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        conn.requestMethod = "PUT"
        conn.connectTimeout = 15000
        conn.readTimeout = 120000
        conn.setRequestProperty("Authorization", "token " + token())
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", "MIMU-Pro")
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toByteArray()) }

        val code = conn.responseCode
        if (code !in 200..299) {
            val t = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            throw IllegalStateException("HTTP $code ${t.take(120)}")
        }
        conn.inputStream?.close()
    }
}
