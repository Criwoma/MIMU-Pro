package com.mimu.ui.pro.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log

/**
 * SettingsIndex —— 系统设置的页面索引（2026-11-28 新增）。
 *
 * ── 解决什么问题 ──
 *   系统设置被深度魔改：同一件事往往有两套页面（原生 AOSP 的和厂商重做的），
 *   使用者想搜「悬浮窗」，实际要去的是厂商那套「辅助功能」里的页面，
 *   不是原生 `Settings$AppDrawOverlaySettingsActivity`。
 *
 * ── 怎么区分 ──
 *   1. 先枚举 `com.android.settings` 里**可导出**的 Activity（能 startActivity 到达的）；
 *   2. 用 Activity 的 label（厂商通常填了中文名）做标题；
 *   3. 包一层「厂商优先」排序：类名里带厂商前缀 / 有中文 label 的排前面，
 *      原生 AOSP 的（类名是 Settings\$XxxActivity 且 label 为英文）排后面。
 *
 * ── 局限 ──
 *   系统设置的很多页面是 `Settings\$XxxActivity` 这种壳，真正的界面由 Fragment 渲染，
 *   光靠 Activity 名搜不到「悬浮窗」这种二级条目。所以这里配了一张**关键词表**，
 *   把常见说法映射到具体页面（见 [keywordMap]）。
 */
object SettingsIndex {

    private const val TAG = "MIMUPro/SetIndex"
    const val SETTINGS_PKG = "com.android.settings"

    /** 一个可跳转的设置页。 */
    data class Entry(
        val title: String,
        /** 用于匹配的关键词（小写），包含拼音首字母与常见别名 */
        val keywords: List<String>,
        val activity: String,
        val pkg: String = SETTINGS_PKG,
        /** 是否为厂商重做的页面（true 优先展示） */
        val vendor: Boolean = false
    ) {
        val component: ComponentName get() = ComponentName(pkg, activity)
        fun toIntent(): Intent = Intent(Intent.ACTION_MAIN).apply {
            component = this@Entry.component
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        /** 打分：标题命中 > 关键词命中；厂商页 +1 */
        fun score(q: String): Int {
            val query = q.lowercase().trim()
            if (query.isEmpty()) return 0
            var s = 0
            val t = title.lowercase()
            if (t == query) s += 100
            if (t.startsWith(query)) s += 60
            if (t.contains(query)) s += 40
            keywords.forEach { k ->
                if (k == query) s += 80
                else if (k.startsWith(query)) s += 30
                else if (k.contains(query)) s += 20
            }
            if (vendor && s > 0) s += 15
            return s
        }
    }

    /**
     * 常见说法的关键词表：把「使用者会搜的词」映射到「实际页面」。
     *
     * ★ 这张表是核心 —— 系统设置里没有「悬浮窗」这个 Activity，
     *   它藏在「辅助功能」下的「应用权限」里，光枚举 Activity 名搜不到。
     */
    private val keywordMap: List<Pair<List<String>, String>> = listOf(
        listOf("悬浮窗", "悬浮", "浮窗", "overlay", "xfw", "draw over") to "com.android.settings.Settings\$DrawOverlaySettingsActivity",
        listOf("辅助", "辅助功能", "无障碍", "accessibility", "fzgn", "wza") to "com.android.settings.Settings\$AccessibilitySettingsActivity",
        listOf("wifi", "无线", "网络", "wlan", "热点") to "com.android.settings.Settings\$WifiSettingsActivity",
        listOf("蓝牙", "bluetooth", "ly") to "com.android.settings.Settings\$BluetoothSettingsActivity",
        listOf("流量", "数据", "移动网络", "sim", "ll", "mobile") to "com.android.settings.Settings\$DataUsageSummaryActivity",
        listOf("电池", "电量", "耗电", "battery", "dc") to "com.android.settings.Settings\$BatterySaverSettingsActivity",
        listOf("显示", "亮度", "屏幕", "display", "xs", "ld") to "com.android.settings.Settings\$DisplaySettingsActivity",
        listOf("声音", "铃声", "音量", "sound", "sy", "yl") to "com.android.settings.Settings\$SoundSettingsActivity",
        listOf("应用", "程序", "app", "yy") to "com.android.settings.Settings\$ManageApplicationsActivity",
        listOf("存储", "空间", "storage", "cc", "kj") to "com.android.settings.Settings\$StorageDashboardActivity",
        listOf("位置", "定位", "gps", "location", "wz", "dw") to "com.android.settings.Settings\$LocationSettingsActivity",
        listOf("安全", "锁屏", "密码", "security", "aq", "sp") to "com.android.settings.Settings\$SecurityDashboardActivity",
        listOf("隐私", "权限", "privacy", "ys", "qx") to "com.android.settings.Settings\$PrivacySettingsActivity",
        listOf("语言", "输入法", "language", "srf") to "com.android.settings.Settings\$LanguageSettingsActivity",
        listOf("日期", "时间", "date", "time", "rq", "sj") to "com.android.settings.Settings\$DateTimeSettingsActivity",
        listOf("关于", "版本", "系统信息", "about", "gy", "bb") to "com.android.settings.Settings\$MyDeviceInfoActivity",
        listOf("开发者", "开发", "developer", "kfz", "kf") to "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity",
        listOf("恢复", "重置", "恢复出厂", "reset", "hf") to "com.android.settings.Settings\$PrivacySettingsActivity",
        listOf("账户", "账号", "account", "zh") to "com.android.settings.Settings\$AccountDashboardActivity",
        listOf("通知", "推送", "notification", "tz", "ts") to "com.android.settings.Settings\$ConfigureNotificationSettingsActivity"
    )

    @Volatile
    private var cache: List<Entry>? = null

    /** 枚举 + 缓存。第一次调用会做一次包查询，之后直接复用。 */
    fun all(ctx: Context): List<Entry> {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            val built = buildIndex(ctx)
            cache = built
            return built
        }
    }

