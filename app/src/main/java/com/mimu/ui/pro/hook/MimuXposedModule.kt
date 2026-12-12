package com.mimu.ui.pro.hook

import com.mimu.ui.pro.hook.xp.MimuBootstrap
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

/**
 * libxposed 现代入口（META-INF/xposed/java_init.list）。
 *
 * ★ 构造签名 (XposedInterface, ModuleLoadedParam) 是框架反射 newInstance 时约定的，
 *   但 XposedModule / XposedInterfaceWrapper 只有隐式无参构造 —— 框架是在实例化之后
 *   再调 attachFramework() 注入 base 的。所以这里必须 super()，且**不能在 init 里碰 base**；
 *   所有 XposedInterface 调用都要等 onModuleLoaded() 之后（此时已 attach）。
 *
 * ★ 现在覆写三个回调（按 101 的设计意图用，而不是只挂最早的 onModuleLoaded）：
 *   · onModuleLoaded          —— 模块级初始化；兜底在这里装配一次。
 *   · onPackageLoaded         —— 目标进程**带着自己的 classLoader** 进来。
 *     以后要 hook 宿主 App 自己的类（不是 framework 类）就必须依赖这个 classLoader；
 *     现在框架类虽然能从 system classloader 取到，但拿正确的 loader 更稳，
 *     也方便日志里一眼看出"这一进程到底被注入了没"。
 *   · onSystemServerStarting  —— system_server 专属入口，早于任何 Application 创建。
 *     无障碍守护（A11yHook）就住在这里，早装早生效，不用等 attachBaseContext。
 *
 *   ⚠️ onPackageReady 仍然不用：它的参数需要 API 29+，本机是 8.1（API 27）。
 *
 * ★ 101 专属 API 全部隔离在 Engine101 / XpProbe 里，并且靠反射行为探测，
 *   只支持 API 100 的框架不会因类链接差异直接崩。
 */
class MimuXposedModule : XposedModule {

    /** 双参构造路径下框架直接给的 base（无参路径为 null）。 */
    @Volatile
    private var ctorBase: XposedInterface? = null

    /**
     * 主路径：框架 newInstance() 走无参构造，之后再 attachFramework 注入 base。
     *
     * ★ 2026-11-13 事故根因：XposedModule / XposedInterfaceWrapper 在 101.0.1
     *   都只有无参构造，框架流程是 newInstance() → attachFramework() → onModuleLoaded()。
     *   上一版只给了 (XposedInterface, ModuleLoadedParam) 双参构造，
     *   Vector 2.1 直接 `Failed to instantiate`，整个模块所有 Hook 全部失效。
     */
    constructor() : super()

    /**
     * 兼容路径：有些实现直接用 (base, param) 构造并在构造里完成注入。
     * attachFramework 只是简单赋值，重复调用无害。
     */
    constructor(base: XposedInterface, param: ModuleLoadedParam) : super() {
        ctorBase = base
        try {
            attachFramework(base)
        } catch (_: Throwable) {
        }
    }

    /**
     * 目标进程加载：101 给的是 PackageLoadedParam，能拿到包名和**该进程的 classLoader**。
     *
     * 这一步不只是"再装一次"——它是唯一能在正确 classLoader 下装钩子的时机。
     * MimuBootstrap 是幂等的：已经装过就只补日志，不会重复挂钩。
     */
    override fun onPackageLoaded(param: PackageLoadedParam) {
        try {
            val pkg = param.packageName
            val first = try {
                param.isFirstPackage
            } catch (_: Throwable) {
                false
            }
            android.util.Log.i("MIMUX2", "onPackageLoaded pkg=$pkg first=$first")
            // 把框架给的包名带下去：HookEntry 靠它决定这一进程该装哪几组 hook，
            // 省掉与它无关的 findClass / hookAllMethods。
            MimuBootstrap.install(this, "onPackageLoaded[$pkg]", pkg)
        } catch (t: Throwable) {
            android.util.Log.e("MIMUPro", "onPackageLoaded bootstrap failed", t)
        }
    }

    /**
     * system_server 启动前（101 专属回调）。
     *
     * 这个时机比 Application.onCreate 更早，classLoader 也已经就绪，
     * 是无障碍守护最理想的安装点：能在 AMS/AccessibilityManagerService 开始
     * 处理任何请求之前就把 Settings.Secure 的写入点挂上。
     */
    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        try {
            android.util.Log.i("MIMUX2", "onSystemServerStarting")
            // system_server 的包名在框架里有时报 "android"，这里统一按 system_server
            // 交给裁剪表（表里两个名字都登记了，见 HookEntry.PROC_SCOPE）。
            MimuBootstrap.install(this, "onSystemServerStarting", "system_server")
        } catch (t: Throwable) {
            android.util.Log.e("MIMUPro", "systemServer bootstrap failed", t)
        }
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        // ★ 2026-11-13 事故根因：XposedModule / XposedInterfaceWrapper 在 101.0.1
        //   都只有无参构造，框架流程是 newInstance() → attachFramework() → onModuleLoaded()。
        //   上一版只给了 (XposedInterface, ModuleLoadedParam) 双参构造，
        //   Vector 2.1 直接 Failed to instantiate，整个模块所有 Hook 全部失效。
        //   现在无参构造是主路径，双参构造作为兼容。
        var apiVer = -1
        val attached = try {
            apiVer = getApiVersion()
            true
        } catch (_: Throwable) {
            false
        }
        // 诊断用：logcat tag MIMUX2，一次就能看出框架走的是哪条路
        android.util.Log.i(
            "MIMUX2",
            "onModuleLoaded ctorBase=${ctorBase != null} attached=$attached apiVersion=$apiVer"
        )
        val proc = try {
            param.processName
        } catch (_: Throwable) {
            "?"
        }
        try {
            // attach 成功才能把 this 当 XposedInterface 用；没 attach 就用构造里拿到的 base，
            // 两者都没有才回落 legacy。
            val b: Any? = when {
                attached -> this
                ctorBase != null -> ctorBase
                else -> null
            }
            // param.processName 就是框架眼里"当前是哪个进程"，比读 /proc 更可靠：
            // 它不依赖进程有没有把 argv[0] 改掉。三个回调谁先到谁决定裁剪范围，
            // 名字不可信时 HookEntry 会自动退回全装。
            MimuBootstrap.install(b, "libxposed-entry[$proc]", proc.takeIf { it != "?" })
        } catch (t: Throwable) {
            android.util.Log.e("MIMUPro", "libxposed bootstrap failed", t)
        }
    }
}
