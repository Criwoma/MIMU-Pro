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
 *  · 仓库是私有的也没关系 —— 使用者可以在设置里换成自己的仓库，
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
     * ★ 2026-11-28：国内直连 api.github.com 经常超时（反馈「只会显示网络超时」）。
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

    /** 官方网站地址（GitHub Pages）：公告统一从官方地址获取，不再依赖 GitHub raw。 */
    const val OFFICIAL_SITE = "https://criwoma.github.io/MIMU-Pro"
    const val OFFICIAL_ANNOUNCEMENT_URL = "$OFFICIAL_SITE/announcement.json"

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
        val apkSize: Long,
        /** 远端内部版本号（从 Release 正文的 versionCode 解析）；解析不到为 null。 */
        val versionCode: Int? = null,
        /**
         * 是否「重要更新」（2026-12-04）。
         *
         * ★ 判定方式：发布说明里出现 [CRITICAL_TAG] 这句话。
         *   为什么用文案而不是 tag 命名或额外字段：
         *     · tag 命名（比如 v3.0-critical）会污染版本号，版本比较器要跟着改；
         *     · GitHub Release 没有自定义布尔字段，除非另发一个 JSON 去标记，
         *       而那又多一个"要同步维护"的东西。
         *   一句话写在正文里，人一眼看得懂、机器一次字符串匹配就能认。
         */
        /** 是否「重要更新」（2026-12-04）。 */
        val critical: Boolean = false,
        /** GitHub Release 的发布时间（ISO 8601 原文）；用于紧急更新对比与展示。 */
        val publishedAt: String = "",
        /** 发布时间的毫秒时间戳（解析失败为 0）；用于与安装时间/其它紧急版本比较。 */
        val publishedAtMs: Long = 0L
    )

    /** 云端公告条目（announcements 数组）；支持正文、链接与图片。 */
    data class Announcement(
        val id: String = "",
        val title: String = "公告",
        val text: String = "",
        val updatedAt: String = "",
        val link: String = "",
        val linkText: String = "",
        val image: String = ""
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
        val passwordHash: String,
        /** 云端实时公告（update.json 的 announcement 字段），空表示当前没有公告 */
        val announcement: String = "",
        val announcementTitle: String = "公告",
        val announcementId: String = "",
        val announcementUpdatedAt: String = "",
        val announcementLink: String = "",
        val announcementLinkText: String = "",
        val announcementImage: String = "",
        /** 云端保留的全部公告（含历史），顺序按云端数组原样（一般最新在前）。 */
        val announcements: List<Announcement> = emptyList()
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
    fun config(repo: String): Result<Config> =
        configResult(repo).recoverCatching { Config("public", "", "") }

    /** 读取 update.json 原始结果：网络失败返回 failure（公告轮询据此保留旧公告，不清空）。 */
    fun configResult(repo: String): Result<Config> = try {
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
        Result.failure(lastErr ?: IllegalStateException("公告配置读取失败"))
    } catch (t: Throwable) {
        Log.w(TAG, "config fail: ${t.message}")
        Result.failure(t)
    }

    /**
     * 从**官方网站**拉取实时公告（docs/announcement.json）。
     * 2026-12-31：公告不再从 GitHub raw / update.json 获取，改用官方地址；
     * 网络失败时返回 failure，由 CloudAnnouncement 保留上一条公告。
     */
    fun officialAnnouncementResult(): Result<Config> = try {
        val url = "$OFFICIAL_ANNOUNCEMENT_URL?ts=${System.currentTimeMillis()}"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 6_000
            setRequestProperty("User-Agent", "MIMUPro-Announcement")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Pragma", "no-cache")
        }
        try {
            val code = conn.responseCode
            require(code in 200..299) { "官方公告接口 HTTP $code" }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            Result.success(parseConfig(JSONObject(text)))
        } finally {
            conn.disconnect()
        }
    } catch (t: Throwable) {
        Log.w(TAG, "official announcement fail: ${t.message}")
        Result.failure(t)
    }

    private fun parseConfig(o: JSONObject): Config {
        val list = ArrayList<Announcement>()
        o.optJSONArray("announcements")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val text = item.optString("text", item.optString("content", "")).trim()
                if (text.isEmpty()) continue
                list.add(
                    Announcement(
                        id = item.optString("id", "").trim().ifBlank { "notice-${i + 1}" },
                        title = item.optString("title", "公告").trim().ifBlank { "公告" },
                        text = text,
                        updatedAt = item.optString("updated_at", item.optString("date", "")).trim(),
                        link = item.optString("link", item.optString("url", "")).trim(),
                        linkText = item.optString("link_text", item.optString("linkText", "")).trim(),
                        image = item.optString("image", item.optString("image_url", item.optString("img", ""))).trim()
                    )
                )
            }
        }
        return Config(
            channel = o.optString("channel", "public"),
            note = o.optString("note", ""),
            passwordHash = o.optString("password_hash", ""),
            announcement = o.optString("announcement", ""),
            announcementTitle = o.optString("announcement_title", "公告").ifBlank { "公告" },
            announcementId = o.optString("announcement_id", ""),
            announcementUpdatedAt = o.optString("announcement_updated_at", ""),
            announcementLink = o.optString("announcement_link", o.optString("announcement_url", "")).trim(),
            announcementLinkText = o.optString("announcement_link_text", "").trim(),
            announcementImage = o.optString("announcement_image", o.optString("announcement_img", "")).trim(),
            announcements = list
        )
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
            return parseConfig(JSONObject(text))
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
     *   使用者看到的就是永远「网络超时」。
     *   现在按顺序尝试多个端点，第一个通了就用：
     *     1) 官方 API（境外 / 代理正常时最快）
     *     2) gh-proxy.com 的 API 反代（2026-11 实测可用，0.9s 返回）
     *   每个端点独立超时，全部失败才报错，并把最后一次原因带回去。
     *
     * @param repo "owner/repo"
     * @return Result.success(Release) 或 failure(带中文原因的异常)
     */
    /** 一次「全量更新检查」的结论：最新版、紧急更新、是否命中以及全部发行版。 */
    data class CheckResult(
        val latest: Release?,
        val urgent: Release?,
        val releases: List<Release>,
        /** 云端所有发行版里，综合版本名 / 内部版本号 / 紧急更新 / 发布日期算出的最该提示的一版。 */
        val candidate: Release?
    )

    /**
     * 拉取仓库中所有发行版（最多一页 100 条），不做"只取最新"的截断。
     * 这样紧急更新比对可以拿到云端全部紧急版本，而不是只看最新版有没有标记。
     */
    fun allReleases(repo: String): Result<List<Release>> = try {
        val path = repo.trim().trimEnd('/')
        require(path.contains('/')) { "仓库要写成 owner/repo" }
        var last: Throwable? = null
        var out: Result<List<Release>>? = null
        for (base in API_BASES) {
            try {
                out = Result.success(fetchAllReleases(base, path))
                break
            } catch (t: Throwable) {
                last = t
                Log.w(TAG, "端点失败 " + base + " : " + t.message)
            }
        }
        out ?: Result.failure(
            IllegalStateException(
                "所有线路都连不上（最后一条：" + (last?.message ?: "未知") + "），请检查网络后重试"
            )
        )
    } catch (t: Throwable) {
        Log.w(TAG, "allReleases fail: ${t.message}")
        Result.failure(
            if (t is IllegalArgumentException) t
            else IllegalStateException("网络请求失败：${t.message ?: t.javaClass.simpleName}")
        )
    }

    /** 拉取最新 release（保留旧调用；内部从全部发行版里按版本比较器挑最新）。 */
    fun latest(repo: String): Result<Release> = allReleases(repo).mapCatching { list ->
        pickNewest(list) ?: throw IllegalStateException("仓库里还没有发行版")
    }

    /**
     * 全量更新检查：
     *   · latest  = 云端版本号最大的发行版；
     *   · urgent  = 云端所有带「此版本为重要更新」的发行版里，比本机新（版本名/内部版本号/发布日期）的
     *               最新紧急版本；
     *   · candidate = 所有发行版里最该提示本机升级的一版（包含普通新版与紧急更新）。
     */
    fun checkAll(
        repo: String,
        localName: String,
        localCode: Int,
        installedAtMs: Long = 0L
    ): Result<CheckResult> = allReleases(repo).map { list ->
        val sorted = list.sortedWith(descendingReleaseComparator())
        val latest = sorted.firstOrNull()
        val urgentList = sorted.filter { it.critical }
        val urgent = pickUrgent(sorted, localName, localCode, installedAtMs)
        val candidate = sorted.firstOrNull {
            isReleaseApplicable(it, localName, localCode, installedAtMs)
        } ?: urgent
        Log.i(
            TAG,
            "紧急更新比对：云端共 ${list.size} 个版本，其中紧急 ${urgentList.size} 个；本机 $localName ($localCode)"
        )
        urgentList.forEach {
            Log.i(
                TAG,
                "紧急候选 ${it.tag} versionCode=${it.versionCode ?: 0} 发布日期=${it.publishedAt.ifBlank { "未知" }}"
            )
        }
        if (urgent != null) {
            Log.i(
                TAG,
                "激活紧急更新：${urgent.tag} (versionCode=${urgent.versionCode ?: 0}, 发布日期=${urgent.publishedAt.ifBlank { "未知" }})"
            )
        } else {
            Log.i(TAG, "紧急更新比对结果：当前没有比本机更新的紧急版本")
        }
        CheckResult(latest = latest, urgent = urgent, releases = sorted, candidate = candidate)
    }

    private fun pickNewest(list: List<Release>): Release? =
        list.sortedWith(descendingReleaseComparator()).firstOrNull()

    private fun pickUrgent(
        sorted: List<Release>,
        localName: String,
        localCode: Int,
        installedAtMs: Long
    ): Release? = sorted.firstOrNull {
        it.critical && isReleaseApplicable(it, localName, localCode, installedAtMs)
    }

    /** 云端某一版是否应提示本机更新：版本名/内部版本号命中，或同版本重新发布且发布日期晚于安装时间。 */
    private fun isReleaseApplicable(
        r: Release,
        localName: String,
        localCode: Int,
        installedAtMs: Long
    ): Boolean {
        val remoteName = r.tag.ifBlank { r.name }
        if (UpdateJudge.isUpdateAvailable(localName, localCode, remoteName, r.versionCode)) return true
        val sameVersion = UpdateJudge.compare(localName, localCode, remoteName, r.versionCode) == 0
        return sameVersion && r.publishedAtMs > 0L && r.publishedAtMs > installedAtMs
    }

    /** 排序规则：版本名+内部版本号优先，其次发布日期（降序）。 */
    private fun descendingReleaseComparator(): Comparator<Release> = Comparator { a, b ->
        val aName = a.tag.ifBlank { a.name }
        val bName = b.tag.ifBlank { b.name }
        // UpdateJudge.compare(local=b, remote=a) > 0 表示 a 更新
        val versionCmp = UpdateJudge.compare(bName, b.versionCode ?: 0, aName, a.versionCode)
        if (versionCmp != 0) return@Comparator -versionCmp
        val codeCmp = (b.versionCode ?: 0).compareTo(a.versionCode ?: 0)
        if (codeCmp != 0) return@Comparator codeCmp
        b.publishedAtMs.compareTo(a.publishedAtMs)
    }

    /** 单端点拉取全部发行版，失败时抛异常由上层换下一个端点。 */
    private fun fetchAllReleases(base: String, path: String): List<Release> {
        val conn = (URL(base + "/repos/" + path + "/releases?per_page=100")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 7_000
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
            val arr = org.json.JSONArray(text)
            val out = ArrayList<Release>()
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                if (it.optBoolean("draft", false)) continue
                val tag = it.optString("tag_name", "").ifBlank { it.optString("name", "") }
                val name = it.optString("name", tag).ifBlank { tag }
                val body = it.optString("body", "")
                val code = UpdateJudge.parseReleaseVersionCode(tag, name, body)
                val publishedAt = it.optString("published_at", "")
                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L
                val assets = it.optJSONArray("assets")
                if (assets != null) {
                    for (ai in 0 until assets.length()) {
                        val a = assets.optJSONObject(ai) ?: continue
                        val n = a.optString("name", "")
                        if (n.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "")
                            apkName = n
                            apkSize = a.optLong("size", 0L)
                            break
                        }
                    }
                }
                out.add(
                    Release(
                        tag = tag,
                        name = name,
                        pageUrl = it.optString("html_url", ""),
                        notes = body,
                        apkUrl = apkUrl,
                        apkName = apkName,
                        apkSize = apkSize,
                        versionCode = code,
                        critical = body.contains(CRITICAL_TAG, ignoreCase = true),
                        publishedAt = publishedAt,
                        publishedAtMs = parseIsoTime(publishedAt)
                    )
                )
            }
            if (out.isEmpty()) throw IllegalStateException("仓库里还没有发行版")
            return out
        } finally {
            conn.disconnect()
        }
    }

    private fun parseIsoTime(s: String): Long = try {
        if (s.isBlank()) 0L else {
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
            fmt.parse(s)?.time ?: 0L
        }
    } catch (_: Throwable) {
        0L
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
    /**
     * 「重要更新」标记文案（2026-12-04）。
     *
     * 发版时在 Release 正文里写上这一句，客户端就会把这次更新当成强制的：
     * 不装新版就无法继续使用应用。文案必须一字不差 —— 这是两端约定的协议。
     */
    const val CRITICAL_TAG = "此版本为重要更新"

    /** 兼容旧调用：只按 versionName 比较（新代码请用带 versionCode 的版本）。 */
    fun isNewer(current: String, remote: String): Boolean =
        UpdateJudge.isNewer(current, 0, remote, null)

    /** 版本名 + 内部版本号一起判定远端是否比本机新。 */
    fun isNewer(
        currentName: String,
        currentCode: Int,
        remoteName: String,
        remoteCode: Int?
    ): Boolean = UpdateJudge.isNewer(currentName, currentCode, remoteName, remoteCode)

    /** 把字节数变成 "2.6 MB" 这种。 */
    fun sizeText(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    }
}