    private fun buildIndex(ctx: Context): List<Entry> {
        val out = LinkedHashMap<String, Entry>()

        // ① 静态表：先用关键词表建一份（保证有中文标题）
        keywordMap.forEach { (keys, act) ->
            val title = keys.first()
            out[act] = Entry(
                title = title,
                keywords = keys,
                activity = act,
                vendor = true
            )
        }

        // ② 动态枚举：把设备上真实存在的 Activity 补进来（覆盖静态表里没写的页面）
        try {
            val pm = ctx.packageManager
            val info = pm.getPackageInfo(SETTINGS_PKG, PackageManager.GET_ACTIVITIES)
            val launcherIntent = Intent(Intent.ACTION_MAIN).setPackage(SETTINGS_PKG)
            info.activities?.forEach { act ->
                val name = act.name ?: return@forEach
                if (!act.exported) return@forEach
                // 只保留能被 startActivity 直接拉起的
                val probe = Intent(Intent.ACTION_MAIN).setClassName(SETTINGS_PKG, name)
                val resolvable = pm.queryIntentActivities(probe, 0).isNotEmpty()
                if (!resolvable) return@forEach

                val label = runCatching {
                    act.loadLabel(pm).toString()
                }.getOrNull().orEmpty()

                // 标题：优先用系统给的 label，没有就从类名拆
                val pretty = label.ifBlank {
                    name.substringAfterLast('.').substringAfterLast('$')
                        .removeSuffix("Activity")
                        .replace(Regex("(?<!^)(?=[A-Z])"), " ")
                }
                if (pretty.isBlank()) return@forEach

                val existing = out[name]
                if (existing == null || existing.title.isBlank()) {
                    out[name] = Entry(
                        title = pretty,
                        keywords = listOf(pretty.lowercase(), name.substringAfterLast('.').lowercase()),
                        activity = name,
                        vendor = isVendorPage(name, label)
                    )
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "enumerate fail: ${t.message}")
        }

        val list = out.values.toList()
        Log.i(TAG, "索引完成：${list.size} 个页面（厂商 ${list.count { it.vendor }} 个）")
        return list
    }

    /**
     * 判断是不是厂商重做的页面。
     *
     * 依据（按可靠性排序）：
     *   1. 有中文 label —— 原生 AOSP 的 label 是英文（"WLAN"、"Bluetooth"），
     *      厂商魔改后会填中文，这是最直接的特征；
     *   2. 类名不在 `com.android.settings.Settings$` 这个原生壳命名空间里。
     */
    private fun isVendorPage(activity: String, label: String): Boolean {
        val hasChinese = label.any { it.code in 0x4e00..0x9fff }
        if (hasChinese) return true
        return !activity.startsWith("$SETTINGS_PKG.Settings$")
    }

    /** 搜索：返回按分数倒序的结果（最多 12 条）。 */
    fun search(ctx: Context, query: String): List<Entry> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return all(ctx)
            .map { it to it.score(q) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(12)
            .map { it.first }
    }

    /** 清缓存（系统设置版本更新后调用）。 */
    fun invalidate() {
        cache = null
    }
}
