package com.mimu.ui.pro.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import com.mimu.ui.pro.BuildConfig

/**
 * UpdateMismatch —— 版本号不匹配但云端内部版本更高的更新确认。
 *
 * 判定：
 *   - 云端最新版本的 versionName 与本机不同；
 *   - 同时云端 versionCode 高于本机 BuildConfig.VERSION_CODE。
 * 两者同时成立时弹窗询问是否更新（只提供「是 / 否」）。
 */
object UpdateMismatch {

    /** 待确认的云端版本；null 表示当前没有需要提示的版本错配。 */
    val pending = mutableStateOf<UpdateChecker.Release?>(null)

    private const val PREF = "mimu_settings"
    private const val K_LAST = "update_mismatch_last_check"
    private const val INTERVAL_MS = 10L * 60L * 1000L

    @Volatile private var fetching = false
    @Volatile private var dismissedKey = ""

    fun promptText(r: UpdateChecker.Release): String {
        val remoteName = r.tag.ifBlank { r.name }.ifBlank { "未知版本" }
        val mismatch = UpdateJudge.isNameMismatchWithNewerCode(
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE,
            remoteName,
            r.versionCode
        )
        if (!mismatch) {
            return "检测到新版本「$remoteName」（VersionCode ${r.versionCode ?: 0}），" +
                    "当前版本为「${BuildConfig.VERSION_NAME}」（VersionCode ${BuildConfig.VERSION_CODE}）。" +
                    "是否立即更新？"
        }
        return "检测到云端版本「$remoteName」（VersionCode ${r.versionCode ?: 0}）高于本机版本" +
                "「${BuildConfig.VERSION_NAME}」（VersionCode ${BuildConfig.VERSION_CODE}），" +
                "但应用版本名称不一致。是否立即更新？"
    }

    private fun keyOf(r: UpdateChecker.Release): String =
        r.tag.ifBlank { r.name } + ":" + (r.versionCode ?: 0)

    /** 直接挂起一条更新提示（启动自动检查、全量/紧急更新比对使用）。 */
    fun offer(r: UpdateChecker.Release) {
        val key = keyOf(r)
        if (key == dismissedKey) return
        val cur = pending.value
        if (cur == null || keyOf(cur) != key) {
            pending.value = r
        }
    }

    /** 评估一次云端发行版；满足「版本名/内部版本号更新」即挂起弹窗。 */
    fun evaluate(r: UpdateChecker.Release) {
        val remoteName = r.tag.ifBlank { r.name }
        val available = UpdateJudge.isUpdateAvailable(
            BuildConfig.VERSION_NAME,
            BuildConfig.VERSION_CODE,
            remoteName,
            r.versionCode
        )
        if (!available) return
        offer(r)
    }

    fun dismiss() {
        pending.value?.let { dismissedKey = keyOf(it) }
        pending.value = null
    }

    /** 启动/回前台时后台拉一次最新版本；带 10 分钟节流，避免频繁请求 GitHub。 */
    fun checkAsync(c: Context) {
        val app = c.applicationContext
        // 启动自动更新规定：没有可用 Wi-Fi 不请求更新接口，由 AutoUpdate 提示并等待 WiFi
        if (!AutoUpdate.hasUsableWifi(app)) return
        val prefs = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(K_LAST, 0L)
        if (fetching || now - last < INTERVAL_MS) return
        prefs.edit().putLong(K_LAST, now).apply()
        fetching = true
        val repo = prefs.getString(UpdateChecker.KEY_REPO, "")
            .orEmpty()
            .ifBlank { "Criwoma/MIMU-Pro" }
        Thread({
            try {
                UpdateChecker.checkAll(
                    repo,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                    AutoUpdate.installedAtMs(app)
                ).onSuccess { result ->
                    // 全量比对：包含所有紧急版本与普通发行版的版本名/内部版本号/发布日期
                    val candidate = result.candidate ?: result.urgent
                    Handler(Looper.getMainLooper()).post {
                        candidate?.let { evaluate(it) }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                fetching = false
            }
        }, "update-mismatch").start()
    }
}
