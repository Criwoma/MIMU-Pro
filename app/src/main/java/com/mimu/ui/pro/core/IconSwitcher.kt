package com.mimu.ui.pro.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** 桌面应用图标模式（2026-12-31：三套风格图标从各自「关于」页的绘制代码提取）。 */
enum class AppIconMode(val key: String, val label: String, val desc: String) {
    FOLLOW("follow", "跟随界面风格", "切换界面风格时自动同步更换应用图标"),
    WATCH("watch", "手表适配版", "蓝色渐变圆角方块 · 取自手表版关于页图标"),
    AI("ai", "AI 自绘版", "紫粉蓝渐变圆形 · 取自 AI 版关于页图标"),
    MIMUX("mimux", "MIMUX · 经典版", "主色渐变圆角方块 · 取自 MIMUX 关于页图标");

    companion object {
        fun of(k: String?): AppIconMode = entries.firstOrNull { it.key == k } ?: WATCH
    }
}

/**
 * IconSwitcher —— 应用图标切换（activity-alias 启停）。
 *
 * ★ 原理：Android 不允许运行期改 APK 里的图标，但可以让多个 activity-alias
 *   指向同一个 Activity，各自带自己的图标，用 PackageManager 启停其中一个。
 * ★ 默认：升级后优先使用手表适配版图标（旧的蓝底图标与暖色图标已删除）。
 * ★ 顺序：先启用目标、再停用其它两个，避免中间一刻桌面上没有入口。
 */
object IconSwitcher {

    private const val PREF = "mimu_settings"
    private const val KEY = "app_icon_mode"
    private const val WATCH = ".LauncherWatch"
    private const val AI = ".LauncherAi"
    private const val MIMUX = ".LauncherMimux"

    fun mode(c: Context): AppIconMode = AppIconMode.of(
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
    )

    /** 用户选择图标：落盘并立刻切换（跟随风格时按当前风格决定）。 */
    fun setMode(c: Context, mode: AppIconMode) {
        try {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putString(KEY, mode.key).apply()
        } catch (_: Throwable) {
        }
        apply(c, mode)
    }

    /** 切换界面风格后由 MainActivity 调用：仅「跟随界面风格」模式才跟着换图标。 */
    fun onStyleChanged(c: Context, style: UiStyle) {
        if (mode(c) == AppIconMode.FOLLOW) {
            apply(c, AppIconMode.FOLLOW, style)
        }
    }

    fun apply(
        c: Context,
        mode: AppIconMode = mode(c),
        style: UiStyle = StylePref.read(c)
    ) {
        try {
            val targetMode = when (mode) {
                AppIconMode.FOLLOW -> when (style) {
                    UiStyle.WATCH -> AppIconMode.WATCH
                    UiStyle.AI -> AppIconMode.AI
                    UiStyle.MIUIX -> AppIconMode.MIMUX
                }
                else -> mode
            }
            val pkg = c.packageName
            val target = when (targetMode) {
                AppIconMode.AI -> AI
                AppIconMode.MIMUX -> MIMUX
                else -> WATCH
            }
            // 每次 onCreate 都写三次 PackageManager 会触发桌面/包管理刷新，拖慢启动；
            // 记录上次已应用的目标 alias，没变就直接跳过。
            val prefs = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            if (prefs.getString("applied_icon_alias", null) == target) return
            val pm = c.packageManager
            val all = listOf(WATCH, AI, MIMUX)
            val targetComp = ComponentName(pkg, pkg + target)
            pm.setComponentEnabledSetting(
                targetComp,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            all.filter { it != target }.forEach { alias ->
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, pkg + alias),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            prefs.edit().putString("applied_icon_alias", target).apply()
            // 2027-01-01 Beta3.2.2：把当前桌面图标 alias 同步给设置进程，
            // 设置首页注入的 MIMU 入口图标与桌面图标保持绑定（桌面换图标，注入图标同步换）。
            runCatching { Root.setProp("persist.mimupro.icon_alias", target.removePrefix(".")) }
        } catch (_: Throwable) {
            // 换图标失败不影响任何功能
        }
    }
}
