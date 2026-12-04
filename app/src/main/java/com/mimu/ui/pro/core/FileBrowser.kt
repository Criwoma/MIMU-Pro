package com.mimu.ui.pro.core

import android.content.Context
import java.io.File

/**
 * FileBrowser —— 内置文件浏览的数据层（2026-11-29，自研）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要自己做一个浏览界面，而不用系统文件选择器
 * ══════════════════════════════════════════════════════════════════════
 *  · 系统选择器在 1.5 英寸屏上是"三层点击 + 找不到下载目录"的体验
 *    （实测它还会忽略 EXTRA_INITIAL_URI，永远落在「最近」）；
 *  · 我们的场景很单一：只需要在几个固定目录里挑一个文件，
 *    自己画一页成本很低，还能保持 MIMUX 的观感。
 *
 *  两路读取：
 *    · 有存储权限（或本来就能读的目录）→ 纯 Java File API，最快；
 *    · 读不到（8.1 上公开目录要 READ_EXTERNAL_STORAGE，本 App 没申请）→ 走 root 的 `ls -1p`。
 *      `-1` 一行一个、`-p` 给目录加 `/` 后缀，这样带空格的文件名也能正确解析。
 */
object FileBrowser {

    /** 默认落在「下载」——主题包/插件基本都从这里来。 */
    const val START = "/sdcard/Download"

    /**
     * 起始目录（2026-12-04 加固）。
     *
     * ★ 为什么不再直接用 [START]：
     *   原来写死 `/sdcard/Download`，可这台机器上那个目录可能**根本不存在**
     *   （没有下载过东西、或者用户清过），于是进页面就是一片空白，
     *   看起来像"文件选择坏了"。现在按顺序挑第一个真实存在的目录，
     *   最后总能落到存储根，至少能看到东西。
     */
    fun startDir(): String {
        val candidates = listOf(
            "/sdcard/Download",
            "/storage/emulated/0/Download",
            "/sdcard",
            "/storage/emulated/0"
        )
        for (p in candidates) {
            val ok = runCatching { File(p).isDirectory }.getOrDefault(false)
            if (ok) return p
        }
        return START
    }

    data class Entry(
        val name: String,
        val path: String,
        val dir: Boolean,
        val size: Long = 0L
    )

    /** 列表：目录在前，然后按名字排序（找不到就返回空，不抛）。 */
    fun list(path: String): List<Entry> {
        val direct = runCatching {
            File(path).listFiles()?.map {
                Entry(it.name, it.absolutePath, it.isDirectory, if (it.isFile) it.length() else 0L)
            }
        }.getOrNull()
        val raw = if (!direct.isNullOrEmpty()) direct else listByRoot(path)
        return raw.sortedWith(compareByDescending<Entry> { it.dir }.thenBy { it.name.lowercase() })
    }

    private fun listByRoot(path: String): List<Entry> {
        val out = runCatching { Root.execAndWait("ls -1p '${escape(path)}' 2>/dev/null") }.getOrDefault("")
        if (out.isBlank()) return emptyList()
        return out.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "./" && it != "../" }
            .map { name ->
                val isDir = name.endsWith("/")
                // ★ 不能按空格切：文件名可能带空格。只看末尾的 `/` 判断目录。
                val clean = name.trimEnd('/')
                Entry(clean, if (path.endsWith("/")) path + clean else "$path/$clean", isDir)
            }
            .toList()
    }

    /**
     * 把指定文件复制进 App 私有缓存，返回可读的本地文件。
     *
     * 先试直接读（能读就别麻烦 root）；读不到再用 root `cat` 落一份，
     * 并顺手修好属主/权限/SELinux 标签 —— 否则 App 自己读不到刚复制的文件
     * （这个坑之前踩过：root 建的文件标签不对，表现为"文件明明在却打不开"）。
     */
    fun copyToCache(c: Context, path: String, dstName: String = "picked.bin"): File? {
        val dst = File(c.cacheDir, dstName)
        // ① 直接读
        runCatching {
            val src = File(path)
            if (src.isFile && src.canRead()) {
                src.inputStream().use { ins -> dst.outputStream().use { outs -> ins.copyTo(outs) } }
                if (dst.length() > 0) return dst
            }
        }
        // ② root 兜底
        val uid = android.os.Process.myUid()
        runCatching {
            Root.execAndWait(
                "cat '${escape(path)}' > '${escape(dst.absolutePath)}' 2>/dev/null; " +
                        "chown $uid:$uid '${escape(dst.absolutePath)}' 2>/dev/null; " +
                        "chmod 600 '${escape(dst.absolutePath)}' 2>/dev/null; " +
                        "restorecon '${escape(dst.absolutePath)}' 2>/dev/null"
            )
        }
        return if (dst.isFile && dst.length() > 0) dst else null
    }

    /** 上一级；到 / 就停在原地。 */
    fun parent(path: String): String {
        val p = path.trimEnd('/')
        val i = p.lastIndexOf('/')
        return if (i <= 0) "/" else p.substring(0, i)
    }

    /** 单引号转义（路径里真的可能有单引号）。 */
    private fun escape(s: String): String = s.replace("'", "'\\''")

    /** 人类可读大小（列表右侧显示）。 */
    fun sizeText(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format("%.0f KB", bytes / 1024.0)
        else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
    }
}
