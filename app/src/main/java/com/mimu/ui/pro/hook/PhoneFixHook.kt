package com.mimu.ui.pro.hook

import android.content.Intent
import com.mimu.ui.pro.hook.xp.HookPriority
import com.mimu.ui.pro.hook.xp.MethodHook
import com.mimu.ui.pro.hook.xp.Hook

/**
 * PhoneFixHook —— 拦住电话进程的开机自杀（只改一处，不碰电话功能本身）。
 *
 * ★ 现象（每次开机必现，dropbox 里有据）：
 *   com.android.phone 的 PhoneApp.onCreate → PhoneGlobalsEx.onCreate →
 *   AntitheftPlugin.startAntitheftService() 去 startService
 *   `plugin.sprd.antitheft/.AntitheftService`。这个插件进程在开机早期会被 AMS
 *   判成 bad process，startService 于是抛
 *   `SecurityException: Unable to launch app plugin.sprd.antitheft ... process is bad`。
 *   而 PhoneApp.onCreate 没有 try/catch —— 整个电话进程当场 FATAL，
 *   屏幕上弹出「Application Error: com.android.phone」，
 *   接着信号/流量要等它被 AMS 重启并重新搜网才回来（1 分钟左右）。
 *
 * ★ 为什么不去「修」那个插件：
 *   它是 /system/priv-app 里的独立 APK（uid 1000），进程模型由 ROM 决定；
 *   改它的 manifest 要动系统分区、重新签名，风险远大于收益。
 *   而且这个服务在本 ROM 上**从来就没起来过**（每次都被判 bad），
 *   也就是说防盗功能实际是空的，拦住它不会让任何现有能力变少。
 *
 * ★ 做法：
 *   Hook `ContextImpl.startServiceCommon`（系统类，电话进程里一定有），
 *   命中目标包名就直接 `setResult(null)` —— 相当于「服务没找到」，
 *   调用方拿到 null 继续往下走，不会抛异常，电话正常初始化。
 *
 *   只匹配 `plugin.sprd.antitheft`，其它 startService 一概不碰。
 */
object PhoneFixHook {

    private const val TAG = "MIMUPro/PhoneFix"

    /** 会抛 SecurityException 的那个防盗服务所属包。 */
    private const val ANTITHEFT_PKG = "plugin.sprd.antitheft"

    fun installAll() {
        try {
            val cls = Hook.findClass("android.app.ContextImpl", null)
            var n = 0
            for (m in cls.declaredMethods) {
                if (m.name != "startServiceCommon") continue
                // 只认 (Intent, ...) 的那个重载
                if (m.parameterTypes.isEmpty()) continue
                if (m.parameterTypes[0] != Intent::class.java) continue
                Hook.hookMethod(m, object : MethodHook() {
                    // ★ HIGHEST：这是"救命"钩子 —— 晚一步 startServiceCommon 就抛
                    //   SecurityException，电话进程当场 FATAL。
                    override val priority: HookPriority get() = HookPriority.HIGHEST
                    override val id: String get() = "mimu.phone.startService"

                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val it = param.args[0] as? Intent ?: return
                            if (it.component?.packageName != ANTITHEFT_PKG) return
                            // 这一句就是全部修复：当「没这个服务」，不抛异常
                            param.result = null
                            Hook.log("$TAG skip antitheft service start")
                        } catch (_: Throwable) {
                        }
                    }
                })
                n++
            }
            Hook.log("$TAG hooked $n startServiceCommon")
        } catch (t: Throwable) {
            Hook.log("$TAG install fail: ${t.javaClass.simpleName}: ${t.message}")
        }
    }
}
