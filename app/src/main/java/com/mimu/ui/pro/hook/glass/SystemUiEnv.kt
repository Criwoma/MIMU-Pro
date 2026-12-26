package com.mimu.ui.pro.hook.glass

import android.app.Application
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import java.util.concurrent.CopyOnWriteArrayList

/**
 * SystemUiEnv —— SystemUI 主进程的公共宿主工具（供 LiquidGlassHook 使用）。
 *
 * 做三件事：
 *   1. 过滤 SystemUI 子进程（本 ROM 还有常驻的 com.android.systemui:ImageWallpaper，
 *      框架按包名注入，不过滤会在子进程里重复安装逻辑）；
 *   2. 提供「SystemUI Application 就绪」回调（attachBaseContext / onCreate 双时机）；
 *   3. 反射 WindowManagerGlobal.mViews/mParams 找 type=2000 的全屏状态栏窗口根 ViewGroup，
 *      并给出把不拦截触摸的玻璃层挂到最底层的方法。
 *
 * 注意：这里所有系统类都只在方法体里使用，不在伴生对象/静态初始化里碰 Android UI 类。
 */
object SystemUiEnv {

    const val TAG = "MIMUPro/Glass"
    const val SYSUI = "com.android.systemui"
    const val TYPE_STATUS_BAR = 2000
    const val TYPE_ERROR = 2010
    const val TYPE_OVERLAY = 2038
    const val TYPE_ALERT = 2003
    const val TITLE = "MIMU.LiquidGlass"

    @Volatile
    private var app: Application? = null

    @Volatile
    private var hooked = false

    private val listeners = CopyOnWriteArrayList<(Application) -> Unit>()

    /** 当前进程的 argv[0]（读不到返回空串）。 */
    fun currentCmdline(): String = try {
        java.io.File("/proc/self/cmdline").readBytes()
            .toString(Charsets.ISO_8859_1)
            .trim { it <= ' ' || it == '\u0000' }
    } catch (_: Throwable) {
        ""
    }

    /** 当前是否跑在 com.android.systemui:* 子进程（不是主进程）。 */
    fun isSubProcess(): Boolean = currentCmdline().startsWith("$SYSUI:")

    fun main(): Handler = Handler(Looper.getMainLooper())

    /**
     * 注册 SystemUI 主进程就绪回调（只回调一次）。
     *
     * 如果已经就绪则立刻同步回调；否则挂 ContextWrapper.attachBaseContext 和
     * Application.onCreate 两个时机 —— attach 阶段可能太早（资源/Context 未完全就绪），
     * 回调抛异常会清空就绪标记，让 onCreate 再试一次。
     */
    fun onReady(listener: (Application) -> Unit) {
        val cur = app
        if (cur != null) {
            runCatching { listener(cur) }
                .onFailure { Hook.log("$TAG: ready listener failed: $it") }
            return
        }
        listeners.add(listener)
        installEntryHooks()
    }

