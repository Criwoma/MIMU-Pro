package com.mimu.ui.pro.hook.glass

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.SeekBar
import com.mimu.ui.pro.core.GlassCfg
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LiquidGlassHook —— SystemUI 主进程全局液态玻璃（2026-12-20 完成版）。
 *
 * 覆盖所有 SystemUI 的玻璃表面，不再局限于状态栏：
 *   · StatusBarWindowView：通知栏 / 控制中心整块背景（PanelView 展开度驱动 alpha）
 *   · QSContainerImpl：快捷开关面板本身（覆盖 ROM 原白底圆角「假玻璃」）
 *   · VolumeDialogImpl：音量条对话框
 *   · GlobalActionsDialog：电源菜单
 *   · RecentsActivity：最近任务
 *   · BrightnessDialog：亮度条（复用同一宿主挂载逻辑）
 *
 * 核心链路严格按桌面列表液态玻璃取证结果移植：
 *   SurfaceControl.screenshot() → 抹掉状态栏图标区 → 40% 下采样 →
 *   C2617x 同款两遍滑动 box blur（radius=3）→ EGL14/GLES20 纹理 →
 *   桌面原版 GLSL（sdRoundBox + Snell 折射 + Schlick 菲涅尔 + bevel 银边 +
 *   方向高光 + 顶部细高光 + tint）→ 挂到各宿主 index=0，不拦截触摸。
 *
 * 关闭方式：设置 → 实验性 → 系统界面液态玻璃 开关（写 persist.mimupro.glass_on），
 * 900ms 心跳热生效；关闭时立刻移除全部 View、恢复宿主背景并释放 EGL/Bitmap/线程。
 * 所有异常只写 MIMUPro/Glass 日志，绝不冒泡到 SystemUI。
 */
object LiquidGlassHook {

    private const val TAG = "MIMUPro/Glass"
    private const val KEY_STATUSBAR = "statusbar"
    private const val P_GLASS2 = "persist.mimupro.glass2_on"
    private const val HEADS_UP_PREFIX = "headsup@"
    private const val BRIGHT_THUMB_TAG = "mimu_bright_dot"
    /** 同时最多保留几个横幅通知玻璃宿主（多出来的先移除最早的，防一屏几十个 EGL 实例）。 */
    private const val MAX_HEADSUP_HOSTS = 2
    private fun glass2On(): Boolean = try { GlassCfg.getProp(P_GLASS2, "0") == "1" } catch (_: Throwable) { false }

    @Volatile private var booted = false
    @Volatile private var hooksInstalled = false
    private var app: Application? = null
    private var statusRootRef: ViewGroup? = null

    private val hosts = LinkedHashMap<String, Host>()
    private val mainHandler: Handler get() = SystemUiEnv.main()

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val captureBusy = AtomicBoolean(false)
    @Volatile private var pendingCapture = false
    @Volatile private var lastCaptureAt = 0L
    @Volatile private var expandedFraction = 0f
    @Volatile private var lastFraction = -1f
    @Volatile private var lastRootW = 0
    @Volatile private var lastRootH = 0
    @Volatile private var lastOnState: Boolean? = null
    @Volatile private var lastRenderStyle: GlassCfg.Style? = null
    @Volatile private var captureFailLogged = false
    private var latestBg: Bitmap? = null
    private var receiverRegistered = false
    private var lastCollapseCaptureAt = 0L
    private var heartbeatCount = 0

    private class Host(
        val key: String,
        val host: ViewGroup,
        val view: GlassView,
        val cornerPx: Float,
        val clearBackground: Boolean,
        val fixedAlpha: Float, // <0 表示跟随下拉展开度
        val originalBackground: Drawable?,
        val onRemove: (() -> Unit)? = null
    )
    private var fakeGlassHooked = false
    private var glassTranspHooked = false
    private var shadeTranspHooked = false
    private val modernControls = HashMap<String, View>()

    fun installAll() {
        if (SystemUiEnv.isSubProcess()) {
            Hook.log("$TAG: skip subprocess (${SystemUiEnv.SYSUI}:*)")
            return
        }
        SystemUiEnv.onReady { a -> bootstrap(a) }
        Hook.log("$TAG: installed (waiting for SystemUI Application)")
    }

    private fun bootstrap(a: Application) {
        if (booted) return
        // ★ 2026-12-26：Application 创建时 cmdline 已是最终进程名。onPackageLoaded 阶段
        //   的 installAll 判断抓不到 ImageWallpaper 子进程，这里必须再判一次，
        //   否则壁纸进程也会跑玻璃心跳、挂钩子（日志里每 9s 一条 waiting status bar root）。
        if (SystemUiEnv.isSubProcess()) {
            booted = true
            Hook.log("$TAG: bootstrap skip subprocess (${SystemUiEnv.currentCmdline()})")
            return
        }
        booted = true
        app = a
        try {
            val style = GlassCfg.readStyle()
            Hook.log(
                "$TAG: bootstrap api=${Build.VERSION.SDK_INT} on=${style.on} " +
                        "blur=${style.blur} refract=${style.refractPx}px/${style.refractPct}% " +
                        "downscale=${style.downscalePct}% captureDelay=${style.captureDelayMs}ms " +
                        "frame=${style.frameMs}ms"
            )
            installHooks(a)
            installReceiver(a)
            startCaptureThread()
            startHeartbeat()
            if (style.on) {
                mainHandler.post { postInstallStatusBar("bootstrap") }
            } else {
                Hook.log("$TAG: standby (${GlassCfg.P_ON} != 1)")
            }
        } catch (t: Throwable) {
            booted = false
            Hook.log("$TAG: bootstrap failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    // ------------------------------------------------------------------
    // 钩子：状态栏 / 通知面板 / QS / 音量 / 电源菜单 / 最近任务 / 亮度
    // ------------------------------------------------------------------

    private fun installHooks(a: Application) {
        if (hooksInstalled) return
        val cl = a.classLoader
        var primaryOk = true

        // 1) StatusBar.createAndAddWindows() after —— 主窗口准备完成
        try {
            val sb = Hook.findClass("com.android.systemui.statusbar.phone.StatusBar", cl)
            Hook.hookAllMethods(sb, "createAndAddWindows", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        Hook.log("$TAG: onHook StatusBar.createAndAddWindows")
                        mainHandler.postDelayed({ postInstallStatusBar("createAndAddWindows") }, 120L)
                        mainHandler.postDelayed({ postInstallStatusBar("createAndAddWindows+500") }, 500L)
                    } catch (_: Throwable) {}
                }
            })
        } catch (t: Throwable) {
            primaryOk = false
            Hook.log("$TAG: hook StatusBar failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 2) StatusBarWindowView 挂载/填充完成
        try {
            val sbw = Hook.findClass("com.android.systemui.statusbar.phone.StatusBarWindowView", cl)
            val ready = object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try { mainHandler.postDelayed({ postInstallStatusBar("StatusBarWindowView") }, 80L) } catch (_: Throwable) {}
                }
            }
            try { Hook.hookAllMethods(sbw, "onFinishInflate", ready) } catch (_: Throwable) {}
            try { Hook.hookAllMethods(sbw, "onAttachedToWindow", ready) } catch (_: Throwable) {}
        } catch (t: Throwable) {
            Hook.log("$TAG: hook StatusBarWindowView failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 3) PanelView / NotificationPanelView 展开度
        try {
            val panel = Hook.findClass("com.android.systemui.statusbar.phone.PanelView", cl)
            hookPanel(panel)
            try {
                val np = Hook.findClass("com.android.systemui.statusbar.phone.NotificationPanelView", cl)
                hookPanel(np)
            } catch (_: Throwable) {}
        } catch (t: Throwable) {
            primaryOk = false
            Hook.log("$TAG: hook PanelView failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 4) QSContainerImpl —— 原白底圆角假玻璃卡片 → 真液态玻璃
        try {
            var qs: Class<*>? = null
            for (name in arrayOf("com.android.systemui.qs.QSContainerImpl", "com.android.systemui.p003qs.QSContainerImpl")) {
                qs = try { Hook.findClass(name, cl) } catch (_: Throwable) { null }
                if (qs != null) {
                    Hook.log("$TAG: QS class = ${qs.name}")
                    break
                }
            }
            if (qs != null) {
                Hook.hookAllMethods(qs, "onFinishInflate", object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) { attachQs(param.thisObject) }
                })
                Hook.hookAllMethods(qs, "setExpansion", object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            mainHandler.post { applyGeometrySafe() }
                            mainHandler.postDelayed({ applyGeometrySafe() }, 70L)
                        } catch (_: Throwable) {}
                    }
                })
            } else {
                Hook.log("$TAG: QSContainerImpl class not found")
            }
        } catch (t: Throwable) {
            Hook.log("$TAG: hook QSContainerImpl failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 5) VolumeDialogImpl —— 音量条
        try {
            val vol = Hook.findClass("com.android.systemui.volume.VolumeDialogImpl", cl)
            val showHook = object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try { captureNow("volume-show") } catch (_: Throwable) {}
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        mainHandler.postDelayed({ attachVolume(param.thisObject) }, 90L)
                        mainHandler.postDelayed({ attachVolume(param.thisObject) }, 280L)
                    } catch (_: Throwable) {}
                }
            }
            try { Hook.hookAllMethods(vol, "show", showHook) } catch (_: Throwable) {}
            try { Hook.hookAllMethods(vol, "showH", showHook) } catch (_: Throwable) {}
            val hideHook = object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val key = "volume@" + System.identityHashCode(param.thisObject)
                        mainHandler.postDelayed({ removeHost(key, "volume-dismiss") }, 320L)
                    } catch (_: Throwable) {}
                }
            }
            try { Hook.hookAllMethods(vol, "dismiss", hideHook) } catch (_: Throwable) {}
            try { Hook.hookAllMethods(vol, "dismissH", hideHook) } catch (_: Throwable) {}
        } catch (t: Throwable) {
            Hook.log("$TAG: hook VolumeDialogImpl failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 6) GlobalActionsDialog —— 电源菜单
        try {
            val ga = Hook.findClass("com.android.systemui.globalactions.GlobalActionsDialog", cl)
            Hook.hookAllMethods(ga, "showDialog", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try { captureNow("globalactions-show") } catch (_: Throwable) {}
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        mainHandler.postDelayed({ attachGlobalActions(param.thisObject) }, 120L)
                        mainHandler.postDelayed({ attachGlobalActions(param.thisObject) }, 320L)
                    } catch (_: Throwable) {}
                }
            })
            Hook.hookAllMethods(ga, "onDismiss", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val key = "ga@" + System.identityHashCode(param.thisObject)
                        mainHandler.postDelayed({ removeHost(key, "globalactions-dismiss") }, 120L)
                    } catch (_: Throwable) {}
                }
            })
        } catch (t: Throwable) {
            Hook.log("$TAG: hook GlobalActionsDialog failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 7) RecentsActivity —— 最近任务
        try {
            val rec = Hook.findClass("com.android.systemui.recents.RecentsActivity", cl)
            Hook.hookAllMethods(rec, "onResume", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        mainHandler.postDelayed({ attachRecents(param.thisObject) }, 80L)
                    } catch (_: Throwable) {}
                }
            })
            val hide = object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val key = "recents@" + System.identityHashCode(param.thisObject)
                        mainHandler.postDelayed({ removeHost(key, "recents-hide") }, 200L)
                    } catch (_: Throwable) {}
                }
            }
            try { Hook.hookAllMethods(rec, "onPause", hide) } catch (_: Throwable) {}
            try { Hook.hookAllMethods(rec, "onDestroy", hide) } catch (_: Throwable) {}
        } catch (t: Throwable) {
            Hook.log("$TAG: hook RecentsActivity failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 8) BrightnessDialog —— 亮度条
        try {
            val br = Hook.findClass("com.android.systemui.settings.BrightnessDialog", cl)
            val show = object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try { captureNow("brightness-show") } catch (_: Throwable) {}
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        mainHandler.postDelayed({ attachActivityWindow(param.thisObject, "brightness@" + System.identityHashCode(param.thisObject), 18f, 1f) }, 100L)
                        mainHandler.postDelayed({ attachActivityWindow(param.thisObject, "brightness@" + System.identityHashCode(param.thisObject), 18f, 1f) }, 300L)
                    } catch (_: Throwable) {}
                }
            }
            try { Hook.hookAllMethods(br, "onStart", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        mainHandler.postDelayed({ attachActivityWindow(param.thisObject, "brightness@" + System.identityHashCode(param.thisObject), 18f, 1f) }, 80L)
                    } catch (_: Throwable) {}
                }
            }) } catch (_: Throwable) {}
            try { Hook.hookAllMethods(br, "dismiss", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try { removeHost("brightness@" + System.identityHashCode(param.thisObject), "brightness-dismiss") } catch (_: Throwable) {}
                }
            }) } catch (_: Throwable) {}
            try { Hook.hookAllMethods(br, "onStop", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try { removeHost("brightness@" + System.identityHashCode(param.thisObject), "brightness-stop") } catch (_: Throwable) {}
                }
            }) } catch (_: Throwable) {}
        } catch (t: Throwable) {
            Hook.log("$TAG: hook BrightnessDialog failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 9) Heads-up 通知横幅 —— 横幅通知卡片背后的真实玻璃层（iOS 通知观感）
        //    标准 AOSP / 厂商类名依次尝试，找不到就跳过，不影响其它宿主。
        try {
            var headsUp: Class<*>? = null
            for (name in arrayOf(
                "com.android.systemui.statusbar.HeadsUpNotificationView",
                "com.android.systemui.statusbar.notification.row.NotificationContentView",
                "com.android.systemui.statusbar.NotificationContentView"
            )) {
                headsUp = try { Hook.findClass(name, cl) } catch (_: Throwable) { null }
                if (headsUp != null) {
                    Hook.log("$TAG: heads-up class = ${headsUp.name}")
                    break
                }
            }
            if (headsUp != null) {
                val ready = object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val o = param.thisObject ?: return
                            // 每个 NotificationContentView 在布局/回收时会反复 attach/detach，
                            // 这里只排队一次轻量检查，真正有尺寸/可见时才挂玻璃（见 attachHeadsUp）。
                            mainHandler.postDelayed({ try { attachHeadsUp(o) } catch (_: Throwable) {} }, 160L)
                        } catch (_: Throwable) {}
                    }
                }
                try { Hook.hookAllMethods(headsUp, "onFinishInflate", ready) } catch (_: Throwable) {}
                try { Hook.hookAllMethods(headsUp, "onAttachedToWindow", ready) } catch (_: Throwable) {}
                Hook.hookAllMethods(headsUp, "onDetachedFromWindow", object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val o = param.thisObject as? View ?: return
                            val key = "headsup@" + System.identityHashCode(o)
                            mainHandler.postDelayed({
                                try {
                                    val h = hosts[key]
                                    // 只有同一实例且真的还处于 detach 才移除：该视图可能 10ms 内又被复用重新 attach
                                    if (h != null && (h.host !== o || !o.isAttachedToWindow)) {
                                        removeHost(key, "headsup-detach")
                                    }
                                } catch (_: Throwable) {}
                            }, 160L)
                        } catch (_: Throwable) {}
                    }
                })
            }
        } catch (t: Throwable) {
            Hook.log("$TAG: hook HeadsUp failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        // 10) 保留 HSC 原生玻璃胶囊与磁贴高光（与用户参考视频一致）。
        // 旧实现调用 installFakeGlassSuppression 把 AdvancedGlass*/HscBaseQsTitleView 的原生玻璃底和描边全部跳过，
        // 导致开启 MIMU 玻璃后顶部图标胶囊、2x3 磁贴的玻璃底和亮边全部消失，观感明显比未开启时更差。
        // 这里不再抑制原生玻璃，由 MIMU 的 GL 层在其后方提供真实模糊即可同时保留参考视频的观感。
        if (!glass2On()) Hook.log("$TAG: native HSC glass preserved (fake-glass suppression disabled)")
        // 11) 通知栏背景彻底透明（跳过 ROM 的 ShapeBlurView / 遮罩绘制）
        try {
            installShadeTransparencyHooks(cl)
        } catch (t: Throwable) {
            Hook.log("$TAG: shade transparency hook failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        // 12) 液态模式控件透明：把 HSC 磁贴的白色假玻璃底压低到几乎全透，保留原生细亮边
        try {
            installGlassTransparencyHooks(cl)
        } catch (t: Throwable) {
            Hook.log("$TAG: glass transparency hook failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        if (primaryOk) hooksInstalled = true
    }

    /** 液态模式：把 HSC 原生磁贴的白色玻璃底降到 10% 透明度，保留边框/高光；彩色激活态保持原样。 */
    private fun installGlassTransparencyHooks(cl: ClassLoader) {
        if (glassTranspHooked) return
        glassTranspHooked = true
        val savedPaint = ThreadLocal<Paint?>()
        val savedColor = ThreadLocal<Int?>()
        val clearFill = object : MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val st = GlassCfg.readStyle()
                    if (!st.on || !st.liquid) return
                    val v = param.thisObject as? View ?: return
                    val p = Hook.getObjectField(v, "backgroundPaint") as? Paint ?: return
                    val c = p.color
                    val a = Color.alpha(c)
                    if (a <= 0) return
                    val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                    // 白色/浅灰半透明玻璃底才压低；蓝色等激活态保持原色
                    if (r >= 0xB8 && g >= 0xB8 && b >= 0xB8) {
                        savedPaint.set(p)
                        savedColor.set(c)
                        p.color = Color.argb((a * 0.10f).toInt().coerceIn(0, 255), r, g, b)
                    }
                } catch (_: Throwable) {}
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    val p = savedPaint.get()
                    val c = savedColor.get()
                    if (p != null && c != null) p.color = c
                    savedPaint.remove()
                    savedColor.remove()
                } catch (_: Throwable) {}
            }
        }
        var n = 0
        for (name in arrayOf(
            "com.android.systemui.hsc.views.AdvancedGlassLinearLayout",
            "com.android.systemui.hsc.views.AdvancedGlassLinearLayoutNot",
            "com.android.systemui.hsc.views.AdvancedGlassTextView",
            "com.android.systemui.hsc.views.AdvancedGlassButton",
            "com.android.systemui.hsc.views.AdvancedGlassImageView",
            "com.android.systemui.hsc.views.qs.HscBaseQsTitleView",
            "com.android.systemui.hsc.views.qs.QsNetDataView"
        )) {
            val cls = try { Hook.findClass(name, cl) } catch (_: Throwable) { null } ?: continue
            try {
                Hook.hookAllMethods(cls, "drawGlassBackground", clearFill)
                n++
            } catch (_: Throwable) {}
        }
        Hook.log("$TAG: glass transparency hooks installed ($n views)")
    }

    private fun installFakeGlassSuppression(cl: ClassLoader) {
        if (fakeGlassHooked) return
        fakeGlassHooked = true
        val targets = arrayOf(
            "com.android.systemui.hsc.views.AdvancedGlassLinearLayout" to arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.AdvancedGlassLinearLayoutNot" to arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.AdvancedGlassTextView" to arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.AdvancedGlassButton" to arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.GlassLinearLayout" to arrayOf("drawGradientBorder"),
            "com.android.systemui.hsc.views.qs.HscBaseQsTitleView" to arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.qs.QsNetDataView" to arrayOf("drawGlassBackground", "drawAdvancedGradientBorder")
        )
        val stopFake = object : MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    if (shouldReplaceFakeGlass(param.thisObject)) param.result = null // void：跳过对应宿主的 ROM 假玻璃绘制
                } catch (_: Throwable) {}
            }
        }
        var hooked = 0
        for ((name, methods) in targets) {
            val cls = try { Hook.findClass(name, cl) } catch (_: Throwable) { null }
            if (cls == null) continue
            for (m in methods) {
                try {
                    Hook.hookAllMethods(cls, m, stopFake)
                    hooked++
                } catch (_: Throwable) {}
            }
        }
        // AdvancedGlassImageView 的 drawGlassBackground 同时承担「激活态纯色圆底」职责
        // （蓝/橙/绿/深灰等）。只跳过白色半透明假玻璃底，保留激活态色块。
        try {
            val imgCls = Hook.findClass("com.android.systemui.hsc.views.AdvancedGlassImageView", cl)
            Hook.hookAllMethods(imgCls, "drawAdvancedGradientBorder", stopFake)
            Hook.hookAllMethods(imgCls, "drawGlassHighlights", stopFake)
            Hook.hookAllMethods(imgCls, "drawGlassBackground", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        if (!shouldReplaceFakeGlass(param.thisObject)) return
                        val v = param.thisObject as? View ?: return
                        val paint = Hook.getObjectField(v, "backgroundPaint") as? Paint ?: return
                        val c = paint.color
                        val a = Color.alpha(c)
                        val r = Color.red(c)
                        val g = Color.green(c)
                        val b = Color.blue(c)
                        // #33FFFFFF 一类白色半透明底 = 假玻璃；不透明度高或带色 = 激活态
                        if (a <= 0xE0 && r >= 0xE0 && g >= 0xE0 && b >= 0xE0) param.result = null
                    } catch (_: Throwable) {}
                }
            })
            hooked += 3
        } catch (_: Throwable) {}
        Hook.log("$TAG: fake-glass suppression installed ($hooked methods)")
    }

    private fun shouldReplaceFakeGlass(instance: Any?): Boolean {
        val style = GlassCfg.readStyle()
        if (!style.on) return false
        val view = instance as? View ?: return style.notifications || style.qs
        if (view.javaClass.name.contains(".views.qs.")) return style.qs
        var parent: android.view.ViewParent? = view.parent
        while (parent is View) {
            if (parent.javaClass.simpleName.contains("QSContainerImpl")) return style.qs
            parent = parent.parent
        }
        return style.notifications
    }

    /** 控制中心背景：液态模式保留 ROM 原生 ShapeBlurView（原背景），只让它更通透；遮罩/暗层跳过。 */
    private fun installShadeTransparencyHooks(cl: ClassLoader) {
        if (shadeTranspHooked) return
        shadeTranspHooked = true
        val savedBlurPaint = ThreadLocal<Paint?>()
        val savedBlurAlpha = ThreadLocal<Int?>()
        val skip = object : MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val st = GlassCfg.readStyle()
                    if (st.on && !st.liquid) param.result = null
                } catch (_: Throwable) {}
            }
        }
        val blurHook = object : MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val st = GlassCfg.readStyle()
                    if (!st.on) return
                    val v = param.thisObject as? View ?: return
                    if (st.liquid) {
                        // 只把原生模糊底图的画笔降到 84% 不透明度，让下方原壁纸透出一点 → 原背景更通透。
                        val p = Hook.getObjectField(v, "mBlurDrawPaint") as? Paint ?: return
                        savedBlurPaint.set(p)
                        savedBlurAlpha.set(p.alpha)
                        p.alpha = (p.alpha.coerceAtLeast(1) * 0.84f).toInt().coerceIn(1, 255)
                    } else {
                        param.result = null
                    }
                } catch (_: Throwable) {}
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    val p = savedBlurPaint.get()
                    val old = savedBlurAlpha.get()
                    if (p != null && old != null) p.alpha = old
                    savedBlurPaint.remove()
                    savedBlurAlpha.remove()
                } catch (_: Throwable) {}
            }
        }
        var n = 0
        try {
            val blurCls = Hook.findClass("com.android.systemui.hsc.ShapeBlurView", cl)
            Hook.hookAllMethods(blurCls, "drawRoundRectBitmap", blurHook); n++
        } catch (_: Throwable) {}
        for ((name, methods) in arrayOf(
            "com.android.systemui.statusbar.ScrimView" to arrayOf("onDraw", "draw"),
            "com.android.systemui.statusbar.BackDropView" to arrayOf("draw")
        )) {
            val cls = try { Hook.findClass(name, cl) } catch (_: Throwable) { null } ?: continue
            for (m in methods) {
                try { Hook.hookAllMethods(cls, m, skip); n++ } catch (_: Throwable) {}
            }
        }
        Hook.log("$TAG: shade transparency hooks installed ($n methods)")
    }

    private fun clearShadeBackgrounds(v: View) {
        try {
            val n = v.javaClass.simpleName
            if (n == "StatusBarWindowView" || n == "HscStatusBarView" ||
                n == "HscNotificationView" || n == "SystemUiIosView") {
                v.background = null
            }
        } catch (_: Throwable) {}
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                try { clearShadeBackgrounds(v.getChildAt(i)) } catch (_: Throwable) {}
            }
        }
    }

    private fun hookPanel(cls: Class<*>) {
        val onFrac = object : MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try { readFraction(param.thisObject) } catch (_: Throwable) {}
            }
        }
        try { Hook.hookAllMethods(cls, "setExpandedHeight", onFrac) } catch (_: Throwable) {}
        try { Hook.hookAllMethods(cls, "setExpandedFraction", onFrac) } catch (_: Throwable) {}
        val expand = object : MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try { onExpandingStarted() } catch (_: Throwable) {}
            }
        }
        try { Hook.hookAllMethods(cls, "onExpandingStarted", expand) } catch (_: Throwable) {}
        val finish = object : MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    readFraction(param.thisObject)
                    scheduleCollapsedCapture("expandingFinished")
                } catch (_: Throwable) {}
            }
        }
        try { Hook.hookAllMethods(cls, "onExpandingFinished", finish) } catch (_: Throwable) {}
    }

    private fun readFraction(panel: Any?) {
        if (panel == null) return
        val frac = try { Hook.callMethod(panel, "getExpandedFraction") as? Float } catch (_: Throwable) { null } ?: return
        onFraction(frac)
    }

    // ------------------------------------------------------------------
    // 宿主挂载
    // ------------------------------------------------------------------

    /** 找到全屏的通知面板容器（id=notification_panel），用作液态玻璃宿主。 */
    private fun findNotificationPanel(root: View): ViewGroup? {
        try {
            val a = app ?: return null
            val id = a.resources.getIdentifier("notification_panel", "id", "com.android.systemui")
            val v = if (id != 0) root.findViewById<View>(id) else null
            if (v is ViewGroup) return v
        } catch (_: Throwable) {}
        return root as? ViewGroup
    }

    private fun findQsView(v: View): ViewGroup? {
        if (v is ViewGroup) {
            if (v.javaClass.simpleName.contains("QSContainerImpl")) return v
            for (i in 0 until v.childCount) {
                val r = findQsView(v.getChildAt(i))
                if (r != null) return r
            }
        }
        return null
    }

    private fun attachQs(obj: Any?) {
        if (obj !is ViewGroup) return
        try {
            val style = GlassCfg.readStyle()
            val key = "qs@" + System.identityHashCode(obj)
            if (!style.on || !style.qs || style.liquid) {
                removeHost(key, "qs-disabled")
                return
            }
            val existing = hosts[key]
            if (existing != null && existing.host === obj) {
                applyHostGeometry(existing, GlassCfg.readStyle(), currentScreenW(), currentScreenH())
                return
            }
            val d = app?.resources?.displayMetrics?.density ?: 1f
            // 原 ROM 在 dispatchDraw 里用 mPaint 画整块白色圆角假玻璃；改成全透明，
            // 下方真正的 GLES 液态玻璃层才能透出来（移除宿主时恢复原颜色）。
            val paint = try { Hook.getObjectField(obj, "mPaint") as? Paint } catch (_: Throwable) { null }
            val origColor = try { paint?.color } catch (_: Throwable) { null }
            if (paint != null) {
                try { paint.color = 0 } catch (_: Throwable) {}
                try { paint.alpha = 0 } catch (_: Throwable) {}
            }
            registerHost(key, obj, 20f * d, clearBg = false, fixedAlpha = 1f) {
                try { if (paint != null && origColor != null) paint.color = origColor } catch (_: Throwable) {}
            }
        } catch (t: Throwable) {
            Hook.log("$TAG: attachQs failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun attachVolume(obj: Any?) {
        if (obj == null) return
        try {
            val style = GlassCfg.readStyle()
            val key = "volume@" + System.identityHashCode(obj)
            if (!style.on || !style.volume) {
                removeHost(key, "volume-disabled")
                return
            }
            var host = Hook.getObjectField(obj, "mDialogView") as? ViewGroup
            if (host == null) {
                val dlg = Hook.getObjectField(obj, "mDialog") as? Dialog
                host = dlg?.window?.decorView as? ViewGroup
            }
            if (host == null) return
            attachModernVolume(obj, key)
        } catch (t: Throwable) {
            Hook.log("$TAG: attachVolume failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun hideDecorChildren(decor: ViewGroup) {
        for (i in 0 until decor.childCount) {
            try { decor.getChildAt(i).visibility = View.INVISIBLE } catch (_: Throwable) {}
        }
    }

    private fun attachModernVolume(obj: Any?, key: String) {
        try {
            val existing = modernControls[key]
            if (existing != null && existing.parent != null) { existing.bringToFront(); return }
            val a = app ?: return
            val impl = obj ?: return
            val dlg = Hook.getObjectField(impl, "mDialog") as? Dialog ?: return
            val win = dlg.window ?: return
            val decor = win.decorView as? ViewGroup ?: return
            val am = a.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val activeStream: () -> Int = {
                (Hook.getObjectField(impl, "mActiveStream") as? Int) ?: AudioManager.STREAM_MUSIC
            }
            val overlay = GlassSliderOverlay(
                a, "音量", GlassSliderOverlay.MODE_VOLUME,
                getFraction = {
                    val stream = activeStream()
                    val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
                    am.getStreamVolume(stream).toFloat() / max
                },
                setFraction = { f ->
                    val stream = activeStream()
                    val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
                    val level = (f * max).toInt().coerceIn(0, max)
                    try {
                        val ctl = Hook.getObjectField(impl, "mController")
                        if (ctl != null) Hook.callMethod(ctl as Any, "setStreamVolume", stream, level)
                    } catch (_: Throwable) {}
                    try { am.setStreamVolume(stream, level, 0) } catch (_: Throwable) {}
                },
                onTouchKeepAlive = { try { if (obj != null) Hook.callMethod(impl, "rescheduleTimeoutH") } catch (_: Throwable) {} },
                onClose = { try { dlg.dismiss() } catch (_: Throwable) {} }
            )
            try {
                val lp = win.attributes
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                lp.x = 0; lp.y = 0
                lp.gravity = Gravity.TOP or Gravity.START
                win.attributes = lp
                win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            } catch (_: Throwable) {}
            try { decor.setBackgroundColor(0) } catch (_: Throwable) {}
            hideDecorChildren(decor)
            decor.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            overlay.bringToFront()
            modernControls[key] = overlay
            Hook.log("$TAG: modern volume UI attached")
        } catch (t: Throwable) {
            Hook.log("$TAG: attachModernVolume failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun attachModernBrightness(obj: Any?, key: String, host: ViewGroup) {
        try {
            val existing = modernControls[key]
            if (existing != null && existing.parent != null) { existing.bringToFront(); return }
            val a = app ?: return
            val act = obj as? Activity ?: return
            val win = act.window ?: return
            val decor = win.decorView as? ViewGroup ?: return
            val seek = findSeekBar(host) ?: run {
                Hook.log("$TAG: brightness seekbar not found; skip modern UI")
                return
            }
            try {
                val lp = win.attributes
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                lp.x = 0; lp.y = 0
                lp.gravity = Gravity.TOP or Gravity.START
                win.attributes = lp
                win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            } catch (_: Throwable) {}
            try { decor.setBackgroundColor(0) } catch (_: Throwable) {}
            hideDecorChildren(decor)
            val overlay = GlassSliderOverlay(
                a, "亮度", GlassSliderOverlay.MODE_BRIGHTNESS,
                getFraction = { seek.progress.toFloat() / seek.max.coerceAtLeast(1) },
                setFraction = { f ->
                    val max = seek.max.coerceAtLeast(1)
                    seek.progress = (f * max).toInt().coerceIn(0, max)
                },
                onClose = { try { act.finish() } catch (_: Throwable) {} }
            )
            decor.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            overlay.bringToFront()
            modernControls[key] = overlay
            Hook.log("$TAG: modern brightness UI attached")
        } catch (t: Throwable) {
            Hook.log("$TAG: attachModernBrightness failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun removeModernControl(key: String) {
        val v = modernControls.remove(key) ?: return
        try {
            val decor = v.parent as? ViewGroup
            (v.parent as? ViewGroup)?.removeView(v)
            if (decor != null) {
                for (i in 0 until decor.childCount) {
                    try { decor.getChildAt(i).visibility = View.VISIBLE } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    private fun attachGlobalActions(obj: Any?) {
        if (obj == null) return
        val key = "ga@" + System.identityHashCode(obj)
        try {
            if (!GlassCfg.readStyle().on) return
            val dlg = Hook.getObjectField(obj, "mDialog") as? Dialog
            if (dlg == null) {
                removeHost(key, "ga-null")
                return
            }
            val host = dlg.window?.decorView as? ViewGroup ?: return
            val d = app?.resources?.displayMetrics?.density ?: 1f
            registerHost(key, host, 22f * d, clearBg = true, fixedAlpha = 1f)
        } catch (t: Throwable) {
            Hook.log("$TAG: attachGlobalActions failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun attachRecents(obj: Any?) {
        if (obj == null) return
        try {
            if (!GlassCfg.readStyle().on) return
            val act = obj as? Activity ?: return
            val host = act.window?.decorView as? ViewGroup ?: return
            val d = act.resources.displayMetrics.density
            val key = "recents@" + System.identityHashCode(obj)
            registerHost(key, host, 24f * d, clearBg = true, fixedAlpha = 1f)
            if (latestBg == null) captureNow("recents")
        } catch (t: Throwable) {
            Hook.log("$TAG: attachRecents failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * Heads-up 通知横幅宿主。玻璃层挂在通知卡片背后（index 0），不拦截触摸；
     * 卡片自身背景保留，玻璃主要负责边缘折射 / 银边 / 高光，避免把通知文字糊掉。
     */
    private fun attachHeadsUp(obj: Any?) {
        if (obj !is ViewGroup) return
        try {
            val style = GlassCfg.readStyle()
            val key = "headsup@" + System.identityHashCode(obj)
            if (!style.on || !style.notifications) {
                removeHost(key, "heads-up-disabled")
                return
            }
            // ★ 2026-12-26：通知栏里几十个 NotificationContentView 会在布局/回收时反复 attach/detach，
            //   每次 attach 都建 GlassView + EGL 线程/表面，16:17 的日志里 8 秒内出现上百次 attach/remove。
            //   只给「真挂到窗口、可见、且有正尺寸」的卡片挂玻璃，并限制并发数量。
            if (!obj.isAttachedToWindow || obj.windowToken == null || !obj.isShown ||
                obj.width <= 0 || obj.height <= 0) {
                if (hosts.containsKey(key)) removeHost(key, "heads-up-hidden")
                return
            }
            val existing = hosts[key]
            if (existing != null && existing.host === obj) {
                applyHostGeometry(existing, GlassCfg.readStyle(), currentScreenW(), currentScreenH())
                return
            }
            if (existing != null) removeHost(key, "heads-up-replace")
            val active = hosts.keys.filter { it.startsWith(HEADS_UP_PREFIX) }.toList()
            if (active.size >= MAX_HEADSUP_HOSTS) {
                // 超出上限时移除最早挂上的那个，为新横幅腾位置
                removeHost(active.first(), "heads-up-limit")
            }
            val d = app?.resources?.displayMetrics?.density ?: 1f
            registerHost(key, obj, 18f * d, clearBg = false, fixedAlpha = 1f)
        } catch (t: Throwable) {
            Hook.log("$TAG: attachHeadsUp failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun attachActivityWindow(obj: Any?, key: String, cornerDp: Float, alpha: Float) {
        if (obj == null) return
        try {
            val style = GlassCfg.readStyle()
            if (!style.on || !style.brightness) {
                removeHost(key, "brightness-disabled")
                return
            }
            val host = when (obj) {
                is Dialog -> obj.window?.decorView as? ViewGroup
                is Activity -> obj.window?.decorView as? ViewGroup
                else -> (Hook.callMethod(obj, "getWindow") as? android.view.Window)?.decorView as? ViewGroup
            } ?: return
            if (key.startsWith("brightness@")) {
                attachModernBrightness(obj, key, host)
                return
            }
            val d = app?.resources?.displayMetrics?.density ?: 1f
            registerHost(key, host, cornerDp * d, clearBg = true, fixedAlpha = alpha)
        } catch (t: Throwable) {
            Hook.log("$TAG: attachWindow($key) failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** 给亮度对话框的 ToggleSeekBar 补一个白色圆形滑块圆点（仅设置 thumb，不改 ROM 的进度条样式）。 */
    private fun installBrightnessThumb(host: ViewGroup) {
        try {
            val seek = findSeekBar(host) ?: return
            if (seek.tag == BRIGHT_THUMB_TAG) return
            val d = app?.resources?.displayMetrics?.density ?: 1f
            val size = (18f * d + 0.5f).toInt()
            val dot = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke((1.5f * d + 0.5f).toInt(), 0x66FFFFFF)
                setSize(size, size)
                // GradientDrawable 只 setSize 不会自动撑开，必须显式给 bounds 才会被 draw 出来
                setBounds(0, 0, size, size)
            }
            seek.thumb = dot
            // 让圆点中心对齐进度位置，同时首尾不被滑槽裁掉
            seek.thumbOffset = size / 2
            seek.tag = BRIGHT_THUMB_TAG
            Hook.log("$TAG: brightness thumb dot installed (${size}px)")
        } catch (t: Throwable) {
            Hook.log("$TAG: installBrightnessThumb failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun findSeekBar(v: View): SeekBar? {
        if (v is SeekBar) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val r = findSeekBar(v.getChildAt(i))
                if (r != null) return r
            }
        }
        return null
    }

    private fun registerHost(key: String, host: ViewGroup, cornerPx: Float, clearBg: Boolean, fixedAlpha: Float, onRemove: (() -> Unit)? = null) {
        val old = hosts[key]
        if (old != null && old.host === host && old.view.parent === host) {
            applyHostGeometry(old, GlassCfg.readStyle(), currentScreenW(), currentScreenH())
            return
        }
        if (old != null) removeHost(key, "replace")
        val a = app ?: return
        if (!GlassCfg.readStyle().on) return
        val view = GlassView(a)
        val origBg = host.background
        try {
            (view.parent as? ViewGroup)?.removeView(view)
        } catch (_: Throwable) {}
        try {
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            host.addView(view, 0, lp)
            view.visibility = View.VISIBLE
        } catch (t: Throwable) {
            Hook.log("$TAG: add glass to $key failed: ${t.javaClass.simpleName}: ${t.message}")
            try { view.releaseView() } catch (_: Throwable) {}
            return
        }
        if (clearBg) {
            try { host.background = null } catch (_: Throwable) {}
        }
        val h = Host(key, host, view, cornerPx, clearBg, fixedAlpha, origBg, onRemove)
        hosts[key] = h
        Hook.log("$TAG: glass attached host=$key ${host.javaClass.simpleName}")
        val bg = latestBg
        if (bg != null && !bg.isRecycled) {
            try {
                val cp = bg.copy(Bitmap.Config.ARGB_8888, false)
                if (cp != null) view.submitBackground(cp)
            } catch (_: Throwable) {}
        } else {
            captureNow("host-$key")
        }
        applyHostGeometry(h, GlassCfg.readStyle(), currentScreenW(), currentScreenH())
    }

    private fun removeHost(key: String, reason: String) {
        removeModernControl(key)
        val h = hosts.remove(key) ?: return
        try {
            h.view.visibility = View.GONE
            (h.view.parent as? ViewGroup)?.removeView(h.view)
        } catch (_: Throwable) {}
        try { h.view.releaseView() } catch (_: Throwable) {}
        if (h.clearBackground) {
            try { h.host.background = h.originalBackground } catch (_: Throwable) {}
        }
        try { h.onRemove?.invoke() } catch (_: Throwable) {}
        Hook.log("$TAG: glass removed host=$key ($reason)")
    }

    private fun removeAllHosts(reason: String) {
        for (k in hosts.keys.toList()) removeHost(k, reason)
        try { latestBg?.let { if (!it.isRecycled) it.recycle() } } catch (_: Throwable) {}
        latestBg = null
        lastCaptureAt = 0L
    }

    // ------------------------------------------------------------------
    // 主线程心跳与几何更新
    // ------------------------------------------------------------------

    private fun startHeartbeat() {
        val h = mainHandler
        h.post(object : Runnable {
            override fun run() {
                try { heartbeat() } catch (t: Throwable) {
                    Hook.log("$TAG: heartbeat: ${t.javaClass.simpleName}: ${t.message}")
                }
                h.postDelayed(this, 900L)
            }
        })
    }

    private fun heartbeat() {
        val a = app ?: return
        val style = GlassCfg.readStyle()
        if (lastOnState != style.on) {
            lastOnState = style.on
            Hook.log("$TAG: toggle on=${style.on}")
        }
        if (!style.on) {
            if (hosts.isNotEmpty() || latestBg != null) removeAllHosts("disabled")
            return
        }
        if (lastRenderStyle != style) {
            val wasConfigured = lastRenderStyle != null
            lastRenderStyle = style
            applyGeometrySafe()
            if (wasConfigured && hosts.isNotEmpty()) captureNow("style-changed")
        }
        if (!hooksInstalled) {
            try { installHooks(a) } catch (_: Throwable) {}
        }
        // 清理已脱离窗口的宿主（例如 QS 被回收、Activity 销毁）
        for (k in hosts.keys.toList()) {
            val h = hosts[k] ?: continue
            if (h.view.parent == null) removeHost(k, "detached")
        }
        if (!style.notifications) removeHost(KEY_STATUSBAR, "notifications-disabled")
        if (!style.notifications) hosts.keys.filter { it.startsWith("headsup@") }.toList()
            .forEach { removeHost(it, "heads-up-disabled") }
        if (!style.qs) hosts.keys.filter { it.startsWith("qs@") }.toList()
            .forEach { removeHost(it, "qs-disabled") }
        if (!style.volume) hosts.keys.filter { it.startsWith("volume@") }.toList()
            .forEach { removeHost(it, "volume-disabled") }
        if (!style.brightness) hosts.keys.filter { it.startsWith("brightness@") }.toList()
            .forEach { removeHost(it, "brightness-disabled") }
        if (style.liquid) {
            if (hosts.containsKey(KEY_STATUSBAR)) removeHost(KEY_STATUSBAR, "liquid-native-bg")
            hosts.keys.filter { it.startsWith("qs@") }.toList().forEach { removeHost(it, "liquid-native-bg") }
        }
        val sb = statusRootRef
        val sbHost = hosts[KEY_STATUSBAR]
        if (glass2On()) {
            // 2.0：不挂整屏根玻璃（否则通知栏背景变成一整块磨砂），保持壁纸/下层画面真实透出
            if (sbHost != null) removeHost(KEY_STATUSBAR, "glass2-transparent")
            if (sb == null || sb.parent == null || sb.width <= 0) postInstallStatusBar("heartbeat-g2")
        } else if (style.notifications && !style.liquid) {
            if (sb == null || sbHost == null || sbHost.view.parent == null) {
                postInstallStatusBar("heartbeat")
            } else if (!sbHost.host.javaClass.simpleName.contains("NotificationPanelView")) {
                // 收起时 StatusBarWindowView 只有 1px/0px；展开后 notification_panel 才有全屏尺寸。
                // 一旦它可用就立刻把玻璃升级挂到全屏面板，避免玻璃层停留在 1px 根布局上不显示。
                val panel = findNotificationPanel(sb)
                if (panel != null && panel !== sbHost.host && panel.width > 0 && panel.height > 0) {
                    postInstallStatusBar("upgrade-panel")
                }
            }
        }
        // 关闭后再打开时，QSContainerImpl 不会重建；主动重新挂上玻璃层并再次透明化 mPaint。
        if (style.qs && !style.liquid && hosts.keys.none { it.startsWith("qs@") }) {
            try { statusRootRef?.let { findQsView(it) }?.let { attachQs(it) } } catch (_: Throwable) {}
        }
        val root = statusRootRef
        if (root != null) {
            if (root.width != lastRootW || root.height != lastRootH || lastRootW <= 0) {
                applyGeometrySafe()
            }
        } else {
            applyGeometrySafe()
        }
        if (lastCaptureAt == 0L && expandedFraction < 0.02f && hosts.isNotEmpty()) {
            captureNow("first")
        } else if (hosts.keys.all { it == KEY_STATUSBAR } && expandedFraction < 0.02f &&
            SystemClock.uptimeMillis() - lastCaptureAt > 4000L && hosts.isNotEmpty()
        ) {
            // 收起状态低频刷新，保证音量/电源菜单/最近任务打开时拿到的是最新画面
            captureNow("refresh")
        }
    }

    private fun postInstallStatusBar(reason: String) {
        try {
            val a = app ?: return
            val style = GlassCfg.readStyle()
            if (!style.on) return
            if (!style.notifications) {
                removeHost(KEY_STATUSBAR, "notifications-disabled")
                return
            }
            if (!hooksInstalled) { try { installHooks(a) } catch (_: Throwable) {} }
            val root = statusRootRef?.takeIf { it.parent != null && it.width > 0 && it.height > 0 }
                ?: SystemUiEnv.statusBarRoot(a)
            if (root == null) {
                if (heartbeatCount % 10 == 0) {
                    Hook.log("$TAG: waiting status bar root ($reason); windows=${SystemUiEnv.dumpWindows(a)}")
                }
                heartbeatCount++
                return
            }
            statusRootRef = root
            val g2 = glass2On()
            val liquid = GlassCfg.readStyle().liquid
            if (liquid) {
                // 液态模式：不再用整屏快照/整屏折射替代原背景。
                // 保留 ROM 原生 ShapeBlurView 背景（只调通透度）与原生磁贴玻璃，不挂任何面板 GlassView。
                hosts[KEY_STATUSBAR]?.let { removeHost(KEY_STATUSBAR, "liquid-native-bg") }
                hosts.keys.filter { it.startsWith("qs@") }.toList().forEach { removeHost(it, "liquid-native-bg") }
                lastRootW = root.width
                lastRootH = root.height
                Hook.log("$TAG: liquid uses native HSC background ($reason)")
                return
            }
            if (g2) {
                hosts[KEY_STATUSBAR]?.let { removeHost(KEY_STATUSBAR, "glass2") }
                try { root.background = null } catch (_: Throwable) {}
                try { clearShadeBackgrounds(root) } catch (_: Throwable) {}
            } else {
                // 2026-12-26：不要把玻璃挂到 StatusBarWindowView（收起时高度只有 1px）；
                // 改挂到全屏 notification_panel，HSC 原生胶囊/磁贴仍绘制在玻璃层之上。
                val panel = findNotificationPanel(root)
                val host = if (panel != null && panel.width > 0 && panel.height > 0) panel else root
                val d = root.resources.displayMetrics.density.coerceAtLeast(1f)
                registerHost(KEY_STATUSBAR, host, 28f * d, clearBg = false, fixedAlpha = -1f)
            }
            lastRootW = root.width
            lastRootH = root.height
            if (lastOnState == true) {
                Hook.log("$TAG: onHook status bar root ready ${root.javaClass.simpleName} ${root.width}x${root.height} ($reason${if (g2) ", glass2" else ""})")
            }
        } catch (t: Throwable) {
            Hook.log("$TAG: postInstallStatusBar($reason): ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun currentScreenW(): Int = currentScreenMetrics().first
    private fun currentScreenH(): Int = currentScreenMetrics().second

    private fun currentScreenMetrics(): Pair<Int, Int> {
        val a = app ?: return Pair(0, 0)
        return try {
            val dm = DisplayMetrics()
            val wm = a.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.defaultDisplay.getRealMetrics(dm)
            Pair(dm.widthPixels, dm.heightPixels)
        } catch (_: Throwable) {
            val dm = a.resources.displayMetrics
            Pair(dm.widthPixels, dm.heightPixels)
        }
    }

    private fun applyGeometrySafe() {
        val style = GlassCfg.readStyle()
        if (!style.on) return
        val (sw, sh) = currentScreenMetrics()
        if (sw <= 0 || sh <= 0) return
        for (h in hosts.values.toList()) {
            try { applyHostGeometry(h, style, sw, sh) } catch (_: Throwable) {}
        }
    }

    private fun applyHostGeometry(h: Host, style: GlassCfg.Style, sw: Int, sh: Int) {
        val host = h.host
        val vw = host.width
        val vh = host.height
        if (vw <= 0 || vh <= 0) return
        val loc = IntArray(2)
        try { host.getLocationOnScreen(loc) } catch (_: Throwable) {}
        val x = loc[0].coerceIn(0, (sw - vw).coerceAtLeast(0))
        val y = loc[1].coerceIn(0, (sh - vh).coerceAtLeast(0))
        val frac = expandedFraction.coerceIn(0f, 1f)
        val cleanLiquid = style.liquid
        val clsName = h.host.javaClass.simpleName
        val panelHost = clsName.contains("NotificationPanelView") || clsName.contains("StatusBarWindowView")
        val hostAlpha = if (glass2On()) 0.60f else if (h.fixedAlpha >= 0f) h.fixedAlpha else (frac / 0.10f).coerceIn(0f, 1f)
        // 液态模式：背景保持原色，只做高斯虚化；不折射、不扭曲、不画假高光弧线。
        val alpha = if (cleanLiquid) {
            if (panelHost) hostAlpha.coerceAtMost(0.94f) else (hostAlpha * 0.88f).coerceAtMost(0.94f)
        } else hostAlpha
        val argb = try { Color.parseColor(style.color) } catch (_: Throwable) { 0x14E8EEFF }
        val tintA = if (cleanLiquid) 0f else {
            (if (style.tintPct > 0) style.tintPct / 100f else Color.alpha(argb) / 255f) *
                    (if (glass2On()) 0.55f else 1f)
        }
        val corner = if (cleanLiquid && panelHost) 0f else h.cornerPx
        h.view.updateParams(
            GlassView.Params(
                viewW = vw,
                viewH = vh,
                bgOffsetX = x.toFloat() / sw,
                bgOffsetY = y.toFloat() / sh,
                bgScaleX = vw.toFloat() / sw,
                bgScaleY = vh.toFloat() / sh,
                cornerPx = corner,
                edgePx = 0f,
                alpha = alpha,
                refract = 0f,
                liquid = 0f,
                highlight = 0f,
                topSpec = 0f,
                frosted = true,
                tintR = Color.red(argb) / 255f,
                tintG = Color.green(argb) / 255f,
                tintB = Color.blue(argb) / 255f,
                tintA = tintA
            )
        )
    }

    private fun onFraction(fracIn: Float) {
        val frac = fracIn.coerceIn(0f, 1f)
        val old = expandedFraction
        expandedFraction = frac
        if (frac != lastFraction) {
            lastFraction = frac
            val style = GlassCfg.readStyle()
            if (!style.on) return
            if (hosts[KEY_STATUSBAR] == null) {
                postInstallStatusBar("fraction")
            } else if (frac > 0.02f) {
                val h = hosts[KEY_STATUSBAR]
                if (h != null && !h.host.javaClass.simpleName.contains("NotificationPanelView")) {
                    postInstallStatusBar("fraction-upgrade")
                }
            }
            applyGeometrySafe()
        }
        if (frac <= 0.01f && old > 0.01f) {
            scheduleCollapsedCapture("collapsed")
        } else if (frac < 0.01f && old <= 0.01f && old >= 0f && lastCaptureAt == 0L) {
            captureNow("fraction-zero")
        }
    }

    private fun scheduleCollapsedCapture(reason: String) {
        val now = SystemClock.uptimeMillis()
        if (now - lastCollapseCaptureAt < 1400L) return
        lastCollapseCaptureAt = now
        mainHandler.postDelayed({
            try {
                if (expandedFraction <= 0.02f && GlassCfg.readStyle().on) captureNow(reason)
            } catch (_: Throwable) {}
        }, 320L)
    }

    private fun onExpandingStarted() {
        val style = GlassCfg.readStyle()
        if (!style.on) return
        if (hosts[KEY_STATUSBAR] == null) postInstallStatusBar("expand")
        mainHandler.postDelayed({ try { postInstallStatusBar("expand+140") } catch (_: Throwable) {} }, 140L)
        mainHandler.postDelayed({ try { postInstallStatusBar("expand+360") } catch (_: Throwable) {} }, 360L)
        val now = SystemClock.uptimeMillis()
        if (now - lastCaptureAt > 600L) captureNow("expandingStarted")
    }

    private fun installReceiver(a: Application) {
        if (receiverRegistered) return
        try {
            val r = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    try {
                        val action = intent?.action ?: return
                        if (action == Intent.ACTION_SCREEN_ON || action == Intent.ACTION_USER_PRESENT) {
                            if (expandedFraction < 0.02f) {
                                mainHandler.postDelayed({
                                    try {
                                        if (expandedFraction < 0.02f && GlassCfg.readStyle().on) captureNow("screenOn")
                                    } catch (_: Throwable) {}
                                }, 450L)
                            }
                        }
                    } catch (_: Throwable) {}
                }
            }
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            a.registerReceiver(r, f)
            receiverRegistered = true
        } catch (t: Throwable) {
            Hook.log("$TAG: registerReceiver failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    // ------------------------------------------------------------------
    // 截图 → 遮状态栏 → 下采样 → 两遍 box blur → 分发给全部宿主
    // ------------------------------------------------------------------

    private fun startCaptureThread() {
        if (captureHandler != null) return
        try {
            val t = HandlerThread("MIMULiquidGlassCap", -4)
            t.start()
            captureThread = t
            captureHandler = Handler(t.looper)
        } catch (t: Throwable) {
            Hook.log("$TAG: capture thread failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun captureNow(reason: String) {
        val style = GlassCfg.readStyle()
        if (!style.on) return
        val a = app ?: return
        if (captureHandler == null) startCaptureThread()
        val h = captureHandler ?: return
        if (!captureBusy.compareAndSet(false, true)) {
            pendingCapture = true
            return
        }
        h.post {
            var bmp: Bitmap? = null
            try {
                bmp = captureAndBlur(a, style)
                if (bmp != null) {
                    val captured = bmp
                    bmp = null
                    lastCaptureAt = SystemClock.uptimeMillis()
                    captureFailLogged = false
                    val delivered = captured
                    mainHandler.post {
                        try {
                            if (!GlassCfg.readStyle().on) {
                                if (!delivered.isRecycled) delivered.recycle()
                                return@post
                            }
                            val old = latestBg
                            latestBg = delivered
                            if (old != null && old !== delivered && !old.isRecycled) old.recycle()
                            for (host in hosts.values.toList()) {
                                if (host.view.parent == null) continue
                                try {
                                    val cp = delivered.copy(Bitmap.Config.ARGB_8888, false)
                                    if (cp != null) host.view.submitBackground(cp)
                                } catch (_: Throwable) {}
                            }
                        } catch (_: Throwable) {}
                    }
                } else if (!captureFailLogged) {
                    captureFailLogged = true
                    Hook.log("$TAG: screenshot unavailable ($reason); keeping previous frame")
                }
            } catch (t: Throwable) {
                Hook.log("$TAG: capture($reason) failed: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                if (bmp != null && !bmp.isRecycled) bmp.recycle()
                captureBusy.set(false)
                if (pendingCapture) {
                    pendingCapture = false
                    captureNow("pending")
                }
            }
        }
    }

    private fun captureAndBlur(a: Application, style: GlassCfg.Style): Bitmap? {
        val (sw, sh) = currentScreenMetrics()
        if (sw <= 0 || sh <= 0) return null
        val raw = try {
            val wm = a.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            GlassSceneCapture.capture(sw, sh, wm.defaultDisplay.rotation)
        } catch (t: Throwable) {
            if (!captureFailLogged) {
                captureFailLogged = true
                Hook.log("$TAG: underlay capture failed: ${t.javaClass.simpleName}: ${t.message}")
            }
            return null
        }
        var work: Bitmap = raw
        try {
            if (work.isMutable && sw >= 4) {
                val top = statusBarHeightPx(a).coerceIn(0, (sh / 4).coerceAtLeast(1))
                if (top > 0 && top + 2 < sh) {
                    try {
                        val row = IntArray(sw)
                        work.getPixels(row, 0, sw, 0, top + 1, sw, 1)
                        for (y in 0 until top) work.setPixels(row, 0, sw, 0, y, sw, 1)
                    } catch (_: Throwable) {}
                }
            }
            // Refractive glass must keep source detail. Frosted mode keeps its configurable downscale.
            val pct = style.downscalePct.coerceIn(25, 100)
            if (pct < 100) {
                val dw = (sw * pct / 100).coerceAtLeast(1)
                val dh = (sh * pct / 100).coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(work, dw, dh, true)
                if (scaled !== work) {
                    if (work !== raw && !work.isRecycled) work.recycle()
                    work = scaled
                }
            }
            if (work.config != Bitmap.Config.ARGB_8888) {
                val conv = work.copy(Bitmap.Config.ARGB_8888, true)
                if (conv != null) {
                    if (work !== raw && !work.isRecycled) work.recycle()
                    work = conv
                }
            }
            if (!work.isMutable) {
                val mutable = work.copy(Bitmap.Config.ARGB_8888, true)
                if (mutable != null) {
                    if (work !== raw && !work.isRecycled) work.recycle()
                    work = mutable
                }
            }
            // Liquid keeps a restrained 1–3px underlay blur; the GLES shader adds
            // clear refraction and specular edges over that softened scene.
            // 液态模式同样读用户配置的模糊半径（应用内「通知模糊」滑杆 0–100% 映射到 0–25px），
            // 只是默认 preset 给的 1–2px，观感仍是“轻柔模糊”。
            val r = if (style.liquid) style.blur.coerceIn(0, 25)
                    else if (glass2On()) (style.blur * 2 + 3).coerceIn(0, 25)
                    else style.blur.coerceIn(0, 25)
            if (r > 0) GlassBlur.blur(work, r)
            if (work === raw) {
                work = work.copy(Bitmap.Config.ARGB_8888, false) ?: work
            }
            return work
        } catch (t: Throwable) {
            if (work !== raw && !work.isRecycled) work.recycle()
            throw t
        } finally {
            if (raw !== work && !raw.isRecycled) raw.recycle()
        }
    }

    private fun statusBarHeightPx(a: Application): Int {
        return try {
            val id = a.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) a.resources.getDimensionPixelSize(id) else (24 * a.resources.displayMetrics.density).toInt()
        } catch (_: Throwable) {
            (24 * a.resources.displayMetrics.density).toInt()
        }
    }
}
