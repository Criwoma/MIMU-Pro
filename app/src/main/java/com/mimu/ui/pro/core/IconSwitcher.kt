package com.mimu.ui.pro.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color as AColor
import androidx.compose.ui.graphics.toArgb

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

    /**
     * 主题 → 用哪个图标。
     *
     * ★ 2026-11-29 改：原来靠一份写死的 id 清单（warm/rose/fatfish）判断暖色，
     *   第三方主题一律落到蓝图标 —— 主题作者配色再暖，图标也不跟着变。
     *   现在改成**看主题主色的色相**：色相落在暖区（红/橙/黄）+ 有足够饱和度就算暖，
     *   所以内置和第三方走同一套规则，不用维护清单。
     */
    fun apply(c: Context, themeId: String) = try {
        val th = com.mimu.ui.pro.center.ThemeCenter.all(c).firstOrNull { it.id == themeId }
        // 取不到主题（极早期调用）时退回暖色判断的保守值：非暖
        val warm = th != null && isWarm(th.primary.toArgb())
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

    /**
     * 判断一个颜色是否属于「暖色」。
     *
     * 用 HSV 而不是直接比 R/B：紫红（rose）的 R 也不低，但它更偏冷紫，
     * 直接比通道会误判。色相 0–70 与 315–360 覆盖红橙黄与品红，饱和度过低
     * （灰阶主题）则不算暖，避免灰阶也换暖图标。
     */
    private fun isWarm(argb: Int): Boolean {
        val hsv = FloatArray(3)
        AColor.colorToHSV(argb, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        if (sat < 0.15f) return false
        return hue <= 70f || hue >= 315f
    }
}