    @Synchronized
    private fun installEntryHooks() {
        if (hooked) return
        hooked = true
        try {
            Hook.hookAllMethods(
                Hook.findClass("android.content.ContextWrapper", null),
                "attachBaseContext",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val a = param.thisObject as? Application ?: return
                            if (a.packageName == SYSUI) dispatchReady(a)
                        } catch (_: Throwable) {
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            Hook.log("$TAG: hook attachBaseContext failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        try {
            Hook.hookAllMethods(
                Hook.findClass("android.app.Application", null),
                "onCreate",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val a = param.thisObject as? Application ?: return
                            if (a.packageName == SYSUI) dispatchReady(a)
                        } catch (_: Throwable) {
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            Hook.log("$TAG: hook Application.onCreate failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun dispatchReady(a: Application) {
        if (app != null) return
        // ★ 2026-12-26：onPackageLoaded 阶段 /proc/self/cmdline 还没切成子进程名，
        //   installAll 里的过滤抓不到 com.android.systemui:ImageWallpaper；
        //   Application 创建时 cmdline 已经是最终进程名，这里再判一次，
        //   否则玻璃心跳/钩子会在壁纸子进程里再跑一份（日志里每 9s 一条 heartbeat）。
        if (isSubProcess()) {
            Hook.log("$TAG: skip subprocess ready (${currentCmdline()})")
            return
        }
        app = a
        var ok = true
        for (l in listeners) {
            try {
                l(a)
            } catch (t: Throwable) {
                ok = false
                Hook.log("$TAG: ready listener failed: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        // 有监听器在过早阶段失败 → 允许 Application.onCreate 再来一次
        if (!ok) app = null
    }

    /**
     * 找 SystemUI 自己的全屏状态栏窗口根 ViewGroup（type=2000、高度 ≥ 屏幕 60%）。
     * 与 IslandWindow.statusBarRoot 同一套反射逻辑；height<=0 视为尚未布局。
     */
    fun statusBarRoot(a: Application): ViewGroup? {
        return try {
            val clz = Class.forName("android.view.WindowManagerGlobal")
            val inst = try {
                clz.getMethod("getInstance").invoke(null)
            } catch (_: Throwable) {
                null
            }

            fun fieldList(name: String): List<Any>? {
                val f = try {
                    clz.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: Throwable) {
                    return null
                }
                val v = try {
                    f.get(inst)
                } catch (_: Throwable) {
                    try {
                        f.get(null)
                    } catch (_: Throwable) {
                        null
                    }
                }
                @Suppress("UNCHECKED_CAST")
                return v as? List<Any>
            }

            val views = fieldList("mViews") ?: return null
            val params = fieldList("mParams") ?: return null
            val minH = a.resources.displayMetrics.heightPixels * 0.6f
            for (i in 0 until minOf(views.size, params.size)) {
                val lp = params[i] as? WindowManager.LayoutParams ?: continue
                if (lp.type != TYPE_STATUS_BAR) continue
                val v = views[i] as? ViewGroup ?: continue
                if (v.height > 0 && v.height >= minH) return v
            }
            null
        } catch (t: Throwable) {
            Hook.log("$TAG: statusBarRoot failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    /** 诊断：把 WindowManagerGlobal 里当前所有窗口 (type/class/width×height) 拼成一行。 */
    fun dumpWindows(a: Application): String {
        return try {
            val clz = Class.forName("android.view.WindowManagerGlobal")
            val inst = clz.getMethod("getInstance").invoke(null)

            fun fieldList(name: String): List<Any>? {
                val f = clz.getDeclaredField(name).apply { isAccessible = true }
                val v = try {
                    f.get(inst)
                } catch (_: Throwable) {
                    try {
                        f.get(null)
                    } catch (_: Throwable) {
                        null
                    }
                }
                @Suppress("UNCHECKED_CAST")
                return v as? List<Any>
            }

            val views = fieldList("mViews") ?: return "mViews=null"
            val params = fieldList("mParams") ?: return "mParams=null"
            val dm = a.resources.displayMetrics
            val sb = StringBuilder("screen=${dm.widthPixels}x${dm.heightPixels} ")
            for (i in 0 until minOf(views.size, params.size)) {
                val p = params[i] as? WindowManager.LayoutParams ?: continue
                val v = views[i] as? View ?: continue
                sb.append(p.type).append('/')
                    .append(v.javaClass.simpleName)
                    .append('(').append(v.width).append('x').append(v.height).append(") ")
            }
            sb.toString()
        } catch (t: Throwable) {
            "dump failed: ${t.javaClass.simpleName}: ${t.message}"
        }
    }

    /** 兜底独立窗口 LayoutParams（与 IslandWindow.params 同一套标志位：不抢焦点、不挡外部触摸）。 */
    fun overlayParams(type: Int, w: Int, h: Int, top: Int = 0): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = top
            title = TITLE
            if (type == TYPE_ERROR || type == TYPE_ALERT) {
                flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
            }
        }

    /**
     * 把玻璃层挂到状态栏窗口最底层（index 0），保证它在状态栏/下拉栏内容下面，
     * 并且显式关掉可点击/可聚焦，不抢任何触摸事件。
     */
    fun attachBehind(root: ViewGroup, view: View, w: Int, h: Int): Boolean = try {
        (view.parent as? ViewGroup)?.removeView(view)
        view.isClickable = false
        view.isFocusable = false
        view.isLongClickable = false
        root.addView(view, 0, FrameLayout.LayoutParams(w, h).apply {
            gravity = Gravity.TOP or Gravity.START
        })
        true
    } catch (t: Throwable) {
        Hook.log("$TAG: attachBehind failed: ${t.javaClass.simpleName}: ${t.message}")
        try {
            (view.parent as? ViewGroup)?.removeView(view)
        } catch (_: Throwable) {
        }
        false
    }
}