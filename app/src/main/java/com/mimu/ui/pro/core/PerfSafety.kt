package com.mimu.ui.pro.core

import android.content.Context

/**
 * PerfSafety —— 激进模式「安全提醒」开关（2027-01-01）。
 *
 * App 侧保存偏好并同步到系统属性，SystemUI 进程里的 IslandHook 读取属性决定是否监测、
 * 是否弹出「设备可能即将故障」提醒；关闭后不再产生任何安全提醒。
 * 默认开启。关闭属于危险操作，界面侧必须先经过 10 秒硬确认弹窗。
 */
object PerfSafety {

    private const val PREF = "mimu_perf"
    private const val KEY_ALERT = "safety_alert"

    fun alertEnabled(c: Context): Boolean =
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_ALERT, true)

    fun setAlertEnabled(c: Context, enabled: Boolean) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ALERT, enabled).apply()
        try {
            Root.setProp(IslandCfg.P_PERF_ALERT, if (enabled) 1 else 0)
        } catch (_: Throwable) {
        }
    }

    /** 启动时把偏好同步为系统属性，确保 App 数据重置后默认开启也能生效。 */
    fun syncProp(c: Context) {
        try {
            Root.setProp(IslandCfg.P_PERF_ALERT, if (alertEnabled(c)) 1 else 0)
        } catch (_: Throwable) {
        }
    }
}
