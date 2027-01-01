package com.mimu.ui.pro.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * CloudAnnouncement —— 云端实时公告（来源：官方网站 announcement.json）。
 *
 * 2027-01-01 升级：
 * - 除了当前公告（current），还保留云端全部公告列表（all），供「云端公告」页面查看；
 * - 支持公告正文、链接（link / link_text）与图片（image）；
 * - 云端 JSON 的 `announcements` 数组保留历史公告；旧的单条 `announcement` 字段仍兼容；
 * - 拉取成功后把列表缓存到本地，网络失败或离线时保留上一次内容，不清空；
 * - 公告身份 = announcement_id + announcement_updated_at + 正文内容哈希：
 *   云端只要改了正文，身份就变化，会重新弹出提示；
 * - 2027-01-01 新需求：公告每次启动默认都会弹出；点「知道了」只关闭本次启动的弹窗，
 *   下次启动仍会弹出；只有点「不再提醒」才会持久关闭启动弹窗，直到用户在公告页恢复。
 *   旧的「记住同一条公告永久已读」持久逻辑已移除，避免重启后不再弹出。
 *
 * 备注：云端目前仍用 GitHub Pages（官方地址）；Cloudflare 迁移暂时不做，
 * 以后迁移时只需要把 UpdateChecker.OFFICIAL_ANNOUNCEMENT_URL 指向新的 Cloudflare 地址。
 */
object CloudAnnouncement {

    data class Notice(
        val id: String,
        val title: String,
        val text: String,
        val updatedAt: String,
        val link: String = "",
        val linkText: String = "",
        val image: String = ""
    )

    private const val PREF = "mimu_settings"
    private const val KEY_MUTED = "cloud_announcement_muted"
    private const val KEY_CACHE = "cloud_announcement_cache"

    /** 当前云端公告（null = 云端没有公告或还没拉到）。Compose 可直接订阅。 */
    val current = mutableStateOf<Notice?>(null)

    /** 云端全部公告（最新在前）。 */
    val all = mutableStateOf<List<Notice>>(emptyList())

    /** 本次启动内已关闭的公告身份（只在本次进程有效，重启后自动清空）。 */
    val dismissedId = mutableStateOf("")

    /** 用户是否选择了「不再提醒」：持久保存，开启后启动时不再自动弹出公告。 */
    val muted = mutableStateOf(false)

    /** 最近一次刷新是否正在进行/失败（列表页可用来显示提示，不参与弹窗判断）。 */
    val refreshing = mutableStateOf(false)
    val lastError = mutableStateOf("")

    @Volatile private var initialized = false
    @Volatile private var fetching = false

    fun init(c: Context) {
        if (initialized) return
        initialized = true
        val app = c.applicationContext
        val sp = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        // 每次进程启动都重置本次弹窗关闭状态：只要没选「不再提醒」，公告就会再次弹出
        dismissedId.value = ""
        muted.value = sp.getBoolean(KEY_MUTED, false)
        // 清理旧版遗留的持久已读键，避免干扰新的“每次启动弹出”逻辑
        try {
            sp.edit().remove("cloud_announcement_seen_id").apply()
        } catch (_: Throwable) {
        }
        loadCache(sp)
    }

    /** 「知道了」：只关闭本次启动的弹窗，不持久化；下次启动仍会弹出。 */
    fun dismiss(c: Context, notice: Notice) {
        dismissedId.value = notice.id
    }

