package com.mimu.ui.pro.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import java.io.File

/**
 * SettingsShortcut —— 「设置捷径」的数据层。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这是什么
 * ══════════════════════════════════════════════════════════════════════
 *  把**任意应用**的入口挂到系统设置首页，和 MIMU Pro 自己的那条入口并排。
 *  用户点一下就是从设置直接跳进那个 App —— 手表屏幕小、桌面图标又挤，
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
 *     pkg|label|kind|component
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

    /** 一条注入项。component 只有 kind=activity 时才有意义。 */
    data class Entry(
        val pkg: String,
        val label: String,
        val kind: String,
        val component: String
    )

    /** 读取当前配置。App 自己读也走这个文件，保证「看到的」和「注入的」是同一份。 */
    fun read(): List<Entry> = try {
        val f = File(FILE)
        if (!f.exists()) emptyList()
        else f.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val p = line.split('|')
                if (p.size < 3) return@mapNotNull null
                val pkg = p[0].trim()
                if (pkg.isEmpty()) return@mapNotNull null
                Entry(
                    pkg = pkg,
                    label = p.getOrElse(1) { "" }.trim().ifEmpty { pkg },
                    kind = p.getOrElse(2) { "launcher" }.trim().ifEmpty { "launcher" },
                    component = p.getOrElse(3) { "" }.trim()
                )
            }
    } catch (t: Throwable) {
        Log.w(TAG, "read fail: ${t.message}")
        emptyList()
    }

    /** 整体覆写。走 root（普通权限写不进 /data/local/tmp，也 setprop 不了 persist.*）。 */
    fun write(entries: List<Entry>): Boolean {
        val body = entries.joinToString("\n") { e ->
            // 竖线是分隔符，label 里出现就把它们换成空格，避免整行解析歪掉
            "${e.pkg}|${e.label.replace('|', ' ')}|${e.kind}|${e.component}"
        }

        // ★ 同时写两处：
        //   ① 文件 —— App 自己读（快、无需 root、人也能直接看）；
        //   ② 系统属性 —— **注入端读这份**。
        //
        //   为什么注入端不能读文件（实测撞墙）：
        //     写入的文件 SELinux 上下文是 `u:object_r:shell_data_file:s0`，
        //     而 com.android.settings 跑在 system uid 上，跨域读 shell_data_file
        //     会被 SELinux 拒绝（avc denied），文件存在也读不到。
        //     改上下文到 app_data_file 又会让 shell 侧写不进去，两头都不落好。
        //     系统属性和文件系统无关，谁都能读，是最省事的通道。
        //
        //   属性里**只存 pkg|kind|component，不存 label**：
        //     属性值对中文不友好（长度与编码都可能出问题），
        //     而注入端本来就有 PackageManager，自己取应用名更准。
        val props = StringBuilder()
        // ★ 不做"预清空"：`setprop key ""` 会直接报
        //     "property names must not start or end with '.'"
        //   （空值被当成非法参数），而且完全没有必要 ——
        //   读端是**按 count 遍历**的，count 之后那些残留槽位根本不会被读到。
        //   从 3 条减到 1 条时，旧 sc.1/sc.2 还留着，但 count=1 就只读 sc.0。
        entries.take(MAX_ENTRIES).forEachIndexed { i, e ->
            val v = "${e.pkg}|${e.kind}|${e.component}"
            props.append("setprop persist.mimupro.sc.$i '$v';")
        }
        props.append("setprop persist.mimupro.sc.count ${entries.size.coerceAtMost(MAX_ENTRIES)};")

        // ★★ 2026-11-29 修「设置捷径加不上、也删不掉」：
        //
        //   原来是 `cat > FILE <<'MIMUEOF' … MIMUEOF` 这种 heredoc 写法。
        //   它单独在 shell 里跑没问题，但整条命令要经过 `su -c` 再传一层 ——
        //   多行文本 + 单引号 + 结束标记在那一层会被重新拼装，
        //   部分实现会把换行吞掉或把引号配错，导致 chmod / setprop 根本没执行到。
        //   结果就是 write() 拿不到 "done"、返回 false，界面只能显示「需要 Root」。
        //
        //   现在改成 base64：内容先编码成一行纯 ASCII（只含 A-Z a-z 0-9 + / =），
        //   参数里不再有换行、引号、竖线这些会被 shell 重新解释的字符，
        //   解码交给设备上的 base64。多行内容也能安全穿过 su。
        val b64 = android.util.Base64.encodeToString(
            body.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        val cmd = "echo '$b64' | base64 -d > $FILE; " +
                "chmod 644 $FILE; " +
                props +
                "echo done"
        return try {
            val out = Root.execAndWait(cmd)
            out.contains("done")
        } catch (t: Throwable) {
            Log.w(TAG, "write fail: ${t.message}")
            false
        }
    }

    /** 属性通道最多支持多少条（够用就行，属性槽位是有限资源）。 */
    const val MAX_ENTRIES = 10

    fun add(e: Entry): Boolean {
        val cur = read().toMutableList()
        cur.removeAll { it.pkg == e.pkg }   // 同一包只留一条，重复点就是"覆盖"
        cur.add(e)
        return write(cur)
    }

    fun remove(pkg: String): Boolean = write(read().filterNot { it.pkg == pkg })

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
        if (e.kind == "activity" && e.component.contains('/')) {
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
