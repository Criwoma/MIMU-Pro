package com.mimu.ui.pro.core

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * KeepAliveA11yService —— MIMU Pro 自带的**空壳无障碍服务**，只用来做保活验证。
 *
 * 为什么需要它：
 *   这台 ROM 会在无障碍服务断开 10 多秒后把 `enabled_accessibility_services` 清空、
 *   把 `accessibility_enabled` 置 0。要验证 A11yHook 的「拦截 + 写回」是否真的有效，
 *   就得有一个**属于自己的**服务能被系统关掉 —— 否则只能借别人的服务，装上/卸载都不受控。
 *
 * 它刻意什么都不做：
 *   · `canRetrieveWindowContent=false`，读不到任何界面内容，不涉及隐私；
 *   · 只订阅 `typeWindowStateChanged`，不做任何处理；
 *   · `onServiceConnected` 只打一行日志，方便在 `logcat | grep MIMUPro` 里确认它活着。
 *
 * 用法：系统设置 → 无障碍 → MIMU Pro 保活服务 → 打开。
 * 然后在「无障碍守护」页看状态：被系统关掉时会在几百毫秒内被写回，并留下调用栈。
 */
class KeepAliveA11yService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i("MIMUPro/A11yService", "connected (keepalive probe)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 故意空实现：这个服务只是保活探针，不做任何界面操作
    }

    override fun onInterrupt() {
        Log.i("MIMUPro/A11yService", "interrupted")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        Log.i("MIMUPro/A11yService", "unbound（被系统关掉了，守护应该马上写回）")
        return super.onUnbind(intent)
    }
}
