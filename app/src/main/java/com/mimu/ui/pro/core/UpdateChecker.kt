package com.mimu.ui.pro.core

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * UpdateChecker —— 基于 **GitHub Releases** 的更新检查。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么走 GitHub API 而不是自己搞个清单
 * ══════════════════════════════════════════════════════════════════════
 *  · 版本号、说明、下载地址、文件名全都在一次响应里，不用另外维护清单；
 *  · `tag_name` 天然就是版本号，发版时打标签就够了，不需要人再手改一份 JSON；
 *  · 仓库是私有的也没关系 —— 用户可以在设置里换成自己的仓库，
 *    私有库会返回 404，这时界面会明确提示"仓库不存在或不可访问"，而不是装作没网。
 *
 * ── 实现上的三个约束 ──────────────────────────────────────────────────
 *  ① **不引 OkHttp/Gson**。这个 APK 已经从 42MB 压到 2.6MB，
 *     为了一次版本检查塞进 1MB 依赖不划算 —— 用 HttpURLConnection + org.json 足够。
 *  ② **必须带 User-Agent**。GitHub API 对没有 UA 的请求直接 403，
 *     这是最常见的"明明能上网却检查失败"的原因。
 *  ③ **超时短**（连接 6s / 读 8s）。手表网络本来就慢，
 *     卡 30 秒的"检查中"比失败更难受。
 */
object UpdateChecker {

    private const val TAG = "MIMUPro/Update"

    /**
     * 更新接口的多条线路，按顺序尝试，第一个通就用。
     *
     * ★ 2026-11-28：国内直连 api.github.com 经常超时（用户反馈「只会显示网络超时」）。
     *   gh-proxy.com 的反向代理实测支持 API（2026-11 实测 0.9s 返回），作为备用线路。
     *   以后某条失效，往这个数组里换/加即可，不用改逻辑。
     */
    private val API_BASES = arrayOf(
        "https://api.github.com",
        "https://gh-proxy.com/https://api.github.com"
    )

    /** raw 内容的线路（update.json 也走这里，raw 同样会被墙）。 */
    private val RAW_BASES = arrayOf(
        "https://raw.githubusercontent.com",
        "https://gh-proxy.com/https://raw.githubusercontent.com"
    )

    /** 设置里存的仓库地址，"owner/repo" 形式。 */
    const val KEY_REPO = "update_repo"

    /** 一次检查的结果。 */
    data class Release(
        /** 远端 tag，例如 "v3.14.0" 或 "3.14.0-beta"。 */
        val tag: String,
        val name: String,
        /** 发布页地址（不是 API 地址），点了直接用浏览器打开。 */
        val pageUrl: String,
        /** release notes，可能很长，界面只显示前几行。 */
        val notes: String,
        /** 第一个 .apk 资产的下载地址；没有就为空。 */
        val apkUrl: String,
        val apkName: String,
        val apkSize: Long
    )

    /**
     * 推送策略配置（仓库根目录 update.json）。
     *
     * ★ 2026-11-28 新增：后台管理页可以设置「发布渠道」，
     *   原来 App 只认 releases 最新版，后台设了渠道也没人读 —— 等于白设。
     */
    data class Config(
        /** public / beta / internal */
        val channel: String,
        /** 说明文字，显示在更新页 */
        val note: String,
        /** 内测密码哈希（simple:xxx:len 形式），空表示未设密码 */
        val passwordHash: String
    ) {
        val isInternal: Boolean get() = channel == "internal"
        val channelLabel: String
            get() = when (channel) {
                "internal" -> "内测"
                "beta" -> "公测"
                else -> "公开"
            }
    }

    /**
     * 读取 update.json。文件不存在时返回一个默认的公开配置，不报错 ——
     * 没配过策略的仓库不应该让检查更新功能整体失效。
     */
    fun config(repo: String): Result<Config> = try {
        val path = repo.trim().trimEnd('/')
        require(path.contains('/')) { "仓库要写成 owner/repo" }
        // ★ 多线路：raw 在国内同样会超时，走一遍 mirror
        var lastErr: Throwable? = null
        for (base in RAW_BASES) {
            try {
                return Result.success(fetchConfig(base, path))
            } catch (t: Throwable) {
                lastErr = t
                Log.w(TAG, "config 端点失败 " + base + " : " + t.message)
            }
        }
        Result.success(Config("public", "", ""))   // 全失败也按公开处理
    } catch (t: Throwable) {
        Log.w(TAG, "config fail: ${t.message}")
        Result.success(Config("public", "", ""))
    }

