package com.mimu.ui.pro.hook

import android.app.Activity
import com.mimu.ui.pro.hook.xp.MethodHook
import com.mimu.ui.pro.hook.xp.Hook

/**
 * SettingsHook —— 只剩无线投屏（WFD）开关。
 *
 * ★ 原来这里的「往设置列表注入入口」已经整体废弃：
 *   它 hook 的是 `newsettings.A` 的构造函数，而那套适配器服务的是
 *   **AOSP 风格设置页**（com.android.settings.Settings），
 *   不是使用者日常看到的**定制首页 Settings2** —— 注了等于没注。
 *   定制首页的注入在 [SettingsHomeHook]（RecyclerView.setAdapter + 鸭子类型，
 *   System Plus 移植版，实测有效）。
 *
 * 本文件现在只做一件事：进设置进程时把 Wi-Fi Display 打开
 * （DisplayManager.setWifiDisplayOnSetting 是隐藏 API，普通应用调不到）。
 */
object SettingsHook {

    private const val TAG = "MIMUPro/Settings"
    private const val TARGET = "com.android.settings"

    /** 一个进程只开一次：这是进程级开关，没必要每次进设置页都再走一遍反射 + binder。 */
    private val wfdDone = java.util.concurrent.atomic.AtomicBoolean(false)

    fun installAll() {
        try {
            val actCls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(actCls, "onCreate", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (act.packageName != TARGET) return
                        if (wfdDone.getAndSet(true)) return
                        act.window?.decorView?.post { enableWifiDisplay(act) }
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG hooked Activity.onCreate (wfd only)")
        } catch (t: Throwable) {
            Hook.log("$TAG hook activity fail: ${t.message}")
        }
    }

    private fun enableWifiDisplay(act: Activity) {
        try {
            val dm = act.getSystemService(android.content.Context.DISPLAY_SERVICE) ?: return
            dm.javaClass
                .getMethod("setWifiDisplayOnSetting", Boolean::class.javaPrimitiveType)
                .invoke(dm, true)
            Hook.log("$TAG wfd enabled")
        } catch (t: Throwable) {
            Hook.log("$TAG wfd enable fail: ${t.javaClass.simpleName}: ${t.message}")
        }
    }
}
