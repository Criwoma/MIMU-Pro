package com.mimu.ui.pro.hook

import android.app.Activity
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import java.util.Collections
import java.util.WeakHashMap

/**
 * EmotionHook —— 解除「情绪健康」(com.hsc.emotion) 的设备授权限制。
 *
 * ★ 授权校验的实际位置（1.3.74 反编译确认）：
 *   · MainActivity 启动时读取 persist.sys.support.qingxu，为 0 就弹
 *     「未授权的设备 无法使用当前功能」并退出（本机该属性为 1，不是卡点）；
 *   · 开始测量、打开设置前调用 DeviceUtils.isVerifyImei()，它只做一件事：
 *     SystemProperties.getInt("persist.sys.verify.qingxu", 0) == 1。
 *     本机该属性为 0，所以按钮全部被拦并提示未授权；
 *   · 应用联网后会调 gwapi.mongoyo.com 的 license/ck 校验 IMEI，
 *     即使校验失败/被重置，最终仍落到同一个属性。
 *
 * 因此这里在 com.hsc.emotion 进程内做两层拦截：
 *   1. hook DeviceUtils.isVerifyImei()，直接返回 true（按钮校验的必经点）；
 *   2. hook android.os.SystemProperties.getInt，对两个 qingxu 属性分别返回 1；
 *      即使应用后台校验把属性写回 0，读取看到的仍是已授权，不会又弹未授权框。
 * 只绕过授权判断，测量、心率采集、服务端分析等真实流程一律不改，照常运行。
 *
 * ★ 开关：persist.mimupro.emotion_unlock，默认 1（开）。
 *   每次调用都动态读取，关闭后立即恢复系统原行为，无需重启应用。
 */
object EmotionHook {

    private const val TAG = "MIMUPro/Emotion"
    private const val PKG = "com.hsc.emotion"
    const val P_ON = "persist.mimupro.emotion_unlock"
    private const val PROP_SUPPORT = "persist.sys.support.qingxu"
    private const val PROP_VERIFY = "persist.sys.verify.qingxu"

    private val hookedLoaders: MutableSet<ClassLoader> =
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())

    fun installAll() {
        hookSystemProps()
        try {
            val actCls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(actCls, "onCreate", object : MethodHook() {
                override val id: String get() = "mimu.emotion.activity"
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (act.packageName != PKG) return
                        val cl = act.javaClass.classLoader ?: return
                        installAppHook(cl)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG installed (Activity.onCreate watcher)")
        } catch (t: Throwable) {
            Hook.log("$TAG activity hook fail: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun hookSystemProps() {
        try {
            val sp = Hook.findClass("android.os.SystemProperties", null)
            Hook.hookAllMethods(sp, "getInt", object : MethodHook() {
                override val id: String get() = "mimu.emotion.prop"
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        if (!enabled()) return
                        val key = param.args.firstOrNull() as? String ?: return
                        if (key == PROP_VERIFY || key == PROP_SUPPORT) param.result = 1
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG hooked SystemProperties.getInt")
        } catch (t: Throwable) {
            Hook.log("$TAG prop hook fail: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun installAppHook(cl: ClassLoader) {
        if (!hookedLoaders.add(cl)) return
        try {
            val du = Hook.findClass("com.fast.fastxs.util.DeviceUtils", cl)
            Hook.hookAllMethods(du, "isVerifyImei", object : MethodHook() {
                override val id: String get() = "mimu.emotion.verify"
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        if (!enabled()) return
                        param.result = true
                        Hook.log("$TAG bypass isVerifyImei -> true")
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG hooked DeviceUtils.isVerifyImei")
        } catch (t: Throwable) {
            Hook.log("$TAG app hook fail: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** 默认开启；显式写入 0 才关闭。 */
    private fun enabled(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        ((m.invoke(null, P_ON, "1") as? String) ?: "1") != "0"
    } catch (_: Throwable) {
        true
    }
}