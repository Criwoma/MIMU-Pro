package com.mimu.ui.pro.hook

import android.app.Activity
import com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed
import com.highcapable.yukihookapi.hook.xposed.proxy.IYukiHookXposedInit
import com.mimu.ui.pro.anim.LoadDrawable
import com.mimu.ui.pro.core.SystemUiGuard
import com.mimu.ui.pro.hook.glass.LiquidGlassHook
import com.mimu.ui.pro.hook.xp.Hook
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

        /**
         * 每个进程**真正需要**的 hook 组。
         *
         * ★ 为什么需要这张表：
         *   模块入口在**每一个被注入的进程**里都会执行。以前不管哪个进程，
         *   都把全部 13 组 installAll 走一遍 —— 每组至少一次 findClass 加一次
         *   hookAllMethods，注册动作全部压在这台机器的冷启动第一帧之前。
         *   设置进程实际只用 4 组，却要装 13 组，白白多出二十几次反射与方法表遍历；
         *   8541E 上这些开销会直接体现在「点设置要等好几秒」。
         *
         * ★ 只登记**确定知道**的进程：
         *   表里没有的进程（桌面、其它系统进程）一律仍然全装。
         *   这样将来在别处新增 hook 时，哪怕忘了同步这张表，也只是"多装"，
         *   不会出现"该装的没装"这种最难查的静默失效。
         *
         * ★ Beautify 不参与裁剪（见 installAllHooks 里的说明）。
         */
        private val PROC_SCOPE: Map<String, Set<String>> = mapOf(
            "com.android.settings" to setOf(
                "Settings", "SettingsHome", "SettingsSearch", "SettingsList"
            ),
            "com.android.systemui" to setOf("Island", "Charging", "LiquidGlass"),
            "com.android.phone" to setOf("PhoneFix"),
            "com.hsc.walk" to setOf("WalkSteps"),
            "com.hsc.emotion" to setOf("EmotionHealth"),
            "system_server" to setOf("A11y", "Privacy"),
            "android" to setOf("A11y", "Privacy"),
            "com.android.packageinstaller" to setOf("PermSheet"),
            "com.google.android.permissioncontroller" to setOf("PermSheet"),
            "com.mimu.ui.pro" to setOf("LaunchAnim")
        )

        /**
         * 两个入口汇合到这里：业务挂钩点只装一次。
         *
         * @param pkgHint 框架亲口给的包名（libxposed 的 PackageLoadedParam.packageName）。
         *   这个值比 /proc/self/cmdline 更早也更准 —— 它由框架在装载阶段直接传入，
         *   不依赖进程有没有把 argv[0] 改掉。legacy 入口拿不到，传 null。
         */
        fun installAllHooks(pkgHint: String? = null) {
            // 第三级保底：全部 Hook 与 Root 提权已停用，直接返回，不做任何注入。
            if (SystemUiGuard.masterOff()) {
                Hook.log("MIMUPro: master_off=1, skip all hooks")
                return
            }
            val proc = pkgHint?.takeIf { it.isNotBlank() } ?: currentProcessName()
            val trusted = isTrustedProcName(proc)
            // 名字不可信 → scope 为 null → 全装（保持历史行为，宁可多装不可漏装）
            val scope = if (trusted) PROC_SCOPE[proc] else null
            Hook.log(
                "MIMUPro: onHook in '$proc' trusted=$trusted scope=" +
                        (scope?.joinToString("/") ?: "all")
            )

            // 第二级保底：SystemUI 相关 Hook（灵动岛 / 充电 / 玻璃）被停用。
            val sysuiHookAllowed = SystemUiGuard.systemUiHookAllowed()

            /** 该进程登记过 → 只装登记的组；没登记 → 全装。 */
            fun need(tag: String): Boolean {
                // 第二级保底：无论 scope 是否为空（未知进程），SystemUI 相关 Hook 都先被停用。
            if (proc == "com.android.systemui" && !sysuiHookAllowed &&
                (tag == "Island" || tag == "Charging" || tag == "LiquidGlass")
                ) return false
                return scope == null || tag in scope
            }

            // ★ 关于「按进程名提前 return」的历史教训（别退回去）：
            //   实测本 ROM 在 fork 出设置进程后、handleLoadPackage 阶段，
            //   /proc/self/cmdline 仍然是 "zygote64"（进程名还没被 setArgV0 改掉），
            //   当年按进程名 return 的做法把唯一的目标进程 com.android.settings
            //   误杀掉了，模块「装了却完全没生效」。
            //   所以这里**不做 return**：名字认不出来时照样全装（见上面的 trusted），
            //   只有名字明确认得出来时，才把与它无关的 hook 组裁掉。
            // ★ 每个 hook 组独立 try/catch（致命教训）：
            //   上一次给 SettingsHomeHook 加了一个静态字段，它的 <clinit> 在
            //   zygote fork 阶段就抛了 NPE，异常直接掀掉整个 onHook ——
            //   后面的 hook 根本没装上；在 SystemUI 里更糟，进程启动即崩、
            //   无限重启，状态栏和下拉栏全没了。
            if (need("LaunchAnim")) safe("LaunchAnim") { LaunchAnimHook.installAll() }
            if (need("Settings")) safe("Settings") { SettingsHook.installAll() }
            if (need("SettingsHome")) safe("SettingsHome") { SettingsHomeHook.installAll() }
            // ★ 2026-11-28 新增：系统设置里的悬浮搜索（需求，独立 try/catch 避免拖垮其他 hook）
            if (need("SettingsSearch")) safe("SettingsSearch") { SettingsSearchHook.installAll() }
            if (need("PhoneFix")) safe("PhoneFix") { PhoneFixHook.installAll() }
            if (need("Island")) safe("Island") { IslandHook.installAll() }
            // 充电动画补功率：只对 com.android.systemui.CharingVideoActivity 生效
            if (need("Charging")) safe("Charging") { ChargingHook.installAll() }
            // 新的 SystemUI 液态镜面 Hook 独立实现；默认关闭，只在主进程注册。
            // Keep the prior frosted mode isolated; the new liquid mode never calls this renderer.
            if (need("LiquidGlass")) safe("LegacyFrosted") { LiquidGlassHook.installAll() }
            // 无障碍守护：只在 system_server 里生效（内部判 uid，其它进程直接退）。
            if (need("A11y")) safe("A11y") { A11yHook.installAll() }
            // 系统提示框美化：改的是 AlertController 这个 framework 类，
            // 任何一个进程弹出系统对话框都会经过它。限制到某几个进程会漏掉
            // 其它宿主上的系统框，所以这一组**永远装**（只有一次 findClass
            // 加一次 hookAllMethods，代价可控）。
            safe("Beautify") { SystemUiBeautifyHook.installAll() }
            // 隐私袋：切到相机/麦克风/定位时，屏幕正中弹一张卡（仅 system_server）
            if (need("Privacy")) safe("Privacy") { PrivacyBagHook.installAll() }
            // ★ 2026-12-19：权限询问窗曾改回 Hook 方案 —— 在 com.android.packageinstaller 里
            //   hook GrantPermissionsActivity.onResume，按文字找原按钮后盖一层 Canvas 自绘全屏界面。
            // ★ 2026-12-20：系统现已原生拥有权限窗口，不再需要该自绘权限窗；
            //   功能入口已隐藏、Hook 不再安装，PermissionDialogHook 代码保留不删。
            // PROC_SCOPE 仍保留这两个进程的稀疏 scope，避免它们变成未登记进程而全量装 Hook。
            // if (need("PermSheet")) safe("PermSheet") { PermissionDialogHook.installAll() }
            // 系统设置列表的入场动画：给 RecyclerView 挂布局动画，不接管滚动
            if (need("SettingsList")) safe("SettingsList") { SettingsListAnimHook.installAll() }
            // 计步步数改写：只在该应用进程里写它自己的偏好（实验）
            if (need("WalkSteps")) safe("WalkSteps") { WalkHook.installAll() }
            // 情绪健康设备授权绕过：只在该应用进程里生效（实验性开关控制）
            if (need("EmotionHealth")) safe("EmotionHealth") { EmotionHook.installAll() }
        }

        /**
         * 进程名是否已经可信到可以拿来做裁剪。
         *
         * 早期阶段本 ROM 会给出 `zygote` / `zygote64` / `<pre-initialized>`
         * 这类占位值，拿它们去查表只会查不到东西。查不到不等于「不需要」，
         * 所以统一退回全装。
         */
        private fun isTrustedProcName(proc: String): Boolean {
            if (proc.isBlank()) return false
            if (proc == "zygote" || proc == "zygote64") return false
            if (proc.startsWith("<")) return false
            return proc.contains('.') || proc == "system_server"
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
