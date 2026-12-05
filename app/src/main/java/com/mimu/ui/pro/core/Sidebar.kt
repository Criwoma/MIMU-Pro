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
 *   · 没有悬浮窗权限时直接用 root 授予 appops，省掉使用者去系统设置里翻；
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

    /** 面板列数：一组两列（需求「这一组整整有两列」）。 */
    const val COLS = 2

    /** 最多放几个应用：两列 × 6 行，再多面板就要滚很久。 */
    const val MAX_APPS = 12

    /** 开关属性：SystemUI 侧的 SidebarHook 每秒读一次。 */
    private const val PROP_ON = "persist.mimupro.sidebar"

    /**
     * 应用列表：**一条一个属性**（persist.mimupro.sb.N）。
     *
     * ★ 为什么不是一个逗号串：系统属性的值有长度上限（实测 91 字节），
     *   4~5 个包名就写不进去了（setprop 直接报 "value too long"）。
     *   改成 count + 逐条，长度只受单条包名限制。
     */
    private const val PROP_COUNT = "persist.mimupro.sb.count"
    private const val PROP_ITEM = "persist.mimupro.sb."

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

    /**
     * 开启 / 关闭侧边栏（2026-11-29 改为**属性驱动**）。
     *
     * ★ 不再起前台服务：栏由 SystemUI 进程持有（见 hook/SidebarHook.kt），
     *   所以这里只做两件事 —— 落盘偏好、把开关写进系统属性。
     *   顺带解决了两个老问题：不需要悬浮窗权限、不需要常驻通知。
     */
    fun set(c: Context, on: Boolean) {
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_ON, on).apply()
        Root.setProp(PROP_ON, if (on) 1 else 0)
        // 同步一次应用列表，避免首次开启时栏里是空的
        syncAppsProp(c)
    }

    /** 把当前应用列表写进属性（SystemUI 侧读这个）。 */
    fun syncAppsProp(c: Context) {
        writeProps(apps(c))
    }

    /**
     * 把一份列表写进系统属性。
     *
     * ★ 单独拆出来是有原因的：以前 setApps 走的是「先写偏好 → 再调 syncAppsProp」，
     *   而 syncAppsProp 里又去 [apps] 拿列表 —— 但 [apps] 现在优先读属性，
     *   属性那时还是**旧的**，于是刚写进偏好的新列表立刻被旧值覆盖回写，属性也照旧。
     *   使用者看到的就是「在设置页勾了应用，退出再进来又没了」。
     *   这里直接拿传入的列表写属性，不再经过 [apps]。
     */
    private fun writeProps(list: List<String>) {
        list.forEachIndexed { i, pkg -> Root.setProp(PROP_ITEM + i, pkg) }
        Root.setProp(PROP_COUNT, list.size)
    }

    /** 当前是否拿到了悬浮窗权限（用于界面提示）。 */
    fun canDraw(c: Context): Boolean = Settings.canDrawOverlays(c)

    // ---------------- 应用列表 ----------------

    /**
     * 使用者选中的应用包名（按选择顺序）。
     *
     * ★ v3.4：两组并成一组，一组两列。**旧版的第二组数据不会丢** ——
     *   读的时候按「第一组在前、第二组接在后」合并去重，然后落盘并清掉旧键。
     *   使用者配过就尊重选择（哪怕只有 1 个、甚至 0 个），只过滤已卸载的包；
     *   从未配置才给默认集。
     */
    fun apps(c: Context): List<String> {
        // ★ 先看系统属性：＋ 号 / 长按的增删改都发生在 SystemUI 进程，只写属性、
        //   写不到 App 的偏好。若这里只认偏好，下一次 [set] 同步回去就会把刚加的抹掉
        //   （正是「显示已添加、侧边栏里却没有」的根因）。
        val propCount = sysProp(PROP_COUNT)
        if (propCount != null) {
            val n = propCount.toIntOrNull() ?: 0
            val fromProp = (0 until n.coerceIn(0, MAX_APPS))
                .mapNotNull { sysProp(PROP_ITEM + it)?.takeIf { p -> p.isNotBlank() } }
            val valid = fromProp.filter { launchIntent(c, it) != null }.take(MAX_APPS)
            // 顺手回写偏好，两个数据源从此一致（属性里的已卸载项也一并清掉）
            write(c, valid)
            return valid
        }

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
    fun setApps(c: Context, pkgs: List<String>) {
        write(c, pkgs)
        // ★ 2026-11-29：列表变了要立刻告诉 SystemUI 那侧。
        //   注意必须写**传入的这份**，不能用 apps(c) 再取一遍（原因见 writeProps）
        writeProps(pkgs)
    }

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

    /** 读系统属性。App 进程读 persist.* 一般被允许；读不到返回 null。 */
    private fun sysProp(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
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
