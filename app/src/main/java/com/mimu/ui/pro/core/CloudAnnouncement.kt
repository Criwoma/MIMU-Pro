package com.mimu.ui.pro.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import java.security.MessageDigest

/**
 * CloudAnnouncement —— 云端实时公告（来源：官方网站 announcement.json）。
 *
 * 规则：
 * - 公告统一从官方网站地址 https://criwoma.github.io/MIMU-Pro/announcement.json 获取；
 * - `announcement` 非空即作为当前公告，实时由官方接口派发；
 * - 公告身份 = announcement_id + announcement_updated_at + 正文内容哈希：
 *   云端只要改了正文，身份就变化，会重新弹出提示；
 * - 用户点「知道了」只记录这个身份，不会影响下次云端更新公告；
 * - 网络失败保留上一次公告，不清空。
 */
object CloudAnnouncement {

    data class Notice(
        val id: String,
        val title: String,
        val text: String,
        val updatedAt: String
    )

    private const val PREF = "mimu_settings"
    private const val KEY_SEEN = "cloud_announcement_seen_id"

    /** 当前云端公告（null = 云端没有公告或还没拉到）。Compose 可直接订阅。 */
    val current = mutableStateOf<Notice?>(null)

    /** 已读公告身份；界面据此决定是否弹出。 */
    val dismissedId = mutableStateOf("")

    @Volatile private var initialized = false
    @Volatile private var fetching = false

    fun init(c: Context) {
        if (initialized) return
        initialized = true
        dismissedId.value = c.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_SEEN, "").orEmpty()
    }

    fun dismiss(c: Context, notice: Notice) {
        val app = c.applicationContext
        app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY_SEEN, notice.id).apply()
        dismissedId.value = notice.id
    }

    /** 从官方网站的 announcement.json 拉一次公告；可反复调用实现实时轮询。 */
    fun refreshAsync(c: Context) {
        init(c)
        if (fetching) return
        fetching = true
        val app = c.applicationContext
        Thread({
            try {
                UpdateChecker.officialAnnouncementResult().onSuccess { cfg ->
                    val next = buildNotice(cfg)
                    Handler(Looper.getMainLooper()).post {
                        current.value = next
                    }
                }
            } catch (_: Throwable) {
                // 网络失败保留现有公告
            } finally {
                fetching = false
            }
        }, "cloud-announcement").start()
    }

    private fun buildNotice(cfg: UpdateChecker.Config): Notice? {
        val text = cfg.announcement.trim()
        if (text.isEmpty()) return null
        val title = cfg.announcementTitle.trim().ifBlank { "公告" }
        val hash = sha1("$title\n$text").take(12)
        val id = listOf(
            cfg.announcementId.trim().ifBlank { "notice" },
            cfg.announcementUpdatedAt.trim().ifBlank { "-" },
            hash
        ).joinToString(":")
        return Notice(id = id, title = title, text = text, updatedAt = cfg.announcementUpdatedAt.trim())
    }

    private fun sha1(s: String): String = try {
        val md = MessageDigest.getInstance("SHA-1")
        md.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    } catch (_: Throwable) {
        s.hashCode().toUInt().toString(16)
    }
}
