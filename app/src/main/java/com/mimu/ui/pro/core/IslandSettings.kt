package com.mimu.ui.pro.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.io.File

/**
 * 灵动岛新增设置的落盘与跨进程同步（2027-01-01）。
 *
 * App 进程写 SharedPreferences + SystemProperties/共享文件；
 * SystemUI 侧只读 [IslandCfg]，避免系统进程访问 App 私有目录。
 */
object IslandSettings {
    private const val PREF = "mimu_settings"
    private const val KEY_EXCLUDE = "island_exclude"
    private const val EXCLUDE_TMP = "island_exclude_sync.txt"

    fun excluded(c: Context): Set<String> = try {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getStringSet(KEY_EXCLUDE, emptySet())
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
    } catch (_: Throwable) {
        emptySet()
    }

    /** 保存排除列表：先落 App 私有 pref，再同步给 SystemUI 可读的共享文件。 */
    fun setExcluded(c: Context, pkgs: Set<String>) {
        val clean = pkgs.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        try {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_EXCLUDE, clean).apply()
        } catch (_: Throwable) {
        }
        // 系统属性值有 92 字节上限：短列表写属性兜底，长列表只走共享文件，避免截断出半个包名
        val joined = clean.sorted().joinToString(",")
        Root.setProp(IslandCfg.P_EXCLUDE, if (joined.length <= 80) joined else "")
        try {
            val tmp = File(c.cacheDir, EXCLUDE_TMP)
            tmp.writeText(clean.sorted().joinToString("\n"), Charsets.UTF_8)
            if (clean.isEmpty()) {
                Root.exec("rm -f ${IslandCfg.EXCLUDE_FILE}", dedupKey = "island_exclude")
            } else {
                Root.exec(
                    "cp \"${tmp.absolutePath}\" ${IslandCfg.EXCLUDE_FILE}; " +
                        "chown system system ${IslandCfg.EXCLUDE_FILE} 2>/dev/null; " +
                        "chmod 644 ${IslandCfg.EXCLUDE_FILE}; " +
                        "chcon ${IslandCfg.BG_SE_LABEL} ${IslandCfg.EXCLUDE_FILE} 2>/dev/null",
                    dedupKey = "island_exclude"
                )
            }
        } catch (_: Throwable) {
        }
    }

    /** 可启动应用列表（包名 + 应用名），按名称排序。 */
    @Suppress("DEPRECATION")
    fun launchableApps(c: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            val pm = c.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = pm.queryIntentActivities(intent, 0)
            val seen = HashSet<String>()
            for (ri in list) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == c.packageName) continue
                if (!seen.add(pkg)) continue
                val label = try {
                    ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                } catch (_: Throwable) {
                    pkg
                }
                out.add(pkg to label)
            }
        } catch (_: Throwable) {
        }
        out.sortBy { it.second.lowercase() }
        return out
    }
}
