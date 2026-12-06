package com.mimu.ui.pro.hook

import android.app.Activity
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed
import com.highcapable.yukihookapi.hook.xposed.proxy.IYukiHookXposedInit
import com.mimu.ui.pro.anim.LoadDrawable
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.StylePref
import android.view.animation.PathInterpolator
import com.mimu.ui.pro.hook.xp.MimuBootstrap
import com.mimu.ui.pro.hook.xp.MethodHook

/**
 * HookEntry —— legacy 入口（assets/xposed_init，由 YukiHookAPI KSP 生成）。
 *
 * ★ 双入口架构：
 *   · 老框架 / 只支持 API 100 且拒绝现代入口的框架 → 走这里（xposed_init），
 *     YukiHookAPI 回调 onHook()，MimuBootstrap 探测不到 101 就用 EngineLegacy。
 *   · Vector 2.x（API 101）→ 走 MimuXposedModule（META-INF/xposed/java_init.list），
 *     同一个 MimuBootstrap 做真实行为探测，通过则切到 Engine101。
 *   两个入口都由 AtomicBoolean 保证只装配一次，不会重复挂钩。
 *
 * ★ 业务 Hook 不再直接引用任何 Xposed 实现，统一走 Hook 门面。
 */
@InjectYukiHookWithXposed
class HookEntry : IYukiHookXposedInit {

    override fun onInit() {
        // 不做额外配置，避免不同版本 Configs 差异
    }

    override fun onHook() {
        // 这里拿不到 XposedInterface（legacy 入口由框架回调，不注入模块实例），
        // 传 null 让 bootstrap 直接选兼容引擎。
        MimuBootstrap.install(null, "legacy-entry")
    }

