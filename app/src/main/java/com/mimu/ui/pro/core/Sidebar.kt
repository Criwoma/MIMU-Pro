package com.mimu.ui.pro.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings

/**
 * Sidebar —— 侧边栏（全局侧滑应用快捷面板）。
 *
 * ★ 这个面板放的是**应用快捷方式**，不是小工具：
 *   从桌面可启动的应用里挑几个放进面板，点一下直接拉起那个应用。
 *   选择结果存 SharedPreferences（"mimu_settings" 的 sidebar_apps 字符串集合），
 *   面板里按包名实时查图标和标题，应用被卸载就自动跳过。
 *
 * 与 [EyeCare] 同一套路：
 *   · 开关状态存 SharedPreferences，进程被杀也不丢；
 *   · 没有悬浮窗权限时直接用 root 授予 appops，省掉用户去系统设置里翻；
 *   · 真正的窗口在 [SidebarService] 里，用前台 Service 钉住进程。
 */
object Sidebar {

    const val PREF_ON = "sidebar_on"

    /** 面板里放了哪些应用（StringSet，包名）。 */
    private const val KEY_APPS = "sidebar_apps"

    /**
     * 旧版的「第二组」。
     * ★ v3.4 起两组并成一组（一组两列），这个 key 只用于**读旧数据并合并**，
     *   合并完就从偏好里删掉；不要再往里写。
     */
    private const val KEY_APPS2 = "sidebar_apps2"

    /** 面板列数：一组两列（用户要求「这一组整整有两列」）。 */
    const val COLS = 2

    /** 最多放几个应用：两列 × 6 行，再多面板就要滚很久。 */
    const val MAX_APPS = 12

    /** 一个都没配置时的兜底：常见系统应用，装了的才显示。 */
    private val DEFAULT_APPS = listOf(
        "com.android.settings",
        "com.android.deskclock",
        "com.android.calculator2",
        "com.android.music",
        "com.android.calendar",
        "com.android.camera2",
        "com.android.gallery3d",
        "com.android.email"
    )

    fun isOn(c: Context): Boolean =
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .getBoolean(PREF_ON, false)

    /** 开启 / 关闭侧边栏。 */
    fun set(c: Context, on: Boolean) {
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_ON, on).apply()

        if (on && !Settings.canDrawOverlays(c)) {
            // 有 root 时直接授予悬浮窗权限，省掉用户去设置里翻的步骤
            Root.exec(
                "appops set ${c.packageName} SYSTEM_ALERT_WINDOW allow",
                dedupKey = "sidebar_appops"
            )
        }

        val i = Intent(c, SidebarService::class.java)
        i.action = if (on) SidebarService.ACTION_SHOW else SidebarService.ACTION_HIDE
        if (on) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.startForegroundService(i)
            } else {
                c.startService(i)
            }
        } else {
            c.startService(i)
        }
    }

    /** 当前是否拿到了悬浮窗权限（用于界面提示）。 */
    fun canDraw(c: Context): Boolean = Settings.canDrawOverlays(c)

    // ---------------- 应用列表 ----------------

    /**
     * 用户选中的应用包名（按选择顺序）。
     *
     * ★ v3.4：两组并成一组，一组两列。**旧版的第二组数据不会丢** ——
     *   读的时候按「第一组在前、第二组接在后」合并去重，然后落盘并清掉旧键。
     *   用户配过就尊重选择（哪怕只有 1 个、甚至 0 个），只过滤已卸载的包；
     *   从未配置才给默认集。
     */
    fun apps(c: Context): List<String> {
        val prefs = c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
        val order1 = orderOf(prefs, KEY_APPS)
        val set1 = prefs.getStringSet(KEY_APPS, null)
        val order2 = orderOf(prefs, KEY_APPS2)
        val set2 = prefs.getStringSet(KEY_APPS2, null)
        val legacy2 = order2.isNotEmpty() || set2 != null

        // 从未配置过：给默认集里装了的；一个都没装就退到桌面应用前几个
        if (order1.isEmpty() && set1 == null && !legacy2) {
            val valid = DEFAULT_APPS.filter { launchIntent(c, it) != null }
            return if (valid.isNotEmpty()) valid.take(MAX_APPS)
            else launchableApps(c).take(MAX_APPS).map { it.packageName }
        }

        val merged = ArrayList<String>(MAX_APPS)
        fun addAll(list: List<String>) {
            for (p in list) {
                if (p.isNotBlank() && p !in merged) merged.add(p)
            }
        }
        addAll(if (order1.isNotEmpty()) order1 else set1?.toList()?.sorted() ?: emptyList())
        addAll(if (order2.isNotEmpty()) order2 else set2?.toList()?.sorted() ?: emptyList())

        val valid = merged.filter { launchIntent(c, it) != null }.take(MAX_APPS)
        // 有旧第二组就顺手迁移一次，别每次读都合并
        if (legacy2) write(c, valid)
        return valid
    }

    /** 保存面板应用（保持传入顺序）。 */
    fun setApps(c: Context, pkgs: List<String>) = write(c, pkgs)

    private fun write(c: Context, pkgs: List<String>) {
        val p = c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE).edit()
        p.putStringSet(KEY_APPS, pkgs.toSet())
        // StringSet 无顺序，另存一份「|」分隔的顺序串
        p.putString(KEY_APPS + "_order", pkgs.joinToString("|"))
        // 旧的两组键一并清掉，避免下次读又合并一遍
        p.remove(KEY_APPS2)
        p.remove(KEY_APPS2 + "_order")
        p.apply()
    }

    private fun orderOf(prefs: android.content.SharedPreferences, key: String): List<String> =
        prefs.getString(key + "_order", null)
            ?.split("|")?.filter { it.isNotBlank() } ?: emptyList()

    /** 桌面可启动的应用（按名称排序）。 */
    fun launchableApps(c: Context): List<ApplicationInfo> {
        val pm = c.packageManager
        return try {
            pm.getInstalledApplications(0)
                .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 拉起某应用的 Intent；应用不存在返回 null。 */
    fun launchIntent(c: Context, pkg: String): Intent? =
        try { c.packageManager.getLaunchIntentForPackage(pkg) } catch (_: Throwable) { null }

    /** 应用显示名。 */
    fun label(c: Context, pkg: String): String = try {
        c.packageManager.getApplicationLabel(
            c.packageManager.getApplicationInfo(pkg, 0)
        ).toString()
    } catch (_: Throwable) {
        pkg
    }

    /** 应用图标。 */
    fun icon(c: Context, pkg: String): Drawable = try {
        c.packageManager.getApplicationIcon(pkg)
    } catch (_: Throwable) {
        c.packageManager.defaultActivityIcon
    }
}
