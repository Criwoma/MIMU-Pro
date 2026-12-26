package com.mimu.ui.pro.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 3.1.1：灵动岛「激进模式电流异常」提醒里点「立即关闭」时由 SystemUI 进程发来。
 * SystemUI 读不到 App 私有偏好，也不一定方便直接跑 root 改档位，所以走显式广播把
 * 请求交给 App 进程复用 PerfEngine 的写档逻辑：直接恢复均衡档并同步系统属性。
 */
class PerfAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != ACTION_EMERGENCY_OFF) return
        // 第三级保底：全部 Hook 与 Root 提权停用后，不再自动写性能档。
        if (SystemUiGuard.masterOff()) return
        try {
            PerfEngine.apply(PerfEngine.MODE_BALANCED, context.applicationContext)
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val ACTION_EMERGENCY_OFF = "com.mimu.ui.pro.PERF_EMERGENCY_OFF"
    }
}