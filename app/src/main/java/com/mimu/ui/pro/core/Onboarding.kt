package com.mimu.ui.pro.core

import android.content.Context

/**
 * Onboarding —— 使用向导的"看过了没有"。
 *
 * ★ 为什么单独抽一个 object 而不是散在 MainActivity 里：
 *   向导能在三个地方被打开（首次启动、设置里的入口、深链），
 *   三处都要读写同一个标记；写散了必然出现"看过一次还反复弹"。
 *
 * ★ 标记存在 mimu_settings 里，和界面风格同一个偏好文件：
 *   重装应用会丢（这是对的 —— 新装本来就该看一遍），
 *   换界面不该丢（所以不能存进某套界面的私有状态）。
 */
object Onboarding {

    private const val PREF = "mimu_settings"
    private const val KEY = "guide_done"

    /** 还没看过 → 首次启动要自动打开向导。 */
    fun needGuide(c: Context): Boolean =
        !c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** 看完/跳过后落盘，之后不再自动弹。 */
    fun markDone(c: Context) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY, true).apply()
    }
}