    companion object {

        /** 两个入口汇合到这里：业务挂钩点只装一次。 */
        fun installAllHooks() {
            val proc = currentProcessName()
            Hook.log("MIMUPro: onHook in '$proc'（宿主过滤交给各 hook 内部的包名检查）")

            // ★ 为什么不按进程名提前 return：
            //   实测本 ROM 在 fork 出设置进程后、handleLoadPackage 阶段，
            //   /proc/self/cmdline 仍然是 "zygote64"（进程名还没被 setArgV0 改掉），
            //   按进程名跳过会把唯一的目标进程 com.android.settings 误杀 ——
            //   之前模块「装了却完全没生效」就是这一行造成的。
            //   各 hook 的回调里都按 Activity 的 packageName 过滤，这里不装白不装。
            // ★ 每个 hook 组独立 try/catch（致命教训）：
            //   上一次给 SettingsHomeHook 加了一个静态字段，它的 <clinit> 在
            //   zygote fork 阶段就抛了 NPE，异常直接掀掉整个 onHook ——
            //   后面的 hook 根本没装上；在 SystemUI 里更糟，进程启动即崩、
            //   无限重启，状态栏和下拉栏全没了。
            safe("LaunchAnim") { LaunchAnimHook.installAll() }
            safe("Settings") { SettingsHook.installAll() }
            safe("SettingsHome") { SettingsHomeHook.installAll() }
            // ★ 2026-11-28 新增：系统设置里的悬浮搜索（需求，独立 try/catch 避免拖垮其他 hook）
            safe("SettingsSearch") { SettingsSearchHook.installAll() }
            safe("PhoneFix") { PhoneFixHook.installAll() }
            safe("Island") { IslandHook.installAll() }
            // 充电动画补功率：只对 com.android.systemui.CharingVideoActivity 生效
            safe("Charging") { ChargingHook.installAll() }
            // 无障碍守护：只在 system_server 里生效（内部判 uid，其它进程直接退）。
            safe("A11y") { A11yHook.installAll() }
            // 系统提示框美化：改的是 AlertController，只在系统自己的进程里生效
            safe("Beautify") { SystemUiBeautifyHook.installAll() }
            // 隐私袋：切到相机/麦克风/定位时，屏幕正中弹一张卡（仅 system_server）
            safe("Privacy") { PrivacyBagHook.installAll() }
            // 系统界面动效：统一时长与缓动曲线（默认关闭，开关是系统属性）
            safe("SysUiMotion") { SysUiMotionHook.installAll() }
            // 权限询问窗换皮：黑底 + 整宽胶囊（所有应用的权限窗都在同一个进程里）
            safe("PermSheet") { PermissionDialogHook.installAll() }
            // 系统设置列表的入场动画：给 RecyclerView 挂布局动画，不接管滚动
            safe("SettingsList") { SettingsListAnimHook.installAll() }



        }

        /** 包一层：任何 hook 组初始化/安装失败都只写日志，不冒泡。 */
        private inline fun safe(name: String, block: () -> Unit) {
            try {
                block()
            } catch (t: Throwable) {
                // 连 Error（ExceptionInInitializerError / NoClassDefFoundError）一起兜
                Hook.log("MIMUPro: $name install failed: ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        /**
         * 取当前进程名。
         *
         * ★ 三路兜底：原来只用 `ActivityThread.currentProcessName()`，这台 ROM
         *   反射拿不到（隐藏方法被去掉），返回空字符串，模块在设置进程里直接跳过。
         */
        private fun currentProcessName(): String {
            try {
                val f = java.io.File("/proc/self/cmdline")
                if (f.exists()) {
                    val s = f.readBytes().toString(Charsets.ISO_8859_1)
                        .trim { it == ' ' || it.isWhitespace() }
                    if (s.isNotEmpty()) return s
                }
            } catch (_: Throwable) {
            }
            try {
                val c = Class.forName("android.app.ActivityThread")
                val m = c.getDeclaredMethod("currentProcessName")
                m.isAccessible = true
                val v = m.invoke(null) as? String
                if (!v.isNullOrEmpty()) return v
            } catch (_: Throwable) {
            }
            try {
                val c = Class.forName("android.app.ActivityThread")
                val m = c.getDeclaredMethod("currentActivityThread")
                m.isAccessible = true
                val at = m.invoke(null) ?: return ""
                val g = at.javaClass.getDeclaredMethod("getProcessName")
                g.isAccessible = true
                val v = g.invoke(at) as? String
                if (!v.isNullOrEmpty()) return v
            } catch (_: Throwable) {
            }
            return ""
        }
    }
}

/**
 * LaunchAnimHook —— 冷启动第一帧之前的窗口背景（**只给自己 App**）。
 *
 * ★ 2026-11-20 大改，原因是上一版把这件事做成了"全局污染"：
 *   · 它对**所有被注入的包**生效（设置 / 电话 / 桌面白名单外的任何 App），
 *     等于使用者打开系统设置也要先看 1 秒 MIMU 的加载图 —— 这不是美化，是添堵；
 *   · 它在 decorView 上又盖了一层同样的绘制，和 Compose 里的加载层**重复画**，
 *     8541E 上白白多一份 30fps 的重绘；
 *   · 盖层还带一个 5 秒兜底定时器，Activity 频繁开关时是一串多余的 postDelayed。
 *
 *   现在职责收敛成一句话：**只在本 App 冷启动、第一帧还没出来时，把窗口背景换成
 *   同色 + 图标 + 一圈静态进度**，避免白屏闪一下。动画和时长全部交给 Compose 的
 *   `ui/LaunchGate.kt`（三套界面共用、可开关、有最短/最长约束）。
 */
object LaunchAnimHook {

    private const val P_ON = "persist.mimupro.launch_anim"
    private const val P_MS = "persist.mimupro.load_ms"

    /** 只处理自己的进程：别的 App 的冷启动不归我们管，也不该被我们的品牌盖住。 */
    private const val SELF = "com.mimu.ui.pro"

    private fun shouldSkip(pkg: String): Boolean = pkg != SELF

    fun installAll() {
        // 关闭时零成本：不在每个进程的 Activity.onCreate 上挂回调
        if (!enabled()) return
        try {
            val actCls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(actCls, "onCreate", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (shouldSkip(act.packageName)) return
                        if (!enabled()) return
                        act.window?.setBackgroundDrawable(LoadDrawable(act))
                    } catch (_: Throwable) {
                    }
                }

                // ★ 首帧之后不再叠任何东西：Compose 的 LaunchGate 会接手，
                //   两层同时画同一个加载态纯属浪费（见类注释）。
            })
        } catch (_: Throwable) {
        }
    }

    private fun prop(key: String, def: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, def) as? String) ?: def
    } catch (_: Throwable) {
        def
    }

    /** 默认关闭，使用者主动打开才生效。 */
    private fun enabled(): Boolean = prop(P_ON, "0") == "1"
}
