package com.mimu.ui.pro.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log

/**
 * SettingsShortcut —— 「设置捷径」的数据层。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这是什么
 * ══════════════════════════════════════════════════════════════════════
 *  把**任意应用**的入口挂到系统设置首页，和 MIMU Pro 自己的那条入口并排。
 *  使用者点一下就是从设置直接跳进那个 App —— 手表屏幕小、桌面图标又挤，
 *  把常用的东西塞进"本来就要进去翻"的设置页，比多划一屏找图标快得多。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么配置要写到 /data/local/tmp，而不是 shared_prefs
 * ══════════════════════════════════════════════════════════════════════
 *  注入发生在 **com.android.settings 进程**里，它和我们不是同一个 uid，
 *  读不到 /data/data/com.mimu.ui.pro/shared_prefs（660，只有本 App 能读）。
 *
 *  唯一干净的中转点是不属于任何 App 的公共目录：
 *    · /data/local/tmp 权限 0771（shell:shell），other 有 x，能进目录；
 *    · 文件本身 0644，任何进程都能读；
 *    · 这个位置**不需要挂 XSharedPreferences**，也就不用为了读一行配置
 *      去依赖 legacy 的 de.robv.android.xposed 类 —— 那套在 101 引擎下不一定在。
 *
 *  写入必须走 root（App 普通权限写不进 /data/local/tmp）。
 *
 * ── 文件格式（一行一条，竖线分隔，都是纯文本，人也能直接改）──────────
 *
 *     属性：pkg|kind|component（三段；label 由 PackageManager 现取，不入属性）
 *     排障副本文件：pkg|label|kind|component（四段，仅人肉排障用）
 *
 *     kind = "launcher"  → 用 getLaunchIntentForPackage，最稳，绝大多数 App 够用
 *     kind = "activity"  → 显式组件（某些 App 的 launcher 入口不是主界面时用）
 *
 *   label 里如果本来就有竖线，会被替换成空格 —— 宁可显示名丑一点，
 *   也不能让一行配置因为一个字符解析歪掉。
 */
object SettingsShortcut {

    private const val TAG = "MIMUPro/Shortcut"

    /**
     * 中转文件路径。
     *
     * ★ 选 /data/local/tmp 而不是 /sdcard：后者在不同 ROM 上可能是
     *   FUSE/sdcardfs，settings 进程读的时候会撞到存储权限，
     *   而且 /sdcard 的挂载会让"注入时读不到"变成偶发问题。
     */
    const val FILE = "/data/local/tmp/mimu_settings_entries.txt"

    /** 一条注入项。component 只有 kind=activity / kind=mimu 时才有意义。 */
    data class Entry(
        val pkg: String,
        val label: String,
        val kind: String,
        val component: String
    )

    /** MIMU Pro 内部可加入「设置捷径」的页面。 */
    data class MimuFeature(val route: String, val label: String, val desc: String)

    const val KIND_MIMU = "mimu"
    const val MIMU_PKG = "com.mimu.ui.pro"

    /**
     * 可加入设置首页快捷入口的 MIMU Pro 功能。
     * 侧边栏已经是设置首页固定项，这里不再重复列出。
     */
    val MIMU_FEATURES: List<MimuFeature> = listOf(
        MimuFeature("island", "灵动岛", "通知、媒体、充电与相机状态"),
        MimuFeature("settings-search", "系统设置搜索", "悬浮搜索入口与独立搜索页"),
        MimuFeature("shortcut", "设置捷径", "管理设置首页快捷入口"),
        MimuFeature("perf", "性能选择", "三档性能模式与激进模式"),
        MimuFeature("chargeboost", "快充加速", "提升充电速度 · 需 Root 权限"),
        MimuFeature("cast", "无线投屏", "应用内搜索并连接设备"),
        MimuFeature("root-console", "命令行", "执行系统命令与查看 Root 授权"),
        MimuFeature("eyecare", "护眼模式", "全屏琥珀色护眼遮罩"),
        MimuFeature("appearance", "界面风格", "切换手表版 / AI / MIMUX"),
        MimuFeature("about", "关于", "版本、构建信息与开源致谢")
    )

    fun routeLabel(route: String): String =
        MIMU_FEATURES.firstOrNull { it.route == route }?.label ?: route

    fun mimuEntry(route: String): Entry = Entry(
        pkg = MIMU_PKG,
        label = routeLabel(route),
        kind = KIND_MIMU,
        component = route
    )

    /** 同一包名的外部应用只留一条；MIMU 功能按「包名 + 路由」各留一条。 */
    fun sameIdentity(a: Entry, b: Entry): Boolean =
        if (a.kind == KIND_MIMU || b.kind == KIND_MIMU)
            a.kind == b.kind && a.pkg == b.pkg && a.component == b.component
        else a.pkg == b.pkg

    /**
     * 读取当前配置（2026-11-29 重写：**只读系统属性**）。
     *
     * ★ 为什么不再读文件：文件要 root 写、还要 SELinux 上下文对，
     *   一个环境不对就整条链路断掉（表现就是"加不上、删不掉"）。
     *   而注入端本来就读 `persist.mimupro.sc.*` 这组属性 —— App 和注入端
     *   读同一份数据，才不会再出现"界面里有一条、系统设置里没有"的错位。
     *
     * ★ 属性格式与注入端（hook/SettingsHomeHook.shortcutFromProps）严格一致：
     *   `pkg|kind|component`，三段；label 不入属性（中文在属性值里不可靠），
     *   这里用 PackageManager 现取。
     */
    fun read(): List<Entry> {
        val out = ArrayList<Entry>()
        try {
            val count = prop("persist.mimupro.sc.count")?.toIntOrNull() ?: 0
            for (i in 0 until count.coerceIn(0, MAX_ENTRIES)) {
                val v = prop("persist.mimupro.sc.$i").orEmpty()
                if (v.isBlank()) continue
                val p = v.split('|')
                val pkg = p.getOrNull(0)?.trim().orEmpty()
                if (pkg.isEmpty()) continue
                val kind = p.getOrNull(1).orEmpty().ifBlank { "launcher" }
                val component = p.getOrNull(2).orEmpty()
                out.add(
                    Entry(
                        pkg = pkg,
                        label = if (kind == KIND_MIMU) routeLabel(component) else appLabel(pkg),
                        kind = kind,
                        component = component
                    )
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "read props fail: ${t.message}")
        }
        return out
    }

    /** 反射读系统属性（App 进程读 persist.* 不需要 root）。 */
    private fun prop(key: String): String? = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    /** 用 PackageManager 取应用名；取不到就退回包名。 */
    private fun appLabel(pkg: String): String = try {
        val pm = appCtx?.packageManager
        val ai = pm?.getApplicationInfo(pkg, 0)
        ai?.let { pm.getApplicationLabel(it).toString() } ?: pkg
    } catch (_: Throwable) {
        pkg
    }

    /** 写入时需要 Context 取应用名（由 MainActivity 在启动时注入）。 */
    @Volatile
    var appCtx: Context? = null

    /** 整体覆写。走 root（普通权限写不进 /data/local/tmp，也 setprop 不了 persist.*）。 */
    fun write(entries: List<Entry>): Boolean {
        val list = entries.take(MAX_ENTRIES)
        val props = StringBuilder()
        // ★ 先清空全部槽位再写：只写前 N 条的话，删掉一项后旧的槽位还留着包名，
        //   下次数量回升时那一条会"复活"（和侧边栏同一个坑）。
        for (i in 0 until MAX_ENTRIES) {
            props.append("setprop persist.mimupro.sc.$i '';")
        }
        list.forEachIndexed { i, e ->
            props.append("setprop persist.mimupro.sc.$i '${e.pkg}|${e.kind}|${e.component}';")
        }
        props.append("setprop persist.mimupro.sc.count ${list.size};")

        // ★ 2026-11-29：**属性是唯一权威**，文件只是人肉排障时的副本。
        //   写成两步：先写属性（决定成败），再尽力写文件（失败不影响结果）。
        val ok = try {
            Root.execAndWait(props.toString() + " echo done").contains("done")
        } catch (t: Throwable) {
            Log.w(TAG, "write props fail: ${t.message}")
            false
        }
        if (ok) {
            try {
                val nl = System.lineSeparator()
                val body = list.joinToString(nl) {
                    "${it.pkg}|${it.label.replace('|', ' ')}|${it.kind}|${it.component}"
                }
                val b64 = android.util.Base64.encodeToString(
                    body.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP
                )
                Root.execAndWait(
                    "echo '$b64' | base64 -d > $FILE; chmod 644 $FILE; echo done"
                )
            } catch (_: Throwable) {
            }
        }
        return ok
    }

    /** 属性通道最多支持多少条（够用就行，属性槽位是有限资源）。 */
    const val MAX_ENTRIES = 10

    fun add(e: Entry): Boolean {
        val cur = read().toMutableList()
        cur.removeAll { sameIdentity(it, e) }
        cur.add(e)
        return write(cur)
    }

    fun remove(pkg: String): Boolean = write(read().filterNot { it.pkg == pkg && it.kind != KIND_MIMU })

    fun removeMimu(route: String): Boolean =
        write(read().filterNot { it.kind == KIND_MIMU && it.component == route })

    /**
     * 可选的候选应用：所有**有 launcher 入口**的已安装应用，排除自己。
     *
     * 说明：这里不主动申请 QUERY_ALL_PACKAGES。
     * 目标机是 Android 8.1，PackageManager 默认就返回全部应用；
     * 而 targetSdk 36 在更高版本上需要 queries 声明，manifest 里已经加了
     * 一条 launcher intent 的 queries，足够列出"能从桌面点开的应用"。
     */
    fun candidates(c: Context): List<Pair<String, String>> = try {
        val pm = c.packageManager
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .asSequence()
            .filter { it.packageName != c.packageName }
            .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { it.packageName to pm.getApplicationLabel(it).toString() }
            .sortedBy { it.second.lowercase() }
            .toList()
    } catch (t: Throwable) {
        Log.w(TAG, "candidates fail: ${t.message}")
        emptyList()
    }

    /** 构造一条 launcher 类型的条目（最常用）。 */
    fun launcherEntry(c: Context, pkg: String): Entry? = try {
        val pm = c.packageManager
        val ai = pm.getApplicationInfo(pkg, 0)
        val label = pm.getApplicationLabel(ai).toString()
        Entry(pkg = pkg, label = label, kind = "launcher", component = "")
    } catch (t: Throwable) {
        null
    }

    /**
     * 给注入端用：把一条配置变成真正的 Intent。
     * 失败返回 null（注入端会跳过这一条，绝不让异常冒到设置进程）。
     */
    fun intentOf(c: Context, e: Entry): Intent? = try {
        if (e.kind == KIND_MIMU) {
            Intent().apply {
                setClassName(MIMU_PKG, "com.mimu.ui.pro.MainActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("route", e.component)
            }
        } else if (e.kind == "activity" && e.component.contains('/')) {
            val p = e.component.split('/')
            Intent(Intent.ACTION_MAIN).apply {
                setClassName(p[0], p[1].replace('$', '.'))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            c.packageManager.getLaunchIntentForPackage(e.pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    } catch (t: Throwable) {
        null
    }
}
