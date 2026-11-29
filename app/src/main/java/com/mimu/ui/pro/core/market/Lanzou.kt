package com.mimu.ui.pro.core.market

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 蓝奏云直链解析（尽力而为）。
 *
 * ★ 为什么放在 App 里而不是后台：
 *   蓝奏云的下载链接带时效签名（dom + /file/xxx），几小时就失效，
 *   提前存到清单里没有意义。所以清单里存**分享页链接**，
 *   使用者点下载时现场解析，拿到直链立刻下载。
 *
 * ★ 流程（2023+ 的页面结构）：
 *   分享页 → 找 <iframe src="/fn?..."> → 文件页 → 提取 ?file=<id> 与 sign
 *   → POST ajaxm.php(action=downprocess&sign=...) → JSON {dom, url} → 拼直链
 *
 * ★ 这是逆向出来的非官方接口，蓝奏云随时可能改版/风控。
 *   任何一步失败都返回明确的失败原因，界面会退化成「用浏览器打开」，
 *   不会假装成功。也不做任何绕过付费/登录的事。
 *
 * ★ 2026-11 现状（查证 + 实测口径）：蓝奏云给分享页加了一层 JS 反爬挑战 ——
 *   直接请求拿到的是 4KB 左右的 `var arg1='...'`，里面既没有 iframe 也没有 sign，
 *   所以「纯 HTTP 解析」这条路基本走不通；下载节点（*.lanrar.com）还会再来一次同样的挑战。
 *   现有开源解析器都改成「真实浏览器渲染」作为主路径，而 App 端做无头渲染代价太大。
 *
 *   结论（也是市场的推荐做法）：**别把蓝奏云当数据源**。
 *   市场清单里的 url 用静态直链（GitHub Release / Gitee / 自己的服务器 / 局域网
 *   手动填地址），蓝奏云最多当「人工下载」的兜底入口 —— 解析失败时界面会给浏览器打开。
 */
object Lanzou {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    data class Result(val ok: Boolean, val direct: String = "", val msg: String = "")

    private val HOSTS = listOf(
        "lanzou.com", "lanzoui.com", "lanzoux.com",
        "lanzouw.com", "lanzouy.com", "lanzous.com"
    )

    fun looksLikeLanzou(url: String): Boolean =
        HOSTS.any { url.contains(it, ignoreCase = true) }

    fun resolve(shareUrl: String, pwd: String = ""): Result {
        val share = shareUrl.trim()
        if (!share.startsWith("http")) return Result(false, msg = "不是有效的分享链接")
        if (!looksLikeLanzou(share)) return Result(false, msg = "不是蓝奏云链接")

        val jar = StringBuilder()
        var page = get(share, jar) ?: return Result(false, msg = "打不开分享页（网络或域名不通）")

        // 有密码的分享：先在一级页提交密码，拿到带 pwd 的 iframe
        if (pwd.isNotBlank()) {
            val pwdForm = Regex("""action="(\?[^"]*)"[^>]*""").find(page)?.groupValues?.get(1)
            if (pwdForm != null) {
                val target = absolute(share, pwdForm)
                post(target, "pwd=${URLEncoder.encode(pwd, "UTF-8")}", jar, share)
                page = get(share, jar) ?: page
            }
        }

        val iframe = Regex("""<iframe[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(page)?.groupValues?.get(1)
            ?: return Result(
                false,
                msg = if (page.contains("arg1")) {
                    // 蓝奏云 2026 起给分享页加了 JS 校验，纯 HTTP 拿不到文件框架
                    "蓝奏云加了反爬校验，App 内解析不了。请用浏览器打开，或改用静态直链托管"
                } else {
                    "分享页里没有文件框架（可能改版或需要密码）"
                }
            )
        val iframeUrl = absolute(share, iframe)

        val inner = get(iframeUrl, jar, share)
            ?: return Result(false, msg = "打不开文件页")

        val fileId = Regex("""\?file=(\d+)""").find(inner)?.groupValues?.get(1)
            ?: return Result(false, msg = "没找到文件 id")
        val sign = Regex("""sign\s*[:=]\s*['"]([^'"]+)['"]""").find(inner)?.groupValues?.get(1)
            ?: return Result(false, msg = "没找到签名（页面可能改版）")

        val ajaxUrl = absolute(iframeUrl, "ajaxm.php?file=$fileId")
        val form = "action=downprocess" +
                "&sign=" + URLEncoder.encode(sign, "UTF-8") +
                "&ves=1&websign=&websignkey=&kd=1"
        val resp = post(ajaxUrl, form, jar, iframeUrl)
            ?: return Result(false, msg = "提交下载请求失败")

        val dom = Regex(""""dom"\s*:\s*"([^"]+)"""").find(resp)?.groupValues?.get(1).orEmpty()
        val path = Regex(""""url"\s*:\s*"([^"]+)"""").find(resp)?.groupValues?.get(1).orEmpty()

        if (dom.isBlank() || path.isBlank()) {
            val zt = Regex(""""zt"\s*:\s*(\d+)""").find(resp)?.groupValues?.get(1) ?: "?"
            val inf = Regex(""""inf"\s*:\s*(\d+)""").find(resp)?.groupValues?.get(1).orEmpty()
            return Result(false, msg = "接口拒绝（zt=$zt${if (inf.isNotBlank()) " inf=$inf" else ""}）")
        }
        return Result(true, dom + path)
    }

    // ------------------------------------------------------------------

    private fun get(url: String, jar: StringBuilder, referer: String = ""): String? =
        request("GET", url, null, jar, referer)

    private fun post(url: String, body: String, jar: StringBuilder, referer: String): String? =
        request("POST", url, body, jar, referer)

    private fun request(
        method: String,
        url: String,
        body: String?,
        jar: StringBuilder,
        referer: String
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 12000
                instanceFollowRedirects = true
                requestMethod = method
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                if (referer.isNotBlank()) setRequestProperty("Referer", referer)
                if (jar.isNotEmpty()) setRequestProperty("Cookie", jar.toString())
                if (method == "POST") {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
            }
            if (method == "POST" && body != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            }
            // 记录 cookie，后续请求要带上，否则签名对不上
            conn.headerFields["Set-Cookie"]?.forEach { c ->
                val kv = c.substringBefore(';')
                if (kv.isNotBlank() && !jar.contains(kv.substringBefore('='))) {
                    if (jar.isNotEmpty()) jar.append("; ")
                    jar.append(kv)
                }
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    /** 把 "/fn?xxx" 这种相对地址补成完整 URL。 */
    private fun absolute(base: String, path: String): String = try {
        if (path.startsWith("http")) path
        else URL(URL(base), path).toString()
    } catch (_: Throwable) {
        path
    }
}