    /** 「不再提醒」：持久关闭启动公告弹窗。 */
    fun mute(c: Context, notice: Notice?) {
        val app = c.applicationContext
        app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MUTED, true).apply()
        muted.value = true
        if (notice != null) dismissedId.value = notice.id
    }

    /** 在「云端公告」页手动恢复每次启动提醒（下次启动生效）。 */
    fun unmute(c: Context) {
        val app = c.applicationContext
        app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MUTED, false).apply()
        muted.value = false
        dismissedId.value = current.value?.id.orEmpty()
    }

    /** 手动刷新（列表页「刷新」按钮也会调用）。 */
    fun refreshNow(c: Context) {
        lastError.value = ""
        refreshAsync(c)
    }

    /** 从官方网站的 announcement.json 拉一次公告；可反复调用实现实时轮询。 */
    fun refreshAsync(c: Context) {
        init(c)
        if (fetching) return
        fetching = true
        refreshing.value = true
        val app = c.applicationContext
        Thread({
            try {
                UpdateChecker.officialAnnouncementResult().onSuccess { cfg ->
                    val (list, cur) = buildNotices(cfg)
                    Handler(Looper.getMainLooper()).post {
                        all.value = list
                        current.value = cur
                        lastError.value = ""
                        saveCache(app, list)
                    }
                }.onFailure { t ->
                    Handler(Looper.getMainLooper()).post {
                        lastError.value = "刷新失败：" + (t.message ?: "网络不可用")
                    }
                }
            } catch (t: Throwable) {
                Handler(Looper.getMainLooper()).post {
                    lastError.value = "刷新失败：" + (t.message ?: "未知原因")
                }
            } finally {
                fetching = false
                Handler(Looper.getMainLooper()).post { refreshing.value = false }
            }
        }, "cloud-announcement").start()
    }

    private fun buildNotices(cfg: UpdateChecker.Config): Pair<List<Notice>, Notice?> {
        val fromArray = ArrayList<Notice>()
        cfg.announcements.forEachIndexed { idx, a ->
            val text = a.text.trim()
            if (text.isEmpty()) return@forEachIndexed
            fromArray.add(
                Notice(
                    id = a.id.trim().ifBlank { "notice-${idx + 1}" },
                    title = a.title.trim().ifBlank { "公告" },
                    text = text,
                    updatedAt = a.updatedAt.trim(),
                    link = a.link.trim(),
                    linkText = a.linkText.trim(),
                    image = a.image.trim()
                )
            )
        }
        val topText = cfg.announcement.trim()
        val top: Notice? = if (topText.isEmpty()) null else {
            val title = cfg.announcementTitle.trim().ifBlank { "公告" }
            val hash = sha1("$title\n$topText").take(12)
            val baseId = cfg.announcementId.trim().ifBlank { "notice" }
            val updated = cfg.announcementUpdatedAt.trim()
            val matched = fromArray.firstOrNull {
                it.id == baseId || (it.title == title && it.text == topText)
            }
            Notice(
                id = "$baseId:$updated:$hash",
                title = title,
                text = topText,
                updatedAt = updated,
                link = cfg.announcementLink.trim().ifBlank { matched?.link.orEmpty() },
                linkText = cfg.announcementLinkText.trim().ifBlank { matched?.linkText.orEmpty() },
                image = cfg.announcementImage.trim().ifBlank { matched?.image.orEmpty() }
            )
        }
        val merged = ArrayList<Notice>()
        if (top != null) merged.add(top)
        fromArray.forEach { n ->
            val duplicate = merged.any {
                it.id == n.id || (it.title == n.title && it.text == n.text)
            }
            if (!duplicate) merged.add(n)
        }
        val cur = top ?: merged.firstOrNull()
        return merged to cur
    }

    private fun saveCache(c: Context, list: List<Notice>) {
        try {
            val arr = JSONArray()
            list.forEach { n ->
                arr.put(
                    JSONObject()
                        .put("id", n.id)
                        .put("title", n.title)
                        .put("text", n.text)
                        .put("updated_at", n.updatedAt)
                        .put("link", n.link)
                        .put("link_text", n.linkText)
                        .put("image", n.image)
                )
            }
            c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putString(KEY_CACHE, arr.toString()).apply()
        } catch (_: Throwable) {
        }
    }

    private fun loadCache(sp: android.content.SharedPreferences) {
        try {
            val raw = sp.getString(KEY_CACHE, null)?.takeIf { it.isNotBlank() } ?: return
            val arr = JSONArray(raw)
            val list = ArrayList<Notice>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text", "").trim()
                if (text.isEmpty()) continue
                list.add(
                    Notice(
                        id = o.optString("id", "").trim().ifBlank { "notice-${i + 1}" },
                        title = o.optString("title", "公告").trim().ifBlank { "公告" },
                        text = text,
                        updatedAt = o.optString("updated_at", "").trim(),
                        link = o.optString("link", "").trim(),
                        linkText = o.optString("link_text", "").trim(),
                        image = o.optString("image", "").trim()
                    )
                )
            }
            if (list.isNotEmpty()) {
                all.value = list
                current.value = list.firstOrNull()
            }
        } catch (_: Throwable) {
        }
    }

    private fun sha1(s: String): String = try {
        val md = MessageDigest.getInstance("SHA-1")
        md.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    } catch (_: Throwable) {
        s.hashCode().toUInt().toString(16)
    }
}
