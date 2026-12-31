package com.mimu.ui.pro.core

import android.content.Context

/**
 * OnboardingV2 —— 设置向导v2 的完成状态（只识别 v2 标记）。
 *
 * 2026-12-31：设置向导整体重做为 v2，完成标记改成独立的 `guide_v2_done`。
 * 旧版 `guide_done` 的识别代码已彻底移除：即使旧版本通过过向导，
 * 升级后也会重新进入设置向导v2 完成一次初始化。
 */
object OnboardingV2 {

    private const val PREF = "mimu_settings"
    private const val KEY = "guide_v2_done"

    /** 还没有通过设置向导v2 → 首次启动自动打开。 */
    fun needGuide(c: Context): Boolean =
        !c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** 看完/跳过后落盘；之后不再自动弹。 */
    fun markDone(c: Context) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY, true).apply()
    }
}
