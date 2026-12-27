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
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ScaleDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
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
import java.util.WeakHashMap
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
    // 液态模式：每个 QS 磁贴内部使用的高斯模糊底图（比全局底图额外再模糊一次），
    // 以及挂在 HscStatusBarView index=0 的逐磁贴玻璃胶囊层。
    private var latestTilesBg: Bitmap? = null
    private var lastLiveDbgAt = 0L
    private val tileCaptureBusy = AtomicBoolean(false)
    private var liveTilesActive = false
    private var tilesOverlay: QyinGlassOverlay? = null
    private var tilesOverlayRoot: ViewGroup? = null
    /** 通知栏（HscNotificationView）的实时折射 + 虚化层；与 QS 层共用同一张 latestTilesBg。 */
    private var notifOverlay: QyinGlassOverlay? = null
    private var notifOverlayRoot: ViewGroup? = null
    /**
     * 顶部状态栏专用玻璃层（2026-12-27）：挂在 qs_header_group / qs_header_group_notification 内部。
     * 主磁贴层在 HscStatusBarView 的 index=0，会被底部 ShapeBlurView（0..63dp）盖住；
     * 状态栏胶囊必须单独挂在头部容器里，位于原生模糊之上、图标/文字之下。
     */
    private var qsHeaderOverlay: QyinGlassOverlay? = null
    private var qsHeaderOverlayRoot: ViewGroup? = null
    private var notifHeaderOverlay: QyinGlassOverlay? = null
    private var notifHeaderOverlayRoot: ViewGroup? = null
    /** 液态模式下记录每个磁贴最近一次原生背景色（用于判定激活态并自绘对应色玻璃）。 */
    private val liquidTileColor = WeakHashMap<View, Int>()
    @Volatile private var lastFractionChangedAt = 0L
    private val liveMainPending = AtomicBoolean(false)
    private var qsTileHooked = false
    private var lastTilesWarnAt = 0L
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
    private var liquidSuppressHooked = false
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

        // 10) 液态模式（2026-12-27 重写）：隐藏 HSC 原生玻璃填充与渐变描边。
        // 旧版保留原生描边导致磁贴 / 通知 / 顶栏边缘始终残留一圈亮边；现在原边界由
        // QyinGlassOverlay 的完整玻璃表面接管，磁贴/通知只保留图标和文字。
        try {
            installLiquidNativeSuppression(cl)
        } catch (t: Throwable) {
            Hook.log("$TAG: liquid native suppression failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        // 11) 通知栏背景彻底透明（跳过 ROM 的 ShapeBlurView / 遮罩绘制）
        try {
            installShadeTransparencyHooks(cl)
        } catch (t: Throwable) {
            Hook.log("$TAG: shade transparency hook failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        // 12) 液态模式：保留原生 ShapeBlurView/Scrim，不再跳过任何原生背景绘制；
        //     只有磁贴的实心激活背景在下方 13) 中摘掉，露出我们补在每个胶囊内部的模糊玻璃。
        try {
            installGlassTransparencyHooks(cl)
        } catch (t: Throwable) {
            Hook.log("$TAG: glass transparency hook failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        // 13) 液态模式逐磁贴玻璃：hook HscBaseQsTitleView 的状态背景并保留激活态布尔值
        try {
            installQsTileLiquidHooks(cl)
        } catch (t: Throwable) {
            Hook.log("$TAG: qs tile liquid hook failed: ${t.javaClass.simpleName}: ${t.message}")
        }

        if (primaryOk) hooksInstalled = true
    }

    /** 液态模式：HSC 磁贴状态刷新后立刻重扫目标（背景色/开关状态由 QyinGlassOverlay 统一读取并重绘）。 */
    private fun installQsTileLiquidHooks(cl: ClassLoader) {
        if (qsTileHooked) return
        qsTileHooked = true
        val cls = try { Hook.findClass("com.android.systemui.hsc.views.qs.HscBaseQsTitleView", cl) } catch (_: Throwable) { null }
        if (cls == null) {
            Hook.log("$TAG: HscBaseQsTitleView not found for liquid refresh observer")
            return
        }
        val syncState = object : MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    val st = GlassCfg.readStyle()
                    if (st.on && st.liquid) invalidateLiquidOverlays()
                } catch (_: Throwable) {}
            }
        }
        try { Hook.hookAllMethods(cls, "updateStatus", syncState) } catch (_: Throwable) {}
        try { Hook.hookAllMethods(cls, "updateBindStatus", syncState) } catch (_: Throwable) {}
        Hook.log("$TAG: QS tile liquid refresh observer installed")
    }

    /** 非液态的旧玻璃模式：把 HSC 原生白色玻璃底压低；液态模式已改由 QyinGlassOverlay 整层接管，不在此处理。 */
    private fun installGlassTransparencyHooks(cl: ClassLoader) {
        if (glassTranspHooked) return
        glassTranspHooked = true
        val savedPaint = ThreadLocal<Paint?>()
        val savedColor = ThreadLocal<Int?>()
        val clearFill = object : MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val st = GlassCfg.readStyle()
                    if (!st.on || st.liquid) return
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

/**
     * 液态模式（2026-12-27 重写）：跳过 HSC 原生玻璃底和渐变描边。
     * 原生描边是系统自带的 1~1.2dp 亮边，正是磁贴 / 通知边缘那一圈亮边的来源；
     * 跳过它们后，整个玻璃表面完全由 QyinGlassOverlay 用 Qyin GlassLens 无描边绘制。
     */
    private fun installLiquidNativeSuppression(cl: ClassLoader) {
        if (liquidSuppressHooked) return
        liquidSuppressHooked = true
        val skipNative = object : MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val st = GlassCfg.readStyle()
                    if (st.on && st.liquid) param.result = null
                } catch (_: Throwable) {}
            }
        }
        var hooked = 0
        val plainClasses = arrayOf(
            "com.android.systemui.hsc.views.AdvancedGlassLinearLayout" to
                    arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.AdvancedGlassLinearLayoutNot" to
                    arrayOf(
                        "drawGlassBackground", "drawAdvancedGradientBorder",
                        // 2026-12-27：圆角与直线连接处的 4 个 coverPaint 小圆点也是旧假液态玻璃的高光残留
                        "drawCoverPoints", "drawSimpleCoverPoints"
                    ),
            "com.android.systemui.hsc.views.AdvancedGlassTextView" to
                    arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.AdvancedGlassButton" to
                    arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.qs.HscBaseQsTitleView" to
                    arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.qs.QsNetDataView" to
                    arrayOf("drawGlassBackground", "drawAdvancedGradientBorder"),
            "com.android.systemui.hsc.views.GlassLinearLayout" to
                    arrayOf("drawGradientBorder")
        )
        for ((name, methods) in plainClasses) {
            val cls = try { Hook.findClass(name, cl) } catch (_: Throwable) { null } ?: continue
            for (m in methods) {
                try {
                    Hook.hookAllMethods(cls, m, skipNative)
                    hooked++
                } catch (_: Throwable) {}
            }
        }
        // AdvancedGlassImageView 的 drawGlassBackground 还可能绘制激活态的彩色圆底（蓝/橙/绿），
        // 只跳过透明或白色半透明玻璃底；彩色激活态保留。描边和高光则一律跳过。
        try {
            val imgCls = Hook.findClass("com.android.systemui.hsc.views.AdvancedGlassImageView", cl)
            Hook.hookAllMethods(imgCls, "drawAdvancedGradientBorder", skipNative)
            Hook.hookAllMethods(imgCls, "drawGlassHighlights", skipNative)
            Hook.hookAllMethods(imgCls, "drawGlassBackground", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val st = GlassCfg.readStyle()
                        if (!st.on || !st.liquid) return
                        val v = param.thisObject as? View ?: return
                        val paint = Hook.getObjectField(v, "backgroundPaint") as? Paint ?: return
                        val c = paint.color
                        val a = Color.alpha(c)
                        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                        if (a <= 0 || (a <= 0xE0 && r >= 0xE0 && g >= 0xE0 && b >= 0xE0)) param.result = null
                    } catch (_: Throwable) {}
                }
            })
            hooked += 3
        } catch (_: Throwable) {}
        Hook.log("$TAG: liquid native rim suppression installed ($hooked methods)")
    }

    /** 读取原生背景 Drawable 的填充色（兼容 shape / color / layer / state list / wrapper）。 */
    private fun drawableFillColor(drawable: Drawable?): Int? {
        var cur: Drawable? = drawable
        var depth = 0
        while (cur != null && depth < 8) {
            when (cur) {
                is ColorDrawable -> return cur.color
                is GradientDrawable -> {
                    val cs = cur.color
                    if (cs != null) return cs.defaultColor
                    return null
                }
                is LayerDrawable -> {
                    for (i in 0 until cur.numberOfLayers) {
                        val c = try { drawableFillColor(cur.getDrawable(i)) } catch (_: Throwable) { null }
                        if (c != null) return c
                    }
                    return null
                }
                is StateListDrawable -> {
                    cur = try { cur.current } catch (_: Throwable) { null }
                    depth++
                }
                is DrawableWrapper -> { cur = cur.drawable; depth++ }
                is InsetDrawable -> { cur = cur.drawable; depth++ }
                is ScaleDrawable -> { cur = cur.drawable; depth++ }
                else -> return null
            }
        }
        return null
    }

    /** 读取并摘除视图原生背景，返回它原本的填充色（用于判断磁贴激活态）。 */
    private fun stripNativeBackground(v: View): Int? {
        val color = try { drawableFillColor(v.background) } catch (_: Throwable) { null }
        try {
            if (v.background != null) v.background = null
        } catch (_: Throwable) {}
        return color
    }

    /** 磁贴激活态判定：不透明且高饱和（原生蓝/绿/橙激活色）；半透明白/黑底都算关闭态。 */
    private fun isActiveTileColor(color: Int?): Boolean {
        if (color == null) return false
        if (Color.alpha(color) < 140) return false
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        return (mx - mn) >= 48 && mx >= 130
    }

    /** 在指定色上设置新 alpha（保留原 RGB）。 */
    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    /** 在当前控件树中找磁贴真正可见的内层圆角内容（content_view / netdata_view）。 */
    private fun findVisualTile(group: View): View? {
        var best: View? = null
        var bestArea = 0
        fun walk(v: View, depth: Int) {
            if (depth > 5) return
            if (v === tilesOverlay || v === notifOverlay) return
            val id = idEntry(v)
            if (id == "content_view" || id == "netdata_view") {
                val area = v.width * v.height
                if (v.isShown && v.width > 0 && v.height > 0 && area > bestArea) {
                    bestArea = area
                    best = v
                }
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    try { walk(v.getChildAt(i), depth + 1) } catch (_: Throwable) {}
                }
            }
        }
        try { walk(group, 0) } catch (_: Throwable) {}
        return best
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
                    // 液态模式：保留 ROM 原生 ShapeBlurView 的原始绘制（原背景）
                    if (!st.on || st.liquid) return
                    param.result = null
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

    /** 找到承载控制中心/通知栏的 HscStatusBarView（全屏 FrameLayout）。 */
    private fun findHscStatusBar(v: View): ViewGroup? {
        // 优先按资源 id 找 qs_recy（HscStatusBarView 的直接子视图）再取父容器，
        // 不依赖类名/窗口层级，兼容 ROM 把 hsc_status_bar 放在独立窗口的情况。
        val a = app
        if (a != null) {
            try {
                val qsId = a.resources.getIdentifier("qs_recy", "id", "com.android.systemui")
                if (qsId != 0) {
                    val direct = v.findViewById<View>(qsId)
                    if (direct != null && direct.parent is ViewGroup) return direct.parent as ViewGroup
                    for (r in windowRoots()) {
                        val q = r.findViewById<View>(qsId)
                        if (q != null && q.parent is ViewGroup) return q.parent as ViewGroup
                    }
                }
                val hid = a.resources.getIdentifier("hsc_status_bar", "id", "com.android.systemui")
                if (hid != 0) {
                    val h = v.findViewById<View>(hid)
                    if (h is ViewGroup) return h
                    for (r in windowRoots()) {
                        val hh = r.findViewById<View>(hid)
                        if (hh is ViewGroup) return hh
                    }
                }
            } catch (_: Throwable) {}
        }
        if (v is ViewGroup && v.javaClass.simpleName == "HscStatusBarView") return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val r = findHscStatusBar(v.getChildAt(i))
                if (r != null) return r
            }
        }
        return null
    }

    private fun windowRoots(): List<View> {
        return try {
            val clz = Class.forName("android.view.WindowManagerGlobal")
            val inst = clz.getMethod("getInstance").invoke(null)
            val f = clz.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (f.get(inst) as? List<Any>)?.filterIsInstance<View>() ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * 液态模式：把重写后的 QyinGlassOverlay 挂到 HscStatusBarView 的 index=0。
     * 它在原生背景之上、磁贴图标之下；本层直接画完整玻璃，原生磁贴只保留图标/文字。
     */
    private fun attachTilesOverlay(root: View) {
        val a = app ?: return
        val st = GlassCfg.readStyle()
        if (!st.on || !st.liquid) {
            detachTilesOverlay(recycleBg = true)
            return
        }
        val container = findHscStatusBar(root)
        if (container == null) {
            val now = SystemClock.uptimeMillis()
            if (now - lastTilesWarnAt > 5000L) {
                lastTilesWarnAt = now
                Hook.log("$TAG: HscStatusBarView not found root=${root.javaClass.name} ${root.width}x${root.height} roots=${windowRoots().size}")
            }
            return
        }
        val existing = tilesOverlay
        if (existing == null || existing.parent !== container || tilesOverlayRoot !== container) {
            detachTilesOverlay(recycleBg = false)
            try {
                val v = QyinGlassOverlay(a, container) { c -> collectSurfaceTargets(c) }
                val lp = if (container is FrameLayout) {
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                } else {
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                container.addView(v, 0, lp)
                tilesOverlay = v
                tilesOverlayRoot = container
                val bg = latestTilesBg
                if (bg != null && !bg.isRecycled) v.submitBackground(bg)
                Hook.log("$TAG: tiles overlay attached to ${container.javaClass.simpleName} (${container.width}x${container.height})")
                try { ensureLiveTiles() } catch (_: Throwable) {}
            } catch (t: Throwable) {
                Hook.log("$TAG: attachTilesOverlay failed: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        ensureQsHeaderOverlay(container)
    }

    private fun detachTilesOverlay(recycleBg: Boolean) {
        liveTilesActive = false
        val v = tilesOverlay
        tilesOverlay = null
        tilesOverlayRoot = null
        if (v != null) {
            try { v.release() } catch (_: Throwable) {}
            try { (v.parent as? ViewGroup)?.removeView(v) } catch (_: Throwable) {}
        }
        val nv = notifOverlay
        notifOverlay = null
        notifOverlayRoot = null
        if (nv != null) {
            try { nv.release() } catch (_: Throwable) {}
            try { (nv.parent as? ViewGroup)?.removeView(nv) } catch (_: Throwable) {}
        }
        detachQsHeaderOverlay()
        detachNotifHeaderOverlay()
        if (recycleBg) {
            try { latestTilesBg?.let { if (!it.isRecycled) it.recycle() } } catch (_: Throwable) {}
            latestTilesBg = null
        }
    }

    private fun invalidateLiquidOverlays() {
        try { tilesOverlay?.refreshTargets() } catch (_: Throwable) {}
        try { notifOverlay?.refreshTargets() } catch (_: Throwable) {}
        try { qsHeaderOverlay?.refreshTargets() } catch (_: Throwable) {}
        try { notifHeaderOverlay?.refreshTargets() } catch (_: Throwable) {}
    }

    private fun findSystemUiViewById(root: View, name: String): View? {
        return try {
            val a = app ?: return null
            val id = a.resources.getIdentifier(name, "id", "com.android.systemui")
            if (id != 0) root.findViewById(id) else null
        } catch (_: Throwable) { null }
    }

    /** 头部专用玻璃层：挂在 qs_header_group / qs_header_group_notification 内部（原生模糊之上、文字之下）。 */
    private fun attachHeaderOverlay(parent: ViewGroup): QyinGlassOverlay? {
        val a = app ?: return null
        return try {
            val v = QyinGlassOverlay(a, parent, true) { c -> collectHeaderTargets(c) }
            val lp = if (parent is FrameLayout) {
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            } else {
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            parent.addView(v, 0, lp)
            val bg = latestTilesBg
            if (bg != null && !bg.isRecycled) v.submitBackground(bg)
            Hook.log("$TAG: header overlay attached to ${parent.javaClass.simpleName} (${parent.width}x${parent.height})")
            v
        } catch (t: Throwable) {
            Hook.log("$TAG: attachHeaderOverlay failed: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    private fun ensureQsHeaderOverlay(container: View) {
        val st = GlassCfg.readStyle()
        if (!st.on || !st.liquid) return
        val group = findSystemUiViewById(container, "qs_header_group") as? ViewGroup ?: return
        val existing = qsHeaderOverlay
        if (existing != null && existing.parent === group && qsHeaderOverlayRoot === group) return
        detachQsHeaderOverlay()
        val v = attachHeaderOverlay(group)
        qsHeaderOverlay = v
        qsHeaderOverlayRoot = if (v != null) group else null
    }

    private fun detachQsHeaderOverlay() {
        val v = qsHeaderOverlay
        qsHeaderOverlay = null
        qsHeaderOverlayRoot = null
        if (v != null) {
            try { v.release() } catch (_: Throwable) {}
            try { (v.parent as? ViewGroup)?.removeView(v) } catch (_: Throwable) {}
        }
    }

    private fun ensureNotifHeaderOverlay(container: View) {
        val st = GlassCfg.readStyle()
        if (!st.on || !st.liquid || !st.notifications) return
        val group = findSystemUiViewById(container, "qs_header_group_notification") as? ViewGroup ?: return
        val existing = notifHeaderOverlay
        if (existing != null && existing.parent === group && notifHeaderOverlayRoot === group) return
        detachNotifHeaderOverlay()
        val v = attachHeaderOverlay(group)
        notifHeaderOverlay = v
        notifHeaderOverlayRoot = if (v != null) group else null
    }

    private fun detachNotifHeaderOverlay() {
        val v = notifHeaderOverlay
        notifHeaderOverlay = null
        notifHeaderOverlayRoot = null
        if (v != null) {
            try { v.release() } catch (_: Throwable) {}
            try { (v.parent as? ViewGroup)?.removeView(v) } catch (_: Throwable) {}
        }
    }

    private fun idEntry(v: View): String = try {
        if (v.id != 0) v.resources.getResourceEntryName(v.id) else ""
    } catch (_: Throwable) { "" }

    private fun isQsScopedView(v: View): Boolean {
        var p: View? = v
        var depth = 0
        while (p != null && depth < 8) {
            val n = p.javaClass.name
            if (n.contains(".views.qs.") || p.javaClass.simpleName == "HscBaseQsTitleView") return true
            if (idEntry(p) == "hsc_notification") return false
            val parent = p.parent
            p = parent as? View
            depth++
        }
        return false
    }

/**
     * 2026-12-27 重写：收集当前可见的精确玻璃目标，并同步摘掉它们的原生玻璃底/亮边。
     * · 磁贴：取 main_group 内真正可见的 content_view / netdata_view 边界（不再用带 10px 留白的外层），
     *   读取原生背景色判断开关状态，然后移除原生 drawable，由青音玻璃整块自绘；
     * · 顶栏胶囊：qs_header；通知卡片：AdvancedGlassLinearLayoutNot (notification_group)；
     *   全部清除按钮：clear_all；编辑页按钮：edit_or_complete。
     */
    private fun collectSurfaceTargets(container: View): List<QyinGlassOverlay.Target> {
        val st = GlassCfg.readStyle()
        if (!st.on || !st.liquid || container.width <= 0 || container.height <= 0) return emptyList()
        val rootLoc = IntArray(2)
        val vLoc = IntArray(2)
        container.getLocationOnScreen(rootLoc)
        val isNotif = container.javaClass.simpleName.contains("HscNotification", ignoreCase = true) ||
            idEntry(container) == "hsc_notification"
        if (!isNotif && expandedFraction <= 0.02f) return emptyList()
        val density = container.resources.displayMetrics.density.coerceAtLeast(1f)
        val out = ArrayList<QyinGlassOverlay.Target>(12)
        val seen = HashSet<Long>(16)
        // 与官网青音演示台一致：不加厚暗色覆盖，让 80% 磨砂 + 软反射的彩色玻璃透出来；
        // 仅留极轻的深色底保证白色图标可读。
        val idleTint = 0x120A0F15
        val cardTint = 0x1A0A0F15
        val fallbackActive = Color.rgb(31, 159, 252)

        fun addBounds(l0: Float, t0: Float, r0: Float, b0: Float, radiusPx: Float, tint: Int) {
            var l = l0
            var t = t0
            var r = r0
            var b = b0
            if (l < 0f) l = 0f
            if (t < 0f) t = 0f
            if (r > container.width) r = container.width.toFloat()
            if (b > container.height) b = container.height.toFloat()
            val w = r - l
            val h = b - t
            if (w < 20 * density || h < 14 * density) return
            if (r <= 0f || b <= 0f || l >= container.width || t >= container.height) return
            val pq = ((l / 3f).toInt().toLong() shl 42) xor
                    ((t / 3f).toInt().toLong() shl 28) xor
                    ((r / 3f).toInt().toLong() shl 14) xor
                    (b / 3f).toInt().toLong()
            if (!seen.add(pq)) return
            val rad = minOf(radiusPx, minOf(w, h) * 0.5f).coerceAtLeast(0f)
            out.add(QyinGlassOverlay.Target(l, t, r, b, rad, tint))
        }

        fun add(v: View, radiusPx: Float, tint: Int) {
            if (v === container || v === tilesOverlay || v === notifOverlay) return
            if (!v.isShown || v.width <= 0 || v.height <= 0 || v.alpha < 0.08f) return
            v.getLocationOnScreen(vLoc)
            val l = (vLoc[0] - rootLoc[0]).toFloat()
            val t = (vLoc[1] - rootLoc[1]).toFloat()
            addBounds(l, t, l + v.width, t + v.height, radiusPx, tint)
        }

        fun registerTileVisual(visual: View): Int {
            val nativeColor = stripNativeBackground(visual)
            if (nativeColor != null) liquidTileColor[visual] = nativeColor
            val known = liquidTileColor[visual]
            return if (isActiveTileColor(known)) {
                // 33% 原生主题色叠在玻璃上：开启态一眼可辨，同时保留官网演示台那种通透感。
                withAlpha(known ?: fallbackActive, 0x54)
            } else idleTint
        }

        fun registerGroup(group: ViewGroup) {
            val visual = findVisualTile(group) ?: group
            val tint = registerTileVisual(visual)
            // 清掉磁贴外层容器上可能存在的原生背景/光晕，避免真实可视区外再出现一圈。
            if (group !== visual) stripNativeBackground(group)
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is ViewGroup && idEntry(child) == "main_content") stripNativeBackground(child)
            }
            add(visual, visual.height / 2f, tint)
        }

        val matrixItems = hashSetOf(
            "air", "netdata", "wifi", "bluetooth",
            "paddinglr", "battery", "hotspot", "location",
            "brightness", "volume"
        )

        fun scan(v: View, depth: Int) {
            if (depth > 14) return
            if (v !== container) {
                if (v === tilesOverlay || v === notifOverlay) return
                val id = idEntry(v)
                if (isNotif) {
                    val clsName = v.javaClass.name
                    val parentId = (v.parent as? View)?.let { idEntry(it) } ?: ""
                    val isCard = clsName.contains("AdvancedGlassLinearLayoutNot") ||
                        (id == "notification_group" && parentId == "natification_base_view")
                    if (isCard) {
                        stripNativeBackground(v)
                        // 视频同款大圆角通知卡片（约 24dp），比控制中心的胶囊更圆润。
                        add(v, 24f * density, cardTint)
                        return
                    }
                    if (id == "clear_all") {
                        stripNativeBackground(v)
                        add(v, v.height / 2f, idleTint)
                        return
                    }
                } else {
                    if (id == "main_group" && v is ViewGroup) {
                        registerGroup(v)
                        return
                    }
                    if (id == "qs_header") {
                        // 只摘掉原生假玻璃底；真正的青音玻璃胶囊由挂在 qs_header_group 内的
                        // 头部专用玻璃层绘制（主磁贴层在 ShapeBlurView 下面，会被顶部模糊盖住）。
                        stripNativeBackground(v)
                        val p = v.parent as? View
                        if (p != null && idEntry(p) == "qs_header_group") stripNativeBackground(p)
                        return
                    }
                    if (id == "edit_or_complete") {
                        stripNativeBackground(v)
                        add(v, v.height / 2f, idleTint)
                        return
                    }
                    if (id == "music_group") {
                        stripNativeBackground(v)
                        add(v, 22f * density, cardTint)
                        return
                    }
                    if (matrixItems.contains(id)) {
                        val visual = (v as? ViewGroup)?.let { findVisualTile(it) } ?: v
                        add(visual, minOf(visual.width, visual.height) * 0.5f, registerTileVisual(visual))
                        return
                    }
                    if (isQsTile(v)) {
                        add(v, v.height / 2f, registerTileVisual(v))
                        return
                    }
                }
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    try { scan(v.getChildAt(i), depth + 1) } catch (_: Throwable) {}
                }
            }
        }
        try { scan(container, 0) } catch (_: Throwable) {}
        return out
    }

    /**
     * 顶部状态栏专用目标（2026-12-27 强化）：
     * · 控制中心：qs_header 一整颗青音玻璃胶囊，包住全部状态图标；
     * · 通知栏：qs_header_notification 内的时间与电量各一颗玻璃胶囊。
     * 坐标相对头部容器；背景帧按整屏坐标绘制，因此胶囊里折射的就是它正下方的画面。
     */
    private fun collectHeaderTargets(container: View): List<QyinGlassOverlay.Target> {
        val st = GlassCfg.readStyle()
        if (!st.on || !st.liquid || container.width <= 0 || container.height <= 0) return emptyList()
        if (!container.isShown) return emptyList()
        val density = container.resources.displayMetrics.density.coerceAtLeast(1f)
        val rootLoc = IntArray(2)
        val loc = IntArray(2)
        container.getLocationOnScreen(rootLoc)
        val out = ArrayList<QyinGlassOverlay.Target>(3)
        val tint = 0x1A0A0F15
        var found = false

        fun addBounds(l0: Float, t0: Float, r0: Float, b0: Float, radiusPx: Float) {
            val l = l0.coerceAtLeast(0f)
            val t = t0.coerceAtLeast(0f)
            val r = r0.coerceAtMost(container.width.toFloat())
            val b = b0.coerceAtMost(container.height.toFloat())
            val w = r - l
            val h = b - t
            if (w < 20f * density || h < 14f * density) return
            val rad = radiusPx.coerceIn(0f, minOf(w, h) * 0.5f)
            if (out.none { kotlin.math.abs(it.l - l) < 2f && kotlin.math.abs(it.t - t) < 2f }) {
                out.add(QyinGlassOverlay.Target(l, t, r, b, rad, tint))
            }
        }

        fun scan(v: View, depth: Int) {
            if (depth > 8 || found) return
            val id = if (v !== container) idEntry(v) else ""
            val shown = v === container || v.isShown
            if (shown && id == "qs_header") {
                v.getLocationOnScreen(loc)
                val l = (loc[0] - rootLoc[0]).toFloat()
                val t = (loc[1] - rootLoc[1]).toFloat()
                if (v.width > 0 && v.height > 0) {
                    addBounds(l, t, l + v.width, t + v.height, v.height * 0.5f)
                    found = true
                }
                return
            }
            if (shown && id == "qs_header_notification" && v is ViewGroup) {
                val pillH = 38f * density
                var any = false
                for (i in 0 until v.childCount) {
                    val c = v.getChildAt(i) ?: continue
                    if (!c.isShown || c.width <= 0 || c.height <= 0) continue
                    val isClock = c.javaClass.simpleName.contains("TextClock", ignoreCase = true)
                    val isBattery = idEntry(c) == "ios_battery"
                    if (!isClock && !isBattery) continue
                    c.getLocationOnScreen(loc)
                    val cx = (loc[0] - rootLoc[0]).toFloat() + c.width * 0.5f
                    val cy = (loc[1] - rootLoc[1]).toFloat() + c.height * 0.5f
                    val halfW = c.width * 0.5f + (if (isClock) 18f else 14f) * density
                    val halfH = pillH * 0.5f
                    addBounds(cx - halfW, cy - halfH, cx + halfW, cy + halfH, halfH)
                    any = true
                }
                if (any) found = true
                return
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    try { scan(v.getChildAt(i), depth + 1) } catch (_: Throwable) {}
                }
            }
        }
        try { scan(container, 0) } catch (_: Throwable) {}
        return out
    }

    private fun isQsTile(v: View): Boolean {
        if (v === tilesOverlay || v === notifOverlay) return false
        var c: Class<*>? = v.javaClass
        var depth = 0
        while (c != null && c != View::class.java && depth < 7) {
            if (c.simpleName == "HscBaseQsTitleView") return true
            c = c.superclass
            depth++
        }
        return false
    }

    /** 找到通知栏根视图 HscNotificationView（id=hsc_notification）。 */
    private fun findHscNotification(root: View): ViewGroup? {
        val a = app ?: return null
        val id = try { a.resources.getIdentifier("hsc_notification", "id", "com.android.systemui") } catch (_: Throwable) { 0 }
        fun scan(v: View): ViewGroup? {
            if (v is ViewGroup) {
                if ((id != 0 && v.id == id) || v.javaClass.simpleName.contains("HscNotification", ignoreCase = true)) return v
                for (i in 0 until v.childCount) {
                    val r = try { scan(v.getChildAt(i)) } catch (_: Throwable) { null }
                    if (r != null) return r
                }
            }
            return null
        }
        return try { scan(root) } catch (_: Throwable) { null }
    }

    /** 液态模式：通知栏也铺实时虚化底 + 视频同款亮边，通知卡片仍由原生视图绘制。 */
    private fun attachNotificationOverlay(root: View) {
        val a = app ?: return
        val st = GlassCfg.readStyle()
        if (!st.on || !st.liquid || !st.notifications) {
            val old = notifOverlay
            notifOverlay = null
            notifOverlayRoot = null
            if (old != null) {
                try { old.release() } catch (_: Throwable) {}
                try { (old.parent as? ViewGroup)?.removeView(old) } catch (_: Throwable) {}
            }
            detachNotifHeaderOverlay()
            return
        }
        val container = findHscNotification(root) ?: return
        val existing = notifOverlay
        if (existing == null || existing.parent !== container || notifOverlayRoot !== container) {
            val old = notifOverlay
            notifOverlay = null
            notifOverlayRoot = null
            if (old != null) {
                try { old.release() } catch (_: Throwable) {}
                try { (old.parent as? ViewGroup)?.removeView(old) } catch (_: Throwable) {}
            }
            try {
                val v = QyinGlassOverlay(a, container) { c -> collectSurfaceTargets(c) }
                val lp = if (container is FrameLayout) {
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                } else {
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                container.addView(v, 0, lp)
                notifOverlay = v
                notifOverlayRoot = container
                val bg = latestTilesBg
                if (bg != null && !bg.isRecycled) v.submitBackground(bg)
                Hook.log("$TAG: notification overlay attached to ${container.javaClass.simpleName}")
            } catch (t: Throwable) {
                Hook.log("$TAG: attachNotificationOverlay failed: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        ensureNotifHeaderOverlay(container)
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
        detachTilesOverlay(recycleBg = true)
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
            if (hosts.isNotEmpty() || tilesOverlay != null || notifOverlay != null || latestBg != null || latestTilesBg != null) removeAllHosts("disabled")
            return
        }
        if (lastRenderStyle != style) {
            val wasConfigured = lastRenderStyle != null
            lastRenderStyle = style
            applyGeometrySafe()
            invalidateLiquidOverlays()
            if (wasConfigured && (hosts.isNotEmpty() || tilesOverlay != null)) captureNow("style-changed")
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
            val root = statusRootRef
            val overlayOk = tilesOverlay != null && tilesOverlay?.parent != null
            if (!overlayOk || root == null || root.parent == null || root.width <= 0 || root.height <= 0) {
                // 重启 SystemUI 后首次挂载时 StatusBarWindowView 还没完成测量，
                // bootstrap/+500ms 的 postInstallStatusBar 都会拿到 0x0 的根；这里每 900ms
                // 重试一次，等窗口真正全屏后再挂逐磁贴玻璃层。
                postInstallStatusBar("heartbeat-liquid")
            } else {
                try { attachTilesOverlay(root) } catch (_: Throwable) {}
                try { attachNotificationOverlay(root) } catch (_: Throwable) {}
                try { ensureLiveTiles() } catch (_: Throwable) {}
            }
        } else {
            detachTilesOverlay(recycleBg = true)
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
        if (lastCaptureAt == 0L && expandedFraction < 0.02f && (hosts.isNotEmpty() || tilesOverlay != null)) {
            captureNow("first")
        } else if (hosts.keys.all { it == KEY_STATUSBAR } && expandedFraction < 0.02f &&
            SystemClock.uptimeMillis() - lastCaptureAt > 4000L && (hosts.isNotEmpty() || tilesOverlay != null)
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
                // 保留 ROM 原生 ShapeBlurView / Scrim / BackDrop 的原始背景绘制；
                // 只在 HscStatusBarView 最底层（index=0）叠加逐磁贴内部模糊玻璃胶囊。
                hosts[KEY_STATUSBAR]?.let { removeHost(KEY_STATUSBAR, "liquid-native-bg") }
                hosts.keys.filter { it.startsWith("qs@") }.toList().forEach { removeHost(it, "liquid-native-bg") }
                attachTilesOverlay(root)
                attachNotificationOverlay(root)
                lastRootW = root.width
                lastRootH = root.height
                Hook.log("$TAG: liquid tiles overlay attached ($reason)")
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
            lastFractionChangedAt = SystemClock.uptimeMillis()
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
            if (style.liquid && frac > 0.015f) {
                try { statusRootRef?.let { attachNotificationOverlay(it) } } catch (_: Throwable) {}
            }
            applyGeometrySafe()
            invalidateLiquidOverlays()
        }
        if (frac <= 0.01f) {
            liveTilesActive = false
            invalidateLiquidOverlays()
        } else if (frac > 0.015f) {
            try { ensureLiveTiles() } catch (_: Throwable) {}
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
        lastFractionChangedAt = now
        if (!style.liquid && now - lastCaptureAt > 600L) captureNow("expandingStarted")
        if (style.liquid) {
            try { statusRootRef?.let { attachNotificationOverlay(it) } } catch (_: Throwable) {}
        }
        try { ensureLiveTiles() } catch (_: Throwable) {}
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
            var tileBmp: Bitmap? = null
            try {
                bmp = captureAndBlur(a, style)
                if (bmp != null) {
                    // 为液态模式的逐磁贴玻璃额外做一遍更强的高斯模糊，
                    // 保证每个胶囊内部透出的背景是明显虚化的光斑（参考视频观感）。
                    try {
                        if (GlassCfg.readStyle().liquid) {
                            // 初始帧保持清晰，不再外置高斯糊成灰雾；实时帧随后按 64% 采样刷新。
                            val cp = bmp.copy(Bitmap.Config.ARGB_8888, true)
                            if (cp != null) tileBmp = cp
                        }
                    } catch (_: Throwable) {}
                    val captured = bmp
                    bmp = null
                    lastCaptureAt = SystemClock.uptimeMillis()
                    captureFailLogged = false
                    val delivered = captured
                    val deliveredTiles = tileBmp
                    tileBmp = null
                    mainHandler.post {
                        try {
                            if (!GlassCfg.readStyle().on) {
                                if (!delivered.isRecycled) delivered.recycle()
                                if (deliveredTiles != null && !deliveredTiles.isRecycled) deliveredTiles.recycle()
                                return@post
                            }
                            val old = latestBg
                            latestBg = delivered
                            if (old != null && old !== delivered && !old.isRecycled) old.recycle()
                            if (deliveredTiles != null) {
                                val oldT = latestTilesBg
                                latestTilesBg = deliveredTiles
                                tilesOverlay?.submitBackground(deliveredTiles)
                                notifOverlay?.submitBackground(deliveredTiles)
                                qsHeaderOverlay?.submitBackground(deliveredTiles)
                                notifHeaderOverlay?.submitBackground(deliveredTiles)
                                if (oldT != null && oldT !== deliveredTiles && !oldT.isRecycled) oldT.recycle()
                            }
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
                if (tileBmp != null && !tileBmp.isRecycled) tileBmp.recycle()
                captureBusy.set(false)
                if (pendingCapture) {
                    pendingCapture = false
                    captureNow("pending")
                }
            }
        }
    }

    /**
     * 实时逐磁贴背景：控制中心展开期间按 frameMs（70–160ms）持续从应用层抓帧，
     * SurfaceControl.screenshot(lastLayer=180999) 只取 SystemUI 下方的应用/桌面层，
     * 所以即使后台在播放视频，磁贴内部的模糊背景也会跟着实时变化，而不是拿下拉前的静态截图。
     */
    private fun ensureLiveTiles() {
        val st = GlassCfg.readStyle()
        val overlayActive = tilesOverlay?.activeWithin(4500L) == true ||
            notifOverlay?.activeWithin(4500L) == true ||
            qsHeaderOverlay?.activeWithin(4500L) == true ||
            notifHeaderOverlay?.activeWithin(4500L) == true
        if (expandedFraction <= 0.015f && !overlayActive) return
        val anyOverlay = (tilesOverlay != null && tilesOverlay?.parent != null) ||
            (notifOverlay != null && notifOverlay?.parent != null) ||
            (qsHeaderOverlay != null && qsHeaderOverlay?.parent != null) ||
            (notifHeaderOverlay != null && notifHeaderOverlay?.parent != null)
        if (!anyOverlay) return
        if (!liveTilesActive) {
            liveTilesActive = true
            Hook.log("$TAG: live tiles start frac=$expandedFraction overlayActive=$overlayActive")
            mainHandler.post {
                try { liveTilesTick() } catch (_: Throwable) { liveTilesActive = false }
            }
        }
    }

    private fun liveTilesTick() {
        if (!liveTilesActive) return
        val st = GlassCfg.readStyle()
        val anyOverlay = (tilesOverlay != null && tilesOverlay?.parent != null) ||
            (notifOverlay != null && notifOverlay?.parent != null) ||
            (qsHeaderOverlay != null && qsHeaderOverlay?.parent != null) ||
            (notifHeaderOverlay != null && notifHeaderOverlay?.parent != null)
        val overlayActive = tilesOverlay?.activeWithin(4500L) == true ||
            notifOverlay?.activeWithin(4500L) == true ||
            qsHeaderOverlay?.activeWithin(4500L) == true ||
            notifHeaderOverlay?.activeWithin(4500L) == true
        if (!st.on || !st.liquid || !anyOverlay || (expandedFraction <= 0.015f && !overlayActive)) {
            liveTilesActive = false
            Hook.log("$TAG: live tiles stop frac=$expandedFraction overlayActive=$overlayActive anyOverlay=$anyOverlay")
            return
        }
        val now = SystemClock.uptimeMillis()
        // 面板正在拖动/回弹时不抢 CPU：先让展开动画跟手，停稳后的下一拍立即补帧。
        if (now - lastFractionChangedAt >= 110L) {
            try { captureTilesLive(st) } catch (_: Throwable) {}
        }
        // 低端手表上限约 8fps；用户调得更慢时尊重 frameMs。
        val interval = st.frameMs.coerceIn(120, 220).toLong()
        mainHandler.postDelayed({
            try { liveTilesTick() } catch (_: Throwable) { liveTilesActive = false }
        }, interval)
    }

    private fun captureTilesLive(style: GlassCfg.Style) {
        val a = app ?: return
        if (captureHandler == null) startCaptureThread()
        val h = captureHandler ?: return
        if (!tileCaptureBusy.compareAndSet(false, true)) return
        h.post {
            var raw: Bitmap? = null
            var workRef: Bitmap? = null
            var frame: Bitmap? = null
            try {
                val (sw, sh) = currentScreenMetrics()
                if (sw <= 0 || sh <= 0) return@post
                val wm = a.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                // 2026-12-27 三轮：改用 64% 采样（~235x286），保留桌面图标/文字/色带的对比结构，
                // 交给 GlassLens 内部 15x 降采样磨砂 + 法线网格折射；取消外置高斯预糊，
                // 否则背景在进透镜前已被抹成灰雾，磁贴里没有可折射的细节。
                val dw = (sw * 64 / 100).coerceAtLeast(48)
                val dh = (sh * 64 / 100).coerceAtLeast(48)
                val rawFrame = GlassSceneCapture.capture(sw, sh, wm.defaultDisplay.rotation, dw, dh)
                raw = rawFrame
                workRef = rawFrame
                var work: Bitmap = rawFrame
                if (work.isMutable && sw >= 4) {
                    val top = statusBarHeightPx(a).coerceIn(0, (sh / 4).coerceAtLeast(1))
                    if (top > 0 && top + 2 < sh) {
                        try {
                            val row = IntArray(work.width)
                            val targetY = (top * work.height / sh).coerceIn(0, work.height - 1)
                            work.getPixels(row, 0, work.width, 0, targetY, work.width, 1)
                            for (y in 0..targetY) work.setPixels(row, 0, work.width, 0, y, work.width, 1)
                        } catch (_: Throwable) {}
                    }
                }
                if (work.config != Bitmap.Config.ARGB_8888 || !work.isMutable) {
                    val conv = work.copy(Bitmap.Config.ARGB_8888, true)
                    if (conv != null) {
                        if (work !== raw && !work.isRecycled) work.recycle()
                        work = conv
                        workRef = conv
                    }
                }
                // 液态玻璃由 GlassLens 的 filtered 磨砂层负责模糊（mix≈0.37），这里不再做外置预模糊；
                // 非液态旧路径仍按原设置模糊整帧。
                if (!style.liquid) {
                    GlassBlur.blur(work, style.blur.coerceIn(1, 25))
                }
                frame = work
                workRef = null
                if (rawFrame !== frame && !rawFrame.isRecycled) rawFrame.recycle()
                raw = null
                val delivered = frame
                frame = null
                // 主线程只保留最新一帧：若上一次投递还没执行，直接丢弃这一帧，避免主线程消息堆积造成卡顿。
                if (!liveMainPending.compareAndSet(false, true)) {
                    if (!delivered.isRecycled) delivered.recycle()
                    return@post
                }
                mainHandler.post {
                    liveMainPending.set(false)
                    try {
                        val cur = GlassCfg.readStyle()
                        if (!cur.on || !cur.liquid || delivered.isRecycled) {
                            if (!delivered.isRecycled) delivered.recycle()
                            return@post
                        }
                        val old = latestTilesBg
                        latestTilesBg = delivered
                        tilesOverlay?.submitBackground(delivered)
                        notifOverlay?.submitBackground(delivered)
                        qsHeaderOverlay?.submitBackground(delivered)
                        notifHeaderOverlay?.submitBackground(delivered)
                        if (old != null && old !== delivered && !old.isRecycled) old.recycle()
                    } catch (_: Throwable) {
                        try { if (!delivered.isRecycled) delivered.recycle() } catch (_: Throwable) {}
                    }
                }
            } catch (t: Throwable) {
                val nowErr = SystemClock.uptimeMillis()
                if (nowErr - lastLiveDbgAt > 2500L) {
                    lastLiveDbgAt = nowErr
                    Hook.log("$TAG: live capture failed: ${t.javaClass.simpleName}: ${t.message}")
                }
            } finally {
                val r0 = raw
                val w0 = workRef
                val f0 = frame
                try { if (r0 != null && !r0.isRecycled) r0.recycle() } catch (_: Throwable) {}
                try { if (w0 != null && w0 !== r0 && !w0.isRecycled) w0.recycle() } catch (_: Throwable) {}
                try { if (f0 != null && f0 !== r0 && f0 !== w0 && !f0.isRecycled) f0.recycle() } catch (_: Throwable) {}
                tileCaptureBusy.set(false)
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
            // 液态模式完全交给 GlassLens 内部磨砂层与折射网格处理，捕获帧保持清晰原始背景，
                // 不做外置高斯预糊；非液态旧路径仍按原设置模糊整帧。
                val r = if (style.liquid) 0 else if (glass2On()) (style.blur * 2 + 3).coerceIn(0, 25)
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
