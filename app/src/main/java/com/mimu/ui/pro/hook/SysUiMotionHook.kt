package com.mimu.ui.pro.hook

import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook

/**
 * SysUiMotionHook —— 把系统界面的过渡节奏对齐到本应用那套曲线（实验性，默认关闭）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么做成"只动时长与缓动"，而不是重写某个面板
 * ══════════════════════════════════════════════════════════════════════
 *  重写系统界面的展开/收拢要绑定具体 ROM 的内部类与方法签名，换个固件就全废；
 *  而且一旦钩错位置，最坏的结果是状态栏进程反复崩溃 —— 那等于整块屏没有通知栏。
 *
 *  这里只做两件**可逆、影响面可控**的事：
 *    ① 时长归一：超过 300ms 的动画压到 300ms、短于 120ms 的提到 120ms；
 *    ② 缓动归一：系统默认的线性/加减速换成本应用统一的 (0.23, 1, 0.32, 1)。
 *  两者都只改参数，不改执行流程；任何一个回调里出了异常都直接 return 原值。
 *
 *  ★ 开关走系统属性 persist.mimupro.sysui_motion（默认 0 = 关）：
 *    出问题可以直接 `setprop persist.mimupro.sysui_motion 0` 再重启系统界面复位，
 *    不需要卸载模块 —— 这是这类高风险 hook 必须留的退路。
 *
 *  ★ 只在 com.android.systemui 主进程装：系统界面还有一个 ImageWallpaper 子进程，
 *    在那里改动画没有任何作用，只会多一份崩溃风险（侧边栏双把手就是栽在这上面）。
 */
object SysUiMotionHook {

    private const val P_ON = "persist.mimupro.sysui_motion"
    private const val TARGET = "com.android.systemui"
    private const val TAG = "MIMUPro/SysUiMotion"

    /** 应用统一的强 ease-out：前段快、尾段软，Apple 那套转场用的就是这条曲线。 */
    private val EASE_OUT: Interpolator by lazy {
        PathInterpolator(0.23f, 1f, 0.32f, 1f)
    }

    private var applied = 0

    /**
     * 进程归属：0 = 还没判出来，1 = 就是系统界面，2 = 别的注入进程。
     *
     * ★ 为什么不在安装时判：SystemUI 启动早期 `/proc/self/cmdline` 的值是
     *   `<pre-initialized>`（进程名还没被真正写上），按名字判断会当场退出 ——
     *   第一次真机验证就是这样"装上了但一次都没生效"。
     *   改成**第一次真正被调用时**才判定：那时动画已经在跑了，进程名必然就绪。
     */
    private var gate = 0

    fun installAll() {
        if (!enabled()) return
        try {
            val cls = Hook.findClass("android.view.ViewPropertyAnimator", null)
            Hook.hookAllMethods(cls, "setDuration", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!shouldRun()) return
                    val d = (param.args.firstOrNull() as? Long) ?: return
                    val fixed = normalize(d)
                    if (fixed != d) {
                        param.args[0] = fixed
                        note("duration $d -> $fixed")
                    }
                }
            })
            Hook.hookAllMethods(cls, "setInterpolator", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!shouldRun()) return
                    val src = param.args.firstOrNull() as? Interpolator ?: return
                    // 只替换系统默认那两种：弹簧/自定义曲线是界面作者故意写的，别覆盖
                    if (src is LinearInterpolator || src is AccelerateDecelerateInterpolator) {
                        param.args[0] = EASE_OUT
                        note("interpolator -> ease-out")
                    }
                }
            })
            Hook.log("$TAG installed (gate deferred)")
        } catch (t: Throwable) {
            Hook.log("$TAG install failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** 是否该在这套动画上动手。判定一次就缓存，未判出来时先放行（下次还会再判）。 */
    private fun shouldRun(): Boolean {
        if (gate != 0) return gate == 1
        val p = processName()
        return when {
            p == TARGET -> {
                gate = 1
                Hook.log("$TAG active in '$p'")
                true
            }
            // 名字还没就绪：先按"是"处理，等它变成真名再落定
            p.isEmpty() || p == "<pre-initialized>" -> true
            else -> {
                gate = 2
                Hook.log("$TAG skip in '$p'")
                false
            }
        }
    }

    /**
     * 时长归一。
     *
     * 上下界对应"能感觉到但不拖"的区间：300ms 以上在这块屏上明显拖沓，
     * 120ms 以下又短到看不出动作（只剩一个突兀的跳变）。
     */
    private fun normalize(d: Long): Long = when {
        d <= 0L -> d          // 0 = 立刻完成，是调用方刻意的选择，不改
        d > 300L -> 300L
        d < 120L -> 120L
        else -> d
    }

    /** 日志别刷屏：改一千次和改一次是一回事，只报前几次与总数。 */
    private fun note(what: String) {
        applied++
        if (applied <= 3 || applied % 50 == 0) Hook.log("$TAG $what (#$applied)")
    }

    private fun processName(): String = try {
        java.io.File("/proc/self/cmdline").readBytes()
            .toString(Charsets.ISO_8859_1)
            .trim { it == ' ' || it == '\u0000' || it.isWhitespace() }
    } catch (_: Throwable) {
        ""
    }

    private fun enabled(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, P_ON, "0") as? String) == "1"
    } catch (_: Throwable) {
        false
    }
}
