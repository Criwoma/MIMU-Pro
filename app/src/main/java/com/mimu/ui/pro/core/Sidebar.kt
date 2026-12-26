package com.mimu.ui.pro.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.provider.Settings

/**
 * Sidebar —— 侧边栏的数据层（2026-12-05 重写）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这一版只解决一件事：**列表只有一份**
 * ══════════════════════════════════════════════════════════════════════
 *  上一版同时往 SharedPreferences 和系统属性里存应用列表，两个进程各写各的，
 *  于是反复出现「设置页勾了、面板里没有」「勾了退出再进来又变回去」。
 *  改一处读取顺序就会把写入路径搞坏，属于结构问题 —— 修不干净。
 *
 *  现在：**属性是唯一来源**。
 *    · 面板（系统界面进程）读写属性；
 *    · 应用侧也只读写属性（靠 root 的 setprop/resetprop）；
 *    · 偏好里只留一个开关的布尔值，不再存列表。
 *  谁写都写在同一份数据上，读之前一定是最新的，不存在谁覆盖谁。
 *
 *  为什么用「一条一个属性」而不是一个 JSON 串：系统属性单值有长度上限
 *  （实测 91 字节），四五个包名就写不进去。拆成 count + 逐条，长度只受单条限制。
 */

object Sidebar {

    const val PREF_ON = "sidebar_on"

    /** 面板列数：一组两列。 */
    const val COLS = 2

    /** 最多放几个应用：两列 × 8 行，上限 15。 */
    const val MAX_APPS = 15

    private const val PROP_ON = "persist.mimupro.sidebar"
    private const val PROP_COUNT = "persist.mimupro.sb.count"
    private const val PROP_ITEM = "persist.mimupro.sb."

    /** 第一次开启时如果一条都没有，用这几个常见应用垫底（装了才算）。 */
    private val DEFAULT_APPS = listOf(
        "com.android.settings",
        "com.android.deskclock",
        "com.android.calculator2",
        "com.android.music",
        "com.android.calendar",
        "com.android.camera2"
    )

    private fun prefs(c: Context) =
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)

    /**
     * 侧边栏是否开着。
     *
     * ★ 以**属性**为准，偏好只作兜底：属性是系统界面那侧真正看的东西。
     *   之前只读偏好，出现过"开关显示开着、右缘却根本没有把手"——
     *   因为面板里的「关闭」曾直接改了属性、没改偏好，两边就此分叉。
     *   现在真开关只认属性，偏好仅用于属性还没写过的第一次。
     */
    fun isOn(c: Context): Boolean {
        val p = prop(PROP_ON)
        if (p != null) return p == "1"
        return prefs(c).getBoolean(PREF_ON, false)
    }

    /**
     * 开启 / 关闭侧边栏。
     *
     * 栏本身由系统界面进程持有（见 hook/SidebarHook），这里只落一个开关状态并通知过去。
     * 首次开启且列表为空时垫一批默认应用 —— 否则开了是一片空白，看着像坏的。
     */
    fun set(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(PREF_ON, on).apply()
        Root.setProp(PROP_ON, if (on) 1 else 0)
        if (on && apps(c).isEmpty()) {
            val seed = DEFAULT_APPS.filter { launchIntent(c, it) != null }
                .ifEmpty { launchableApps(c).take(6).map { it.packageName } }
            if (seed.isNotEmpty()) writeProps(seed.take(MAX_APPS))
        }
    }

    /**
     * 面板里的应用（按显示顺序）。
     *
     * 只认属性 —— 这是唯一来源。读的时候顺手过滤已卸载的包，避免面板上出现空圆圈。
     */
    fun apps(c: Context): List<String> {
        val count = prop(PROP_COUNT)?.toIntOrNull() ?: return emptyList()
        return (0 until count.coerceIn(0, MAX_APPS))
            .mapNotNull { prop(PROP_ITEM + it)?.takeIf { p -> p.isNotBlank() } }
            .filter { launchIntent(c, it) != null }
            .take(MAX_APPS)
    }

    /** 保存整份列表（保持传入顺序）。 */
    fun setApps(c: Context, pkgs: List<String>) {
        writeProps(pkgs.take(MAX_APPS))
    }

    /** 追加一个应用（已经在里面就不动）。 */
    fun add(c: Context, pkg: String) {
        val cur = apps(c)
        if (pkg in cur || cur.size >= MAX_APPS) return
        writeProps(cur + pkg)
    }

    /** 移除一个应用。 */
    fun remove(c: Context, pkg: String) {
        val cur = apps(c)
        if (pkg !in cur) return
        writeProps(cur - pkg)
    }

    /**
     * 把一份列表写进属性。
     *
     * ★ 先把 15 个槽位全清一遍再写：只写前 N 个的话，删掉一项之后旧的第 N 个
     *   还留着包名，下次多读一格就"复活"了。清空是幂等的。
     *
     * ★ 合并成**一条 shell 命令**执行：16 个属性如果逐个 setProp，就是 16 次 su
     *   进程创建（每次几十到上百毫秒），保存一次要愣好几秒。拼成一条命令只起一次 su，
     *   而且写的过程中不会有"只写了一半"的中间状态被巡检读到。
     */
    private fun writeProps(list: List<String>) {
        val size = list.size.coerceAtMost(MAX_APPS)
        val sb = StringBuilder()
        for (i in 0 until MAX_APPS) {
            val v = list.getOrElse(i) { "" }
            val q = if (v.isBlank()) "''" else "'$v'"
            sb.append("setprop ${PROP_ITEM}$i $q 2>/dev/null; ")
            sb.append("resetprop -n ${PROP_ITEM}$i $q 2>/dev/null; ")
        }
        sb.append("setprop $PROP_COUNT $size 2>/dev/null; ")
        sb.append("resetprop -n $PROP_COUNT $size 2>/dev/null")
        Root.exec(sb.toString(), dedupKey = "sidebar:list")
    }

    private fun prop(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    // ---------------- 供界面使用的小工具 ----------------

    /** 当前是否拿到了悬浮窗权限（仅用于界面提示，实际绘制在系统界面进程）。 */
    fun canDraw(c: Context): Boolean = Settings.canDrawOverlays(c)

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
