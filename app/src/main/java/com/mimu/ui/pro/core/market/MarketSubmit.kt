package com.mimu.ui.pro.core.market

import android.content.Context
import android.util.Base64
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
 *    · 投稿要维护者在审核台里点「通过」才会进清单，没通过的东西应用根本看不到；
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
     * 顺序：先传附件、再传条目 —— 反过来的话审核台会先看到一条"有附件"的投稿，
     * 点开却发现附件还没传上去。
     */
    fun submit(c: Context, d: Draft, onDone: (Boolean, String) -> Unit) {
        thread(name = "market-submit") {
            var ok = false
            var msg = ""
            try {
                val base = "s" + System.currentTimeMillis().toString(36) +
                        Integer.toHexString((Math.random() * 1e6).toInt())
                var apkName = ""
                if (d.apkPath.isNotBlank()) {
                    val f = File(d.apkPath)
                    if (!f.exists() || f.length() == 0L) throw IllegalStateException("选中的文件读不到")
                    if (f.length() > 40L * 1024 * 1024) throw IllegalStateException("安装包超过 40MB")
                    apkName = base + ".apk"
                    put("$PENDING/$apkName", f.readBytes(), "chore(pending): 投稿附件「${d.name}」")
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
