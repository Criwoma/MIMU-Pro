package com.mimu.ui.pro.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * IconSwitcher —— 图标随主题切换（Beta2.6）。
 *
 * ★ 原理：Android 不允许运行期改 APK 里的图标，但可以让**多个 activity-alias**
 *   指向同一个 Activity，各自带自己的图标，用 PackageManager 启停其中一个。
 *   这就是"换图标"唯一不靠第三方启动器的正规做法。
 *
 * ★ 顺序很重要：先启用目标、再停用另一个。反过来的话，中间会有一瞬间
 *   一个启动入口都没有 —— 万一此时进程被杀，桌面就空了。
 */
object IconSwitcher {

    private const val BLUE = ".LauncherBlue"
    private const val WARM = ".LauncherWarm"

    /** 主题 → 用哪个图标。暖色系走暖色图标，其余走默认蓝。 */
    fun apply(c: Context, themeId: String) = try {
        val warm = themeId in setOf("warm", "rose", "fatfish")
        val pkg = c.packageName
        val target = ComponentName(pkg, pkg + if (warm) WARM else BLUE)
        val other = ComponentName(pkg, pkg + if (warm) BLUE else WARM)
        val pm = c.packageManager
        pm.setComponentEnabledSetting(
            target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
        )
        pm.setComponentEnabledSetting(
            other, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
        )
    } catch (_: Throwable) {
        // 换图标失败不该影响任何功能：最坏就是图标没变
    }
}