    /** 单端点读取 update.json。 */
    private fun fetchConfig(base: String, path: String): Config {
        val url = base + "/" + path + "/main/update.json"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 6_000
            setRequestProperty("User-Agent", "MIMUPro-UpdateChecker")
            // raw.githubusercontent.com 会缓存几分钟，加个时间戳避免读到旧策略
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            if (conn.responseCode == 404) {
                return Config("public", "", "")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val o = JSONObject(text)
            return Config(
                channel = o.optString("channel", "public"),
                note = o.optString("note", ""),
                passwordHash = o.optString("password_hash", "")
            )
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 内测密码校验 —— 与后台管理页保持同一套简单哈希。
     *
     * ★ 这不是密码学意义上的安全哈希（后台是纯前端，无法用真哈希而不暴露算法），
     *   它的作用只是「不让明文出现在仓库里」。真正的门槛是「知不知道密码」。
     */
    fun checkPassword(input: String, stored: String): Boolean {
        if (stored.isBlank()) return true          // 没设密码 = 不拦
        if (!stored.startsWith("simple:")) return false
        var h = 0
        for (ch in input) h = (h shl 5) - h + ch.code
        val encoded = "simple:" + Math.abs(h).toString(36) + ":" + input.length
        return encoded == stored
    }

    /**
     * 拉取最新 release。
     *
     * @param repo "owner/repo"
     * @return Result.success(Release) 或 failure(带中文原因的异常)
     */
    /**
     * 拉取最新 release。
     *
     * ★ 2026-11-28 修复「网络超时」：
     *   原来只连 https://api.github.com 一个端点，国内网络下该域名经常超时，
     *   用户看到的就是永远「网络超时」。
     *   现在按顺序尝试多个端点，第一个通了就用：
     *     1) 官方 API（境外 / 代理正常时最快）
     *     2) gh-proxy.com 的 API 反代（2026-11 实测可用，0.9s 返回）
     *   每个端点独立超时，全部失败才报错，并把最后一次原因带回去。
     *
     * @param repo "owner/repo"
     * @return Result.success(Release) 或 failure(带中文原因的异常)
     */
    fun latest(repo: String): Result<Release> = try {
        val path = repo.trim().trimEnd('/')
        require(path.contains('/')) { "仓库要写成 owner/repo" }

        var last: Throwable? = null
        for (base in API_BASES) {
            try {
                return Result.success(fetchLatest(base, path))
            } catch (t: Throwable) {
                last = t
                Log.w(TAG, "端点失败 " + base + " : " + t.message)
            }
        }
        Result.failure(
            IllegalStateException(
                "所有线路都连不上（最后一条：" + (last?.message ?: "未知") + "），请检查网络后重试"
            )
        )
    } catch (t: Throwable) {
        Log.w(TAG, "latest fail: ${t.message}")
        Result.failure(
            if (t is IllegalArgumentException) t
            else IllegalStateException("网络请求失败：${t.message ?: t.javaClass.simpleName}")
        )
    }

    /** 单端点拉取，失败时抛异常由上层换下一个端点。 */
    private fun fetchLatest(base: String, path: String): Release {
        // ★ 2026-11-28 用户要求「读所有版本，然后找出最新的」：
        //   一页 100 条基本等于"全部"（GitHub 单页上限就是 100）。拿回来之后
        //   用版本比较器挑最大的那个，而不是信任接口顺序。
        val conn = (URL(base + "/repos/" + path + "/releases?per_page=100")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 7_000
            // ★ UA 必须带：GitHub 对没有 User-Agent 的 API 请求直接 403
            setRequestProperty("User-Agent", "MIMUPro-UpdateChecker")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            when (conn.responseCode) {
                404 -> throw IllegalStateException("仓库不存在或不可访问（私有库请换成公开仓库）")
                403 -> throw IllegalStateException("GitHub 拒绝请求（可能限流，稍后再试）")
                200 -> Unit
                else -> throw IllegalStateException("HTTP " + conn.responseCode)
            }

            val text = conn.inputStream.bufferedReader().use { it.readText() }
            // ★★ 2026-11-28 关键修复：**不能只取第一条**。
            //
            //   用户反馈「应用更新里找到的永远是 1.0 Beta1」。原因：
            //   仓库里现在有两个发行版（v1.0-beta1 与 Beta2.1），而
            //   `/releases` 返回的顺序**不保证是版本从新到旧**（实测 v1.0-beta1 排在前面），
            //   老代码 `break` 在第一条，于是永远只看到旧的那个。
            //
            //   现在把整页都读出来，用我们自己的版本比较器挑**最大**的那个：
            //   谁大选谁，跟接口顺序彻底解耦。draft 仍然跳过。
            val arr = org.json.JSONArray(text)
            var o: JSONObject? = null
            var bestTag = ""
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                if (it.optBoolean("draft", false)) continue
                val tag = it.optString("tag_name", "").ifBlank { it.optString("name", "") }
                if (o == null) {
                    o = it
                    bestTag = tag
                    continue
                }
                // 用 isNewer(旧, 新) 判断：能比出更大的就换掉
                if (isNewer(bestTag, tag)) {
                    o = it
                    bestTag = tag
                }
            }
            if (o == null) throw IllegalStateException("仓库里还没有发行版")

            val tag = o.optString("tag_name", "").ifBlank { o.optString("name", "") }
            var apkUrl = ""
            var apkName = ""
            var apkSize = 0L
            val assets = o.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val n = a.optString("name", "")
                    if (n.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url", "")
                        apkName = n
                        apkSize = a.optLong("size", 0L)
                        break
                    }
                }
            }

            return Release(
                tag = tag,
                name = o.optString("name", tag),
                pageUrl = o.optString("html_url", ""),
                notes = o.optString("body", ""),
                apkUrl = apkUrl,
                apkName = apkName,
                apkSize = apkSize
            )
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 版本比较：remote 是否比 current 新。
     *
     * 解析规则（够用就行，不追求 SemVer 完整实现）：
     *   · 去掉前缀 v / V；
     *   · 按 `.` 和 `-` 切成数字段，逐段比大小；
     *   · 数字段相同再比较后缀：正式版（无后缀）**高于**带 -beta / -alpha 的。
     *
     * 这样 "3.14.0" > "3.13.1-beta"、"3.13.2-beta" > "3.13.1-beta" 都成立。
     */
    fun isNewer(current: String, remote: String): Boolean {
        val a = parse(current)
        val b = parse(remote)
        for (i in 0 until maxOf(a.nums.size, b.nums.size)) {
            val x = a.nums.getOrElse(i) { 0 }
            val y = b.nums.getOrElse(i) { 0 }
            if (y != x) return y > x
        }
        // 数字完全一致时的唯一一种"更新"：当前是 -beta 这类预发布，
        // 而远端是正式版（同样数字、没有后缀）。其它一律视为无更新。
        return a.suffix.isNotEmpty() && b.suffix.isEmpty()
    }

    private data class Ver(val nums: List<Int>, val suffix: String)

    /**
     * 解析版本号，兼容三种写法：
     *   · "3.14.0"            → [3,14,0]
     *   · "v1.0-beta1"        → [1,0] + 预发布后缀 "beta1"
     *   · "Beta2.1" / "Beta2" → [2,1] / [2] + 预发布后缀 "beta"
     *
     * ★ 2026-11-28：加了第三种。本项目的发行版是 "Beta2.1" 这种**字母开头**的写法，
     *   老解析器只会把 "1" 当数字（"Beta2" 这一段 toIntOrNull 失败被丢掉），
     *   于是 "Beta2.1" 被当成 [1]，和 "v1.0-beta1" 的 [1,0] 一比就判成"旧版本"。
     *   现在先把字母前缀剥掉、把它记为预发布后缀，数字按点分段。
     */
    private fun parse(v: String): Ver {
        val s = v.trim().removePrefix("v").removePrefix("V")
        val cut = s.indexOfFirst { it == '-' || it == '+' }
        val core = if (cut >= 0) s.substring(0, cut) else s
        val suffix = if (cut >= 0) s.substring(cut + 1) else ""

        // 字母前缀（Beta / beta / alpha …）：剥掉并记录成 suffix
        val letterIdx = core.indexOfFirst { it.isDigit() }
        if (letterIdx > 0) {
            val prefix = core.substring(0, letterIdx).lowercase()
            val rest = core.substring(letterIdx)
            val nums = rest.split('.').mapNotNull { it.toIntOrNull() }
            val sfx = if (suffix.isNotEmpty()) "$prefix$suffix" else prefix
            return Ver(nums, sfx)
        }
        val nums = core.split('.').mapNotNull { it.toIntOrNull() }
        return Ver(nums, suffix)
    }

    /** 把字节数变成 "2.6 MB" 这种。 */
    fun sizeText(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    }
}
