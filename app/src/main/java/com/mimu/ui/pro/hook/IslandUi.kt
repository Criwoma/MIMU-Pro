package com.mimu.ui.pro.hook

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import com.mimu.ui.pro.hook.xp.Hook
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * IslandUi —— 灵动岛的新界面（2026-12-19 整体重写，旧卡片/堆叠 UI 一行不留）。
 *
 * ── 设计目标（使用者原话归纳）──────────────────────────────────────────────
 *   · 样子要像苹果的灵动岛：顶部居中的纯黑胶囊，紧凑态 → 轻点 → 弹簧形变展开成大圆角卡片。
 *   · 有消息才弹出来，没消息就完全不存在（连窗口都不挂）。
 *   · 相机被调用时弹出来，右侧亮一颗黄色小点（呼吸发光）。
 *   · 整个岛是半透明毛玻璃：背景实时模糊 + 暗色玻璃蒙层 + 细描边。
 *   · 外观自定义项全部隐藏（见三套设置页），这里不再读取宽度/透明度/背景图等旧配置。
 *
 * ── 为什么是一个自绘 View，而不是像旧版那样拼 LinearLayout 卡片 ──────────────
 *   ① 苹果灵动岛的精髓是"同一个形状在连续变形"：胶囊 ↔ 大圆角矩形之间每一帧的
 *      宽、高、圆角都不同。用 View 树做不到（每帧改 LayoutParams = 每帧 relayout）。
 *      自绘只要在 onDraw 里按一个 0..1 的进度 p 插值矩形即可，60fps 只重绘不重排。
 *   ② 内容切换要"缩放 + 淡入淡出"跟形状一起走，用 Canvas 的 saveLayerAlpha / scale
 *      一层就搞定，还能顺手把展开态整体裁进圆角里。
 *   ③ 触摸全部自己算（命中矩形就是画出来的那些矩形），不会出现旧版
 *      "点击被重建的 View 吃掉"之类的问题。
 *
 * ── 实时模糊（Android 8.1 没有系统毛玻璃 API，自己实现）──────────────────────
 *   8.1 的 RenderEffect 不存在，FLAG_BLUR_BEHIND 在 AOSP 上也不生效；BlurView /
 *   RealtimeBlurView 之类的库只能模糊**同一棵 View 树**里的兄弟视图，对
 *   "状态栏下面别的应用"无能为力。所以这里自己走一遍：
 *     ① 借 SystemUI 身份用隐藏 API `SurfaceControl.screenshot(Rect, w, h)` 抓屏幕，
 *        直接抓成 1/3 缩放的小图（约 117×92，便宜）；
 *     ② 抓的那两帧把岛临时设成 alpha=0（SurfaceFlinger 层面透明，不触发任何
 *        relayout / 应用重绘），抓完立刻恢复 —— 抓到的就是"岛下面真正的画面"；
 *     ③ RenderScript `ScriptIntrinsicBlur` 高斯模糊（高斯半径 11 ≈ 全尺寸 33px），
 *        若本机 RS 不可用则退回自写的三次盒式模糊；
 *     ④ 结果铺在岛的形状里当底，再叠 55%~63% 暗色蒙层 + 顶部高光 + 0.9dp 描边。
 *   刷新节奏：岛可见期间约 1.1s 一次（展开 1.5s），触摸/动画期间跳过不抓。
 *   抓屏连续失败 4 次就停掉（退化为纯半透明深色玻璃，不空耗电）。
 *
 * ── 崩溃安全 ──────────────────────────────────────────────────────────────
 *   本类运行在 SystemUI 进程里：onDraw / onTouchEvent / 动画回调 / 模糊线程
 *   全部各自 try/catch；Bitmap 解码与 RS 分配都在后台线程，主线程只做绘制。
 */
object IslandUi {

    /** 通知上的快捷按钮（已由 IslandHook 绑定好动作）。 */
    class Action(val label: String, val destructive: Boolean, val onClick: () -> Unit)

    /** 岛要显示的一条"正在发生的事"（普通通知或媒体）。 */
    class Item(
        val key: String,
        val appLabel: String,
        val title: String,
        val text: String,
        val time: Long,
        val icon: Drawable?,
        val color: Int,
        val media: Boolean,
        val art: Bitmap?,
        val playing: Boolean,
        val posMs: Long,
        val durMs: Long,
        val progressPct: Float?,
        val actions: List<Action>,
        val onOpen: () -> Unit,
        val onMediaControl: (Int) -> Unit,
        val onDismiss: () -> Unit,
        // 3.1.2：来电通知（紧凑态/展开态电话图标轻微抖动）
        val call: Boolean = false,
        // 3.1.2：下载/进度通知右侧的暂停/继续动作
        val pauseAction: Action? = null,
        val paused: Boolean = false,
        /** 2026-12-26：灵动岛 ID。通知默认用系统通知 key，重复的同 ID 弹窗会被智能匹配拦截。 */
        val id: String = "NOTI:$key"
    )

    /** 3.1.1：激进模式电流异常提醒（灵动岛弹窗，两个动作：知道了 / 立即关闭）。 */
    class Alert(
        val key: Long,
        val title: String,
        val text: String,
        val onDismiss: () -> Unit,
        val onCloseAggressive: () -> Unit,
        /** 2026-12-26：灵动岛 ID。 */
        val id: String = "ALERT:$key"
    )

    /** 2026-12-26：灵动岛固定弹窗 ID。充电 = ID1，充满 = ID2，相机 = ID3，电流提醒 = ID4。 */
    const val ID_CHARGING = "ID1"
    const val ID_CHARGE_FULL = "ID2"
    const val ID_CAMERA = "ID3"
    const val ID_ALERT = "ID4"

    class Model(
        val items: List<Item>,
        val camera: Boolean,
        val cameraLabel: String?,
        // ★ 2026-12-19：侧滑删除做成开关，默认关闭（贴近原生灵动岛）
        val swipeDelete: Boolean = false,
        // 3.1.1：充电检测（没有通知/音乐时也能单独弹出充电卡片；拔电自动收起）
        val charging: Boolean = false,
        val chargeBoost: Boolean = false,
        val batteryPct: Int = -1,
        // 3.1.2：充满弹窗（电量 100% 时短暂提示「已充满电」，约 3 秒自动关闭）
        val fullNotice: Boolean = false,
        // 3.1.1：电流异常提醒优先级最高
        val alert: Alert? = null,
        // 2026-12-26：充电卡片按普通通知处理——展开后点一下即收起本次充电显示
        val onChargeDismiss: (() -> Unit)? = null,
        val chargingId: String = ID_CHARGING,
        val fullNoticeId: String = ID_CHARGE_FULL,
        val cameraId: String = ID_CAMERA,
        val alertId: String = ID_ALERT,
        /** 2027-01-01：灵动岛浅色主题（独立开关；默认深色）。 */
        val lightTheme: Boolean = false,
        /** 2027-01-01：青音液态玻璃材质（独立开关，默认关；开启后覆盖深色/浅色的玻璃材质）。 */
        val qyinGlass: Boolean = false
    )

    /** 智能 ID 匹配：收集本次模型里所有正在显示的弹窗 ID（顺序固定，去重）。 */
    private fun popupIds(m: Model): List<String> {
        val out = ArrayList<String>(m.items.size + 4)
        val seen = HashSet<String>()
        fun add(id: String) { if (id.isNotEmpty() && seen.add(id)) out.add(id) }
        m.alert?.let { add(it.id) }
        for (it in m.items) add(it.id)
        if (m.fullNotice) add(m.fullNoticeId) else if (m.charging) add(m.chargingId)
        if (m.camera) add(m.cameraId)
        return out
    }

    /** 内容指纹：只有 ID 集合相同且内容也确实相同才判为重复提交，避免把电量变化等正常刷新吞掉。 */
    private fun modelFp(m: Model): String = buildString {
        append(popupIds(m).joinToString(","))
        append('|').append(m.charging).append(m.chargeBoost).append(',').append(m.batteryPct)
        append(',').append(m.fullNotice).append(',').append(m.camera).append(',').append(m.cameraLabel)
        append(',').append(m.alert?.key ?: 0L).append(',').append(m.swipeDelete)
            .append(',').append(m.lightTheme).append(',').append(m.qyinGlass)
        for (it in m.items) {
            append(';').append(it.id).append(':').append(it.title).append(':').append(it.text)
                .append(':').append(it.playing).append(':').append(it.paused).append(':').append(it.progressPct)
                .append(':').append(it.call).append(':').append(it.pauseAction?.label)
        }
    }

    @Volatile private var lastPresentedIds: List<String> = emptyList()
    @Volatile private var lastPresentedFp: String = ""

    // 几何（dp）
    private const val COMPACT_H = 42f
    private const val EXPANDED_RADIUS = 42f
    private const val EXPANDED_MAX_DP = 260f
    // 3.1.2 统一动效（全部手动逐帧驱动，不依赖 ValueAnimator / 系统动画倍率）
    private const val INTRO_MS = 720L
    private const val CLOSE_MS = 620L
    private const val SHAPE_OPEN_MS = 320L
    private const val SHAPE_CLOSE_MS = 240L
    private const val PRESS_MS = 120L
    /** 2026-12-26：充电中 → 已充满 的快速切换动画（旧卡向下掉出、新卡从屏幕上方落下）。 */
    private const val CHARGE_SWAP_MS = 360L

    @Volatile private var stage: Stage? = null
    @Volatile private var visible = false
    private var lastBoxW = 0
    private var lastBoxH = 0
    private var loggedMetrics = false

    /** 由 IslandHook 每秒心跳调用（主线程）。items 为空且 camera=false 时请改调 [hide]。 */
    fun submit(a: Application, model: Model) {
        try {
            val dm = a.resources.displayMetrics
            val d = dm.density
            // 窗宽 = 展开宽度；窗高 = 展开最大高度（固定，形变动画不需要改窗口尺寸）
            // 3.1.2：展开态左右各留 14dp，不再几乎贴满屏幕边
            val boxW = (dm.widthPixels - (28 * d).toInt()).coerceAtLeast((220 * d).toInt())
            val maxH = minOf((dm.heightPixels * 0.66f).toInt(), (EXPANDED_MAX_DP * d).toInt())
                .coerceAtLeast((120 * d).toInt())
            // ★ 2026-12-19：整体往下挪，别顶在状态栏/表盘时间上
            //   本机 dimen status_bar_height 只有 1px（实测 top 算出来是 10px，几乎贴顶），
            //   小于 16dp 视为不可信，回落到 24dp + 8dp。
            val sbH0 = IslandWindow.statusBarHeight(a)
            val sbH = if (sbH0 >= (16 * d).toInt()) sbH0 else 0
            // ★ 2026-12-19 反馈「灵动岛可以往上移一点」：8dp → 2dp，整体上移约 7px
            val top = (if (sbH > 0) sbH else (24 * d).toInt()) + (2 * d).toInt()
            if (!loggedMetrics) {
                loggedMetrics = true
                log("metrics ${dm.widthPixels}x${dm.heightPixels} d=$d boxW=$boxW maxH=$maxH sb=$sbH top=$top")
            }
            val ids = popupIds(model)
            val fp = modelFp(model)
            // 2026-12-26 智能 ID 匹配：当前岛已经显示着同样的 ID 集合且内容没变，直接忽略，
            // 不再弹第二个重复灵动岛（例如充电 ID1 已经在显示，又收到一次同 ID 的充电弹窗请求）。
            if (visible && stage != null && ids == lastPresentedIds && fp == lastPresentedFp) {
                log("smart-id: duplicate popup suppressed ids=$ids")
                return
            }
            val wasVisible = visible
            var st = stage
            if (st == null) {
                st = Stage(a)
                stage = st
            }
            // ★ 2026-12-19 触控修复：窗口不再固定铺满 352x295dp/px 的大盒子。
            //   独立 overlay 窗口即使透明，只要按在窗口矩形内，系统就会把这一整段手势
            //   交给窗口，底下的列表根本收不到 DOWN —— 表现就是「岛一开，列表滑不动」。
            //   现在窗口紧贴当前实际内容：收起时只有胶囊大小（约 170x58px），
            //   展开时才临时放大到卡片尺寸，点按窗口外全部穿透给下层应用。
            st.onWindowFrame = { w, h, ty ->
                try {
                    IslandWindow.updateFrame(w, h, ty)
                } catch (_: Throwable) {
                }
            }
            val cur = st
            st.onHiddenDone = {
                // 代次/实例都对得上才收尾：旧收起动画迟到的回调不能把新弹出的岛拆掉。
                if (cur === stage) {
                    try {
                        IslandWindow.hide()
                    } catch (_: Throwable) {
                    }
                    cur.onHidden()
                }
            }
            // ★ 2026-12-19：在窗口还没挂上去（岛还没画出来）时抓一次屏做毛玻璃底；
            //   抓完直接铺上去 —— 不再「先隐身两帧再截图」，彻底去掉每秒一闪。
            if (!wasVisible) {
                // 如果上一轮关闭动画还没播完，先立刻摘掉旧窗口再抓屏，避免把残留的岛拍进毛玻璃
                if (IslandWindow.attached) {
                    try {
                        IslandWindow.hide()
                    } catch (_: Throwable) {
                    }
                }
                st.beginFreshBackdrop(a, boxW, maxH, top)
                st.beginShow(top)
            } else {
                st.updateTop(top)
            }
            st.setModel(model, boxW, maxH)
            val win = st.desiredWindowSize()
            val root = IslandWindow.ensure(a, win.first, win.second, st.desiredTopPx()) ?: return
            if (st.parent !== root) {
                try {
                    (st.parent as? ViewGroup)?.removeView(st)
                } catch (_: Throwable) {
                }
                try {
                    root.removeAllViews()
                    root.addView(
                        st,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                } catch (_: Throwable) {
                }
            }
            lastBoxW = boxW
            lastBoxH = maxH
            lastPresentedIds = ids
            lastPresentedFp = fp
            visible = true
        } catch (t: Throwable) {
            log("submit ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** 只把展开卡片收回胶囊（不隐藏窗口；自动消失关闭时点开通知后调用）。 */
    fun collapse() {
        try {
            stage?.collapseNow()
        } catch (_: Throwable) {
        }
    }

    /** 3.1.1：外部（例如电流异常提醒）要求展开成大卡片。 */
    fun expand() {
        try {
            stage?.expandExternal()
        } catch (_: Throwable) {
        }
    }

    /** 收起整个岛（没消息 / 关开关 / 下拉通知栏时调用）。 */
    fun hide() {
        visible = false
        lastPresentedIds = emptyList()
        lastPresentedFp = ""
        val st = stage
        try {
            if (st != null && IslandWindow.attached && st.startDismiss()) return
        } catch (_: Throwable) {
        }
        try {
            st?.onHidden()
        } catch (_: Throwable) {
        }
        try {
            IslandWindow.hide()
        } catch (_: Throwable) {
        }
    }

    internal fun log(s: String) {
        try {
            Hook.log("MIMUPro/IslandUi: $s")
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------
    //  布局计划（每次模型变化重算一次；绘制与命中检测共用同一份坐标）
    // ------------------------------------------------------------------
    private const val KIND_CTRL = 1      // 媒体控制：arg = which(0 上一首 / 1 播放暂停 / 2 下一首)
    private const val KIND_ACTION = 2    // 通知快捷按钮：arg = Action
    private const val KIND_ROW = 3       // 次要通知行：arg = Item
    private const val KIND_OPEN = 4      // 主卡可点区域：arg = Item
    private const val KIND_ALERT_OK = 5
    private const val KIND_ALERT_CLOSE = 6
    private const val KIND_CHARGE = 7        // 充电/充满卡片整卡可点：点开后收起本次充电显示

    private class Hit(
        val l: Float, val t: Float, val r: Float, val b: Float,
        val kind: Int, val arg: Any?
    ) {
        fun contains(x: Float, y: Float) = x >= l && x <= r && y >= t && y <= b
    }

    private class Row(val item: Item?, val top: Float, val h: Float, val camera: Boolean, val charging: Boolean = false)

    private class Plan {
        var heroKind = 0            // 0 空 / 1 媒体 / 2 通知 / 3 仅相机 / 4 充电 / 5 电流提醒
        var hero: Item? = null
        var heroBody: StaticLayout? = null
        var heroBodyTop = 0f
        var heroProgressY = 0f
        var heroActionsTop = 0f
        val rows = ArrayList<Row>()
        val hits = ArrayList<Hit>()
        var totalH = 0f
        var expH = 0f
        var maxScroll = 0f
    }

    // ------------------------------------------------------------------
    //  舞台
    // ------------------------------------------------------------------
    private class Stage(a: Application) : View(a) {

        private val appRef = a
        private var model: Model? = null
        private var plan: Plan? = null
        private var boxW = 0
        private var boxH = 0
        // 窗口当前是否按展开尺寸给（点击展开时立刻放大，收起动画结束才缩回胶囊）
        private var windowExpanded = false
        var onWindowFrame: ((Int, Int, Int) -> Unit)? = null
        var onHiddenDone: (() -> Unit)? = null

        // ── 3.1.1 弹出/收回动画状态 ──
        /** 正常态窗口顶部 y（px）。 */
        private var baseTopPx = 0f
        /** 动画期间窗口临时上移到屏幕顶 y=0，view 内部内容整体下移 baseTopPx。 */
        private var windowUp = false
        private var shown = false
        private var hasContent = false
        private var introK = 1f
        private var introStartMs = 0L
        private var closing = false
        private var closeK = 0f
        private var closeStartMs = 0L
        private var pendingExpand = false
        private var shapeAnimating = false
        private var shapeFrom = 0f
        private var shapeTo = 0f
        private var shapeStartMs = 0L
        private var shapeDurMs = SHAPE_OPEN_MS.toInt()
        private var pressAnimating = false
        private var pressFrom = 1f
        private var pressTo = 1f
        private var pressStartMs = 0L
        private var pressDurMs = PRESS_MS.toInt()
        private var bdLeft = 0f
        private var bdTop = 0f
        private var bdW = 0f
        private var bdH = 0f
        private var dismissW = 0
        private var dismissH = 0
        private val dismissRect = RectF()
        // 2026-12-26：充电中(4) ↔ 已充满(6) 切换动画状态；0 无动画，1 充电中→已充满，2 已充满→充电中
        private var chargeFxMode = 0
        private var chargeFxOld: Model? = null
        private var chargeFxStartMs = 0L

        private fun chargeFxDropPx(): Float = dp(150f)

        fun desiredTopPx(): Int = if (windowUp) 0 else baseTopPx.toInt()

        /** 当前应该给窗口多大：收起 = 胶囊 + 8dp 边距，展开 = 整宽 x 内容高。 */
        fun desiredWindowSize(): Pair<Int, Int> {
            val compactH = (dp(COMPACT_H) + dp(8f)).toInt()
            val m = model
            if (chargeFxMode != 0 && m != null) {
                // 切换动画期间窗口临时从屏幕顶铺开：旧卡向下掉出、新卡从屏幕上方落入
                val old = chargeFxOld
                val cwMax = maxOf(compactWidth(m), if (old != null) compactWidth(old) else 0f)
                val ww = minOf((cwMax + dp(16f)).toInt(), if (boxW > 0) boxW else Int.MAX_VALUE)
                val hh = baseTopPx.toInt() + compactH + chargeFxDropPx().toInt()
                return ww to hh
            }
            if (!windowExpanded || m == null) {
                val cwPx = if (m != null) compactWidth(m) else dp(146f)
                val compactW = (cwPx + dp(16f)).toInt()
                val bw = if (boxW > 0) minOf(compactW, boxW) else compactW
                val extra = if (windowUp) baseTopPx.toInt() else 0
                return bw to (compactH + extra)
            }
            val expH = plan?.expH?.toInt() ?: boxH
            return boxW to expH.coerceAtLeast(compactH)
        }

        private fun notifyWindowBounds() {
            val s = desiredWindowSize()
            try {
                onWindowFrame?.invoke(s.first, s.second, desiredTopPx())
            } catch (_: Throwable) {
            }
        }

        private fun notifyFrameRaw(w: Int, h: Int, top: Int) {
            try {
                onWindowFrame?.invoke(w, h, top)
            } catch (_: Throwable) {
            }
        }

        /** 窗口正常态顶部（每轮心跳同步一次，避免屏幕旋转/状态栏变化后旧的 top 残留）。 */
        fun updateTop(top: Int) {
            if (!windowUp && !closing) baseTopPx = top.toFloat()
        }

        private val dd: Float get() = resources.displayMetrics.density
        private fun dp(v: Float) = v * dd
        private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

        // 动画与交互状态
        var isExpanded = false
            private set
        private var p = 0f                    // 0 胶囊 ↔ 1 展开（可被弹性插值器短暂推过 1）
        private var pressK = 1f
        private var touchActive = false
        private var moved = false
        private var longFired = false
        private var downX = 0f
        private var downY = 0f
        private var downT = 0L
        private var downScroll = 0f
        private var downHit: Hit? = null
        private var compactPause = false
        private var scroll = 0f
        private var drawErrAt = 0L
        private var swipeItem: Item? = null
        private var swipeDx = 0f
        private var rowPressItem: Item? = null
        private var backdrop: Bitmap? = null
        private var posAnchorMs = 0L
        private var posAnchorAt = 0L
        private val animating: Boolean get() = shapeAnimating || pressAnimating

        // 画笔（全部在 Stage 实例里复用，onDraw 零分配新建）
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val mattePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = ink(0x30)
        }
        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            color = ink(0xFF).toInt()
        }
        private val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            color = ink(0xFF).toInt()
        }
        private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            color = ink(0xB3).toInt()
        }
        private val faintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink(0x80).toInt()
        }
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL_AND_STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 1.6f
            color = ink(0xF5).toInt()
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink(0x3D)
            style = Paint.Style.FILL
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink(0xFF).toInt()
            style = Paint.Style.FILL
        }

        /** 浅色主题：文字/图标变为深墨色；青音玻璃较通透时仍保证对比度。 */
        private val lightLook: Boolean get() = model?.lightTheme == true
        private val qyinLook: Boolean get() = model?.qyinGlass == true
        private fun ink(alpha: Int): Int =
            if (lightLook) android.graphics.Color.argb(alpha.coerceIn(0, 255), 16, 18, 24)
            else android.graphics.Color.argb(alpha.coerceIn(0, 255), 255, 255, 255)

        private fun softWhite(alpha: Int): Int = ink(alpha)

        private fun applyThemePaints() {
            titlePaint.color = ink(0xFF)
            boldPaint.color = ink(0xFF)
            subPaint.color = ink(0xB3)
            faintPaint.color = ink(0x80)
            glyphPaint.color = ink(0xF5)
            trackPaint.color = ink(0x3D)
            barPaint.color = ink(0xFF)
            hiPaint.color = ink(0x66)
            edgePaint.color = ink(0x30)
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val chargeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val chargeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink(0x66)
            style = Paint.Style.FILL
        }
        private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val chipText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        private val tmpRect = RectF()
        private val tmpRect2 = RectF()
        private val tmpSrc = android.graphics.Rect()
        private val tmpDst = android.graphics.Rect()
        private val pillPath = Path()
        private val iconPath = Path()
        private val st = IntArray(2)
        private val hm = SimpleDateFormat("HH:mm", Locale.US)

        private val blur by lazy { BlurEngine(this) }

        /** ★ 2026-12-19：每次弹出前抓一次干净屏幕（此时岛还没挂上去），生成毛玻璃底。 */
        fun beginFreshBackdrop(a: Application, w: Int, h: Int, top: Int) {
            try {
                backdrop = null
                val dm = a.resources.displayMetrics
                val left = ((dm.widthPixels - w) / 2).coerceAtLeast(0)
                val fullH = (top + h).coerceAtMost(dm.heightPixels)
                bdLeft = left.toFloat()
                bdTop = 0f
                bdW = w.toFloat()
                bdH = fullH.toFloat()
                // 从屏幕顶 y=0 抓：弹出动画期间窗口会临时上沿贴顶，这样映射不用换图。
                val crop = Rect(left, 0, left + w, fullH)
                blur.captureNow(
                    a, crop,
                    (w / 3).coerceAtLeast(24),
                    (fullH / 3).coerceAtLeast(24)
                )
            } catch (t: Throwable) {
                IslandUi.log("freshBackdrop ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        private var introGen = 0
        private var closeGen = 0
        /** 本轮 intro / close 动画各自认领的代次；收尾回调发现代次已被推进就直接丢弃。 */
        private var introGenSeen = 0
        private var closeGenSeen = 0

        // ---- 生命周期 ----
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
        }

        override fun onDetachedFromWindow() {
            // 摘窗口会取消动画：先让代次失效，避免旧回调在被摘掉的瞬间改状态
            introGen++
            closeGen++
            try {
                removeCallbacks(collapseTick)
                removeCallbacks(longPressRun)
                removeCallbacks(rowLongRun)
                removeCallbacks(swipeOutRun)
                shapeAnimating = false
                pressAnimating = false
            } catch (_: Throwable) {
            }
            super.onDetachedFromWindow()
        }

        fun onHidden() {
            // 先失效动画代次，再 cancel：ValueAnimator.cancel 会同步触发 onAnimationEnd，
            // 顺序反了会把刚收起的窗口又按"弹出完成 / 关闭完成"改一遍状态。
            introGen++
            closeGen++
            closing = true
            try {
                removeCallbacks(collapseTick)
                removeCallbacks(longPressRun)
                removeCallbacks(rowLongRun)
                removeCallbacks(swipeOutRun)
                shapeAnimating = false
                pressAnimating = false
                introStartMs = 0L
                closeStartMs = 0L
                shapeStartMs = 0L
                pressStartMs = 0L
            } catch (_: Throwable) {
            }
            isExpanded = false
            windowExpanded = false
            windowUp = false
            shown = false
            closing = false
            hasContent = false
            introK = 1f
            closeK = 0f
            pendingExpand = false
            p = 0f
            pressK = 1f
            touchActive = false
            chargeFxMode = 0
            chargeFxOld = null
            chargeFxStartMs = 0L
            moved = false
            longFired = false
            downHit = null
            compactPause = false
            scroll = 0f
            swipeItem = null
            swipeDx = 0f
            rowPressItem = null
            backdrop = null
            blur.cancel()
        }

        fun setBackdrop(b: Bitmap) {
            backdrop = b
            invalidate()
        }

        /** 弹出动画：从屏幕最上方落下一个小圆点 → 展开成胶囊。 */
        fun beginShow(top: Int) {
            baseTopPx = top.toFloat()
            // 同样先让旧动画失效再 cancel，避免旧回调在 beginShow 中途改动状态
            introGen++
            closeGen++
            introGenSeen = introGen
            closeGenSeen = closeGen
            closing = false
            closeK = 0f
            closeStartMs = 0L
            shown = false
            introK = 0f
            introStartMs = 0L
            windowUp = true
            windowExpanded = false
            shapeAnimating = false
            pressAnimating = false
            shapeStartMs = 0L
            pressStartMs = 0L
            isExpanded = false
            p = 0f
            pressK = 1f
            pendingExpand = false
            touchActive = false
            moved = false
            longFired = false
            downHit = null
            compactPause = false
            scroll = 0f
            swipeItem = null
            swipeDx = 0f
            chargeFxMode = 0
            chargeFxOld = null
            chargeFxStartMs = 0L
            // 不在这里启动任何计时器：动画时钟在第一帧 onDraw 才起表，
            // 保证窗口挂上、首帧真正画出来之后，720ms 的落下→展开会完整播完。
            postInvalidateOnAnimation()
        }

        /** 弹出动画结束：贴回正常窗口（胶囊高度），有挂起的展开请求（如电流提醒）再展开。 */
        private fun finishIntro() {
            if (introGen != introGenSeen) return
            if (closing || shown) return
            shown = true
            introK = 1f
            windowUp = false
            windowExpanded = false
            p = 0f
            notifyWindowBounds()
            invalidate()
            if (pendingExpand) {
                pendingExpand = false
                expand()
            }
        }

        /** 关闭动画：两侧慢慢收紧成小圆点 → 小圆点向上收回屏幕顶部，结束后才真正 hide 窗口。 */
        fun startDismiss(): Boolean {
            if (closing) return true
            if (!hasContent) return false
            val m = model ?: return false
            val wasExp = isExpanded || windowExpanded
            val cw = compactWidth(m)
            val ch = dp(COMPACT_H)
            if (wasExp) {
                val ww = if (boxW > 0) boxW.toFloat() else width.toFloat().coerceAtLeast(cw)
                val eh = (plan?.expH ?: (dp(130f))).coerceAtLeast(ch)
                dismissW = ww.toInt()
                dismissH = (baseTopPx + eh).toInt()
                dismissRect.set(0f, baseTopPx, ww, baseTopPx + eh)
            } else {
                val ww = if (width > 0) width.toFloat() else cw + dp(16f)
                dismissW = ww.toInt()
                dismissH = (baseTopPx + ch + dp(8f)).toInt()
                val left = (ww - cw) / 2f
                dismissRect.set(left, baseTopPx, left + cw, baseTopPx + ch)
            }
            // 先把 closing 置位，后续任何回调看到 closing 都不会再改状态
            closing = true
            shown = true
            introGen++
            closeGen++
            introGenSeen = introGen
            closeGenSeen = closeGen
            introK = 1f
            shapeAnimating = false
            pressAnimating = false
            shapeStartMs = 0L
            pressStartMs = 0L
            isExpanded = false
            windowExpanded = false
            windowUp = true
            chargeFxMode = 0
            chargeFxOld = null
            chargeFxStartMs = 0L
            p = 0f
            pressK = 1f
            touchActive = false
            moved = false
            longFired = false
            downHit = null
            compactPause = false
            scroll = 0f
            swipeItem = null
            swipeDx = 0f
            rowPressItem = null
            closeK = 0f
            closeStartMs = 0L
            removeCallbacks(collapseTick)
            removeCallbacks(longPressRun)
            removeCallbacks(rowLongRun)
            // 窗口上沿贴到屏幕顶，给「圆点向上收回」留出轨道
            notifyFrameRaw(dismissW, dismissH, 0)
            // 时钟同样在 drawClosing 第一帧才起表，620ms 收紧→圆点上收完整播完
            postInvalidateOnAnimation()
            return true
        }

        private fun finishDismiss() {
            if (!closing) return
            if (closeGen != closeGenSeen) return
            closing = false
            closeK = 0f
            closeStartMs = 0L
            shown = false
            windowUp = false
            hasContent = false
            onHiddenDone?.invoke()
        }

        /** 无通知/提醒时，纯充电弹窗的类型：4=正在充电，6=已充满，其他=0。 */
        private fun chargeKindOf(m: Model?): Int {
            if (m == null) return 0
            if (m.alert != null || m.items.isNotEmpty()) return 0
            return when {
                m.fullNotice -> 6
                m.charging -> 4
                else -> 0
            }
        }

        fun setModel(m: Model, w: Int, h: Int) {
            try {
                val prev = model
                val prevKind = chargeKindOf(prev)
                val newKind = chargeKindOf(m)
                // 智能 ID 匹配第二层：同一个模型（ID/内容都没变）重复 setModel 时不重建、不重播动画
                if (sameModel(prev, m) && w == boxW && h == boxH && plan != null) return
                val wasShown = shown && !closing && prev != null
                val swap = wasShown && !isExpanded && !windowExpanded && previewSwap(prevKind, newKind)
                model = m
                boxW = w
                boxH = h
                hasContent = true
                posAnchorMs = m.items.firstOrNull { it.media }?.posMs ?: 0L
                posAnchorAt = SystemClock.elapsedRealtime()
                plan = buildPlan(m, w, h)
                val mx = plan?.maxScroll ?: 0f
                if (scroll > mx) scroll = mx
                if (swap) {
                    // 正在充电(ID1) → 已充满(ID2)：旧卡向下掉出，随后新卡从屏幕上方落入，360ms 内完成
                    chargeFxOld = prev
                    chargeFxMode = if (prevKind == 4) 1 else 2
                    chargeFxStartMs = 0L
                    windowUp = true
                    windowExpanded = false
                    touchActive = false
                    moved = false
                    longFired = false
                    downHit = null
                    compactPause = false
                    notifyWindowBounds()
                }
                if (isExpanded && m.items.isEmpty() && !m.camera && !m.charging &&
                    !m.fullNotice && m.alert == null) {
                    collapse()
                }
                if (isExpanded) armCollapse()
                invalidate()
            } catch (t: Throwable) {
                IslandUi.log("setModel ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        private fun previewSwap(a: Int, b: Int): Boolean =
            (a == 4 && b == 6) || (a == 6 && b == 4)

        // ---- 布局计算 ----
        private fun buildPlan(m: Model, w: Int, h: Int): Plan {
            val pl = Plan()
            val padH = dp(18f)
            val contentW = (w - padH * 2f).toInt().coerceAtLeast(40)
            var y = dp(15f)
            val hero = m.items.firstOrNull()

            // ① 电流异常提醒优先级最高：整张卡都是警告 + 两个按钮
            if (m.alert != null) {
                pl.heroKind = 5
                val bodyTop = y + dp(36f)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = sp(12.5f)
                    color = ink(0xD9).toInt()
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                }
                val body = StaticLayout.Builder
                    .obtain(m.alert.text, 0, m.alert.text.length, tp, contentW)
                    .setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setLineSpacing(0f, 1.16f)
                    .setIncludePad(false)
                    .build()
                pl.heroBody = body
                pl.heroBodyTop = bodyTop
                val by = bodyTop + body.height + dp(18f)
                val bh = dp(36f)
                val mid = w / 2f
                pl.hits.add(Hit(padH, by, mid - dp(4f), by + bh, KIND_ALERT_OK, null))
                pl.hits.add(Hit(mid + dp(4f), by, w - padH, by + bh, KIND_ALERT_CLOSE, null))
                y = by + bh + dp(14f)
                pl.totalH = y
                pl.expH = minOf(pl.totalH, h.toFloat())
                pl.maxScroll = (pl.totalH - pl.expH).coerceAtLeast(0f)
                return pl
            }

            if (hero != null && hero.media) {
                pl.heroKind = 1
                pl.hero = hero
                // 52dp 封面 + 13 间距 + 15 进度行 + 13 间距 + 44 控制行
                val controlsCy = y + dp(52f) + dp(13f) + dp(15f) + dp(13f) + dp(22f)
                pl.hits.add(Hit(padH, dp(8f), w - padH, y + dp(52f) + dp(4f), KIND_OPEN, hero))
                for (i in 0..2) {
                    val cx = w / 2f + (i - 1) * dp(64f)
                    pl.hits.add(
                        Hit(cx - dp(27f), controlsCy - dp(27f), cx + dp(27f), controlsCy + dp(27f), KIND_CTRL, i)
                    )
                }
                y += dp(52f) + dp(13f) + dp(15f) + dp(13f) + dp(44f)
            } else if (hero != null) {
                pl.heroKind = 2
                pl.hero = hero
                val hasPause = hero.pauseAction != null
                pl.hits.add(Hit(padH, dp(8f), w - padH, y + dp(54f), KIND_OPEN, hero))
                if (hasPause) {
                    // 右侧暂停/继续按钮：优先命中，点在它上面不触发「打开通知」
                    pl.hits.add(
                        Hit(
                            w - padH - dp(46f), dp(10f), w - padH, y + dp(56f),
                            KIND_ACTION, hero.pauseAction
                        )
                    )
                }
                y += dp(50f) + dp(10f)
                val bodyW = (contentW - if (hasPause) dp(58f) else 0f).toInt().coerceAtLeast(40)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = sp(14f)
                    color = ink(0xEA).toInt()
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                }
                val body = StaticLayout.Builder
                    .obtain(hero.text, 0, hero.text.length, tp, bodyW)
                    .setMaxLines(3)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setLineSpacing(0f, 1.18f)
                    .setIncludePad(false)
                    .build()
                pl.heroBody = body
                pl.heroBodyTop = y
                y += body.height.toFloat()
                // 下载/进度通知：正文下方画进度条
                if (hero.progressPct != null) {
                    pl.heroProgressY = y + dp(9f)
                    y = pl.heroProgressY + dp(4f) + dp(10f)
                }
                if (hero.actions.isNotEmpty()) {
                    y += dp(10f)
                    pl.heroActionsTop = y
                    var ax = padH
                    val ap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = sp(12.5f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    }
                    val ah = dp(32f)
                    hero.actions.forEach { act ->
                        val bw = (ap.measureText(act.label) + dp(28f)).coerceAtLeast(dp(64f))
                        pl.hits.add(Hit(ax, y, ax + bw, y + ah, KIND_ACTION, act))
                        ax += bw + dp(8f)
                    }
                    y += ah
                }
                y += dp(13f)
            }

            // 3.1.1：充电状态行（有主卡时附加在下面；没有主卡时单独成为充电卡片）
            if (m.charging && hero != null) {
                pl.rows.add(Row(null, y, dp(30f), false, true))
                y += dp(30f)
            }
            // 音乐/媒体正在播放时，相机只在岛上亮黄点，不再额外插一条相机行挡住播放器
            if (m.camera && hero != null && !hero.media) {
                pl.rows.add(Row(null, y, dp(30f), true))
                y += dp(30f)
            }
            val rest = m.items.drop(1)
            if (rest.isNotEmpty()) {
                y += dp(2f)
                rest.forEach { it2 ->
                    pl.rows.add(Row(it2, y, dp(46f), false))
                    pl.hits.add(Hit(padH, y, w - padH, y + dp(46f), KIND_ROW, it2))
                    y += dp(46f)
                }
            }
            if (hero == null) {
                when {
                    m.fullNotice -> {
                        pl.heroKind = 6
                        pl.hits.add(Hit(padH, dp(4f), w - padH, y + dp(112f), KIND_CHARGE, null))
                        y += dp(72f)
                    }
                    m.charging -> {
                        pl.heroKind = 4
                        pl.hits.add(Hit(padH, dp(4f), w - padH, y + dp(112f), KIND_CHARGE, null))
                        y += dp(72f)
                    }
                    m.camera -> { pl.heroKind = 3; y += dp(64f) }
                    else -> y = dp(COMPACT_H)
                }
            }
            pl.totalH = y + dp(14f)
            pl.expH = minOf(pl.totalH, h.toFloat())
            pl.maxScroll = (pl.totalH - pl.expH).coerceAtLeast(0f)
            return pl
        }

        private fun compactWidth(m: Model): Float {
            // 3.1.2：紧凑胶囊收窄；充电不再撑宽有主卡的胶囊（避免把应用图标/内容挤到中间）
            //   纯充电态单独保留充电胶囊，但也比之前更紧凑。
            if (m.alert != null) return dp(138f)
            if (m.fullNotice) return dp(136f)
            val hero = m.items.firstOrNull()
            if (hero == null) {
                if (m.charging) return if (m.camera) dp(138f) else dp(124f)
                return if (m.camera) dp(104f) else dp(122f)
            }
            val base = if (hero.media) dp(138f) else dp(128f)
            var extra = 0f
            if (m.camera && !hero.media) extra += dp(12f)
            return base + extra
        }
        // ---- 模型签名：内容没变时 setModel 不重建 StaticLayout ----
        private fun sameModel(a: Model?, b: Model): Boolean {
            if (a == null) return false
            if (a.camera != b.camera || a.cameraLabel != b.cameraLabel) return false
            if (a.chargingId != b.chargingId || a.fullNoticeId != b.fullNoticeId ||
                a.cameraId != b.cameraId || a.alertId != b.alertId) return false
            if (a.charging != b.charging || a.chargeBoost != b.chargeBoost ||
                a.batteryPct != b.batteryPct || a.fullNotice != b.fullNotice ||
                a.lightTheme != b.lightTheme || a.qyinGlass != b.qyinGlass ||
                a.alert?.key != b.alert?.key || a.alert?.id != b.alert?.id) return false
            if (a.items.size != b.items.size) return false
            for (i in a.items.indices) {
                val x = a.items[i]; val y = b.items[i]
                if (x.key != y.key || x.id != y.id || x.title != y.title || x.text != y.text ||
                    x.playing != y.playing || x.durMs != y.durMs ||
                    x.progressPct != y.progressPct || x.call != y.call ||
                    x.paused != y.paused || x.pauseAction?.label != y.pauseAction?.label ||
                    x.actions.size != y.actions.size || x.art !== y.art
                ) return false
            }
            return true
        }

        // ---- 动画 ----
        /** 3.1.1：外部要求展开（如电流异常提醒）。弹出动画未结束时先记下，落位后再展开。 */
        fun expandExternal() {
            if (!shown || closing) {
                pendingExpand = true
                return
            }
            pendingExpand = false
            expand()
        }

        private fun expand() {
            if (closing) return
            if (!shown) {
                pendingExpand = true
                return
            }
            if (isExpanded) return
            isExpanded = true
            scroll = 0f
            swipeItem = null
            swipeDx = 0f
            // 先放大窗口再跑形变动画：胶囊在整宽里居中，位置不会跳
            windowUp = false
            windowExpanded = true
            notifyWindowBounds()
            animateTo(1f)
            armCollapse()
            invalidate()
        }

        fun collapseNow() {
            collapse()
        }

        private fun collapse() {
            if (closing) return
            if (!isExpanded && p == 0f) return
            isExpanded = false
            removeCallbacks(collapseTick)
            removeCallbacks(longPressRun)
            removeCallbacks(rowLongRun)
            swipeItem = null
            swipeDx = 0f
            animateTo(0f)
        }

        private fun animateTo(target: Float) {
            // 3.1.2：不再用 ValueAnimator（真机上会被首帧/系统倍率吞掉）。
            // 形变由 drawAll 用 uptimeMillis 逐帧推进：展开 320ms 轻回弹，收起 240ms 缓入缓出。
            shapeFrom = p
            shapeTo = target
            shapeStartMs = 0L
            shapeDurMs = (if (target > shapeFrom) SHAPE_OPEN_MS else SHAPE_CLOSE_MS).toInt()
            shapeAnimating = true
            postInvalidateOnAnimation()
        }

        private fun easeOutCubic(t: Float): Float {
            val u = 1f - t
            return 1f - u * u * u
        }

        private fun easeInOutCubic(t: Float): Float {
            return if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f
        }

        /** 轻微冲过头再落位（展开时 p 最多约 1.035），苹果式弹性。 */
        private fun easeOutBack(t: Float, s: Float = 1.15f): Float {
            val u = t - 1f
            return 1f + (s + 1f) * u * u * u + s * u * u
        }

        private fun advanceShape(now: Long) {
            if (!shapeAnimating) return
            if (shapeStartMs == 0L) shapeStartMs = now
            val raw = ((now - shapeStartMs).toFloat() / shapeDurMs).coerceIn(0f, 1f)
            if (shapeTo >= shapeFrom) {
                p = shapeFrom + (shapeTo - shapeFrom) * easeOutBack(raw)
            } else {
                p = shapeFrom + (shapeTo - shapeFrom) * easeInOutCubic(raw)
            }
            if (raw >= 1f) {
                shapeAnimating = false
                p = shapeTo
                if (shapeTo < 1f) {
                    scroll = 0f
                    swipeItem = null
                    swipeDx = 0f
                    if (!closing && shown && windowExpanded) {
                        windowExpanded = false
                        notifyWindowBounds()
                    }
                }
            }
        }

        private fun pressTo(down: Boolean) {
            pressFrom = pressK
            pressTo = if (down) 0.955f else 1f
            pressStartMs = 0L
            pressDurMs = PRESS_MS.toInt()
            pressAnimating = true
            postInvalidateOnAnimation()
        }

        private fun advancePress(now: Long) {
            if (!pressAnimating) return
            if (pressStartMs == 0L) pressStartMs = now
            val raw = ((now - pressStartMs).toFloat() / pressDurMs).coerceIn(0f, 1f)
            pressK = pressFrom + (pressTo - pressFrom) * easeOutCubic(raw)
            if (raw >= 1f) {
                pressAnimating = false
                pressK = pressTo
            }
        }

        private val collapseTick = Runnable {
            if (isExpanded && !touchActive) collapse()
        }

        private fun armCollapse() {
            removeCallbacks(collapseTick)
            // 电流异常提醒保持展开，等用户明确点「知道了 / 立即关闭」；其他卡片 10 秒自动收起
            if (model?.alert != null) return
            val delay = if (model?.charging == true || model?.fullNotice == true) 3000L else 10000L
            postDelayed(collapseTick, delay)
        }

        private val longPressRun = Runnable {
            if (compactPause) return@Runnable
            if (!touchActive || moved || longFired || isExpanded) return@Runnable
            val hero = model?.items?.firstOrNull() ?: return@Runnable
            longFired = true
            try {
                hero.onOpen()
            } catch (_: Throwable) {
            }
        }

        private val rowLongRun = Runnable {
            if (model?.swipeDelete != true) return@Runnable
            if (!touchActive || moved || longFired || !isExpanded) return@Runnable
            val it = rowPressItem ?: return@Runnable
            longFired = true
            try {
                it.onDismiss()
            } catch (_: Throwable) {
            }
        }

        private val swipeOutRun = Runnable {
            val it = swipeItem
            swipeItem = null
            swipeDx = 0f
            if (it != null) {
                try {
                    it.onDismiss()
                } catch (_: Throwable) {
                }
            }
            invalidate()
        }

        // ---- 触摸 ----
        private fun inCompact(x: Float, y: Float): Boolean {
            val m = model ?: return false
            val cw = compactWidth(m)
            val ch = dp(COMPACT_H)
            val left = (width - cw) / 2f
            return x >= left - dp(6f) && x <= left + cw + dp(6f) && y >= -dp(2f) && y <= ch + dp(6f)
        }

        private fun hitAt(x: Float, y: Float): Hit? {
            val hs = plan?.hits ?: return null
            for (i in hs.indices.reversed()) {
                val h = hs[i]
                if (h.contains(x, y)) return h
            }
            return null
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            try {
                return handleTouch(ev)
            } catch (_: Throwable) {
                return true
            }
        }

        private fun handleTouch(ev: MotionEvent): Boolean {
            // 弹出/收回/形变/充电动画期间不抢触摸，避免临时贴顶/加高的窗口吞掉手势
            if (!shown || closing || shapeAnimating || chargeFxMode != 0) return false
            val m = model ?: return false
            val pl = plan ?: return false
            val w = width.toFloat()
            val x = ev.x
            val y = ev.y
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!isExpanded) {
                        if (!inCompact(x, y)) return false
                        touchActive = true
                        moved = false
                        longFired = false
                        downX = x
                        downY = y
                        downT = SystemClock.uptimeMillis()
                        compactPause = compactPauseHit(m, x, y)
                        pressTo(true)
                        removeCallbacks(longPressRun)
                        if (!compactPause) postDelayed(longPressRun, 430L)
                        return true
                    }
                    if (x < 0f || y < 0f || x > w || y > pl.expH) return false
                    touchActive = true
                    moved = false
                    longFired = false
                    downX = x
                    downY = y
                    downT = SystemClock.uptimeMillis()
                    downScroll = scroll
                    downHit = hitAt(x, y + scroll)
                    removeCallbacks(collapseTick)
                    removeCallbacks(rowLongRun)
                    rowPressItem = when (downHit?.kind) {
                        KIND_ROW -> downHit?.arg as? Item
                        KIND_OPEN -> downHit?.arg as? Item
                        else -> null
                    }
                    if (rowPressItem != null) postDelayed(rowLongRun, 480L)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!touchActive) return false
                    val dx = x - downX
                    val dy = y - downY
                    if (abs(dx) > dp(8f) || abs(dy) > dp(8f)) moved = true
                    if (!isExpanded) {
                        if (moved) {
                            removeCallbacks(longPressRun)
                            pressTo(false)
                        }
                        return true
                    }
                    if (!moved) return true
                    val item = rowPressItem
                    if (item != null && m.swipeDelete && abs(dx) > abs(dy) * 1.3f) {
                        // 横向滑：把这一行甩出岛（只从岛上移除，通知栏不动）
                        removeCallbacks(rowLongRun)
                        swipeItem = item
                        swipeDx = dx
                    } else if (abs(dy) >= abs(dx)) {
                        if (swipeItem != null) {
                            swipeItem = null
                            swipeDx = 0f
                        }
                        if (pl.maxScroll > 0f) {
                            scroll = (downScroll - dy).coerceIn(0f, pl.maxScroll)
                        }
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!touchActive) return false
                    touchActive = false
                    removeCallbacks(longPressRun)
                    removeCallbacks(rowLongRun)
                    if (!isExpanded) {
                        pressTo(false)
                        if (ev.actionMasked == MotionEvent.ACTION_UP && !longFired && !moved) {
                            if (compactPause) {
                                try {
                                    m.items.firstOrNull()?.pauseAction?.onClick?.invoke()
                                } catch (_: Throwable) {
                                }
                            } else {
                                expand()
                            }
                        }
                        compactPause = false
                        return true
                    }
                    val item = swipeItem
                    if (item != null) {
                        if (ev.actionMasked == MotionEvent.ACTION_UP && abs(swipeDx) > w * 0.26f) {
                            val dir = if (swipeDx > 0f) 1f else -1f
                            swipeDx = dir * w * 0.9f
                            invalidate()
                            removeCallbacks(swipeOutRun)
                            postDelayed(swipeOutRun, 130L)
                        } else {
                            swipeItem = null
                            swipeDx = 0f
                            invalidate()
                        }
                        armCollapse()
                        return true
                    }
                    if (ev.actionMasked == MotionEvent.ACTION_UP && !moved && !longFired &&
                        SystemClock.uptimeMillis() - downT < 650L
                    ) {
                        when (downHit?.kind) {
                            KIND_CTRL -> {
                                val which = downHit?.arg as? Int ?: 1
                                try {
                                    pl.hero?.onMediaControl?.invoke(which)
                                } catch (_: Throwable) {
                                }
                            }
                            KIND_ACTION -> {
                                val act = downHit?.arg as? Action
                                try {
                                    act?.onClick?.invoke()
                                } catch (_: Throwable) {
                                }
                                armCollapse()
                                return true
                            }
                            KIND_ROW -> {
                                try {
                                    (downHit?.arg as? Item)?.onOpen?.invoke()
                                } catch (_: Throwable) {
                                }
                                armCollapse()
                                return true
                            }
                            KIND_OPEN -> {
                                try {
                                    (downHit?.arg as? Item)?.onOpen?.invoke()
                                } catch (_: Throwable) {
                                }
                                armCollapse()
                                return true
                            }
                            KIND_CHARGE -> {
                                try {
                                    m.onChargeDismiss?.invoke()
                                } catch (_: Throwable) {
                                }
                                collapse()
                                return true
                            }
                            KIND_ALERT_OK -> {
                                try {
                                    m.alert?.onDismiss?.invoke()
                                } catch (_: Throwable) {
                                }
                                return true
                            }
                            KIND_ALERT_CLOSE -> {
                                try {
                                    m.alert?.onCloseAggressive?.invoke()
                                } catch (_: Throwable) {
                                }
                                return true
                            }
                            else -> collapse()
                        }
                    }
                    if (isExpanded) armCollapse()
                    return true
                }
            }
            return false
        }

        // ---- 绘制 ----
        override fun onDraw(canvas: Canvas) {
            try {
                drawAll(canvas)
            } catch (t: Throwable) {
                val now = SystemClock.uptimeMillis()
                if (now - drawErrAt > 5_000L) {
                    drawErrAt = now
                    IslandUi.log("drawAll ${t.javaClass.simpleName}: ${t.message}")
                }
            }
        }

        private fun drawAll(canvas: Canvas) {
            applyThemePaints()
            val m = model ?: return
            val pl = plan ?: return
            val w = width.toFloat()
            if (w <= 0f || height <= 0f) return
            val now = SystemClock.uptimeMillis()

            // 3.1.2：弹出 / 收回动画期间走专门的形态绘制（圆点落下、两侧收紧、圆点收回）
            if (closing) {
                drawClosing(canvas, now)
                return
            }
            if (!shown) {
                drawIntro(canvas, m, pl, now)
                return
            }
            // 2026-12-26：正在充电 → 已充满 的快速切换动画
            if (chargeFxMode != 0) {
                drawChargeSwap(canvas, now)
                return
            }

            // 内部形变（展开/收起）与按压反馈也由同一套逐帧时钟推进
            advanceShape(now)
            advancePress(now)
            val pp = p.coerceIn(0f, 1.06f)
            val cw = compactWidth(m)
            val ch = dp(COMPACT_H)
            val cLeft = (w - cw) / 2f
            val eW = w
            val eH = pl.expH

            // 形状插值：胶囊 → 大圆角卡片
            val q = pp.coerceIn(0f, 1f)
            val left = cLeft + (0f - cLeft) * q
            val right = cLeft + cw + (eW - cLeft - cw) * q
            val top = 0f
            val bottom = ch + (eH - ch) * q
            val rad = ch / 2f + (dp(EXPANDED_RADIUS) - ch / 2f) * q
            tmpRect.set(left, top, right, bottom)

            canvas.save()
            if (pressK != 1f) {
                canvas.scale(pressK, pressK, tmpRect.centerX(), tmpRect.centerY())
            }

            drawGlassMaterial(canvas, tmpRect, rad, w, height.toFloat(), baseTopPx)

            // ② 内容（裁进形状里）
            canvas.save()
            canvas.clipPath(pillPath)
            if (q < 0.46f) {
                val a = (1f - q / 0.46f).coerceIn(0f, 1f)
                if (a > 0.01f) {
                    canvas.save()
                    canvas.translate(cLeft, 0f)
                    val k = 1f - 0.10f * (q / 0.46f)
                    canvas.scale(k, k, cw / 2f, ch / 2f)
                    canvas.saveLayerAlpha(null, (255 * a).toInt().coerceIn(0, 255))
                    drawCompact(canvas, m, cw, ch)
                    canvas.restore()
                    canvas.restore()
                }
            }
            if (q > 0.36f) {
                val a = ((q - 0.36f) / 0.64f).coerceIn(0f, 1f)
                canvas.save()
                val k = 0.94f + 0.06f * a
                canvas.scale(k, k, w / 2f, 0f)
                canvas.saveLayerAlpha(null, (255 * a).toInt().coerceIn(0, 255))
                drawExpanded(canvas, m, pl, w)
                canvas.restore()
                canvas.restore()
            }
            canvas.restore()
            canvas.restore()

            // ③ 逐帧刷新的场合：播放中的波形/进度、相机黄点呼吸、充电/提醒呼吸、形变动画
            val playing = m.items.any { it.media && it.playing }
            val calling = m.items.any { it.call }
            if (playing || calling || m.camera || m.charging || m.alert != null || animating) {
                postInvalidateOnAnimation()
            }
        }

        /** 统一玻璃材质：深色 / 浅色 / 青音液态玻璃三套呈现共用同一份真实背景模糊图。 */
        private fun drawGlassMaterial(
            canvas: Canvas, rect: RectF, rad: Float, viewW: Float, viewH: Float, screenTop: Float
        ) {
            val light = lightLook
            val qyin = qyinLook
            val gy0 = rect.top
            val gy1 = if (rect.bottom > gy0 + 0.5f) rect.bottom else gy0 + 0.5f
            pillPath.reset()
            pillPath.addRoundRect(rect, rad, rad, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(pillPath)
            val bgb = backdrop
            if (bgb != null && !bgb.isRecycled) {
                if (bdW > 0f && bdH > 0f) {
                    val screenW = resources.displayMetrics.widthPixels.toFloat()
                    val winLeft = (screenW - viewW) / 2f
                    val kx = bgb.width / bdW
                    val ky = bgb.height / bdH
                    val x0 = ((winLeft - bdLeft) * kx).toInt().coerceIn(0, (bgb.width - 1).coerceAtLeast(0))
                    val y0 = ((screenTop - bdTop) * ky).toInt().coerceIn(0, (bgb.height - 1).coerceAtLeast(0))
                    val x1 = ((winLeft - bdLeft + viewW) * kx).toInt().coerceIn(x0 + 1, bgb.width)
                    val y1 = ((screenTop - bdTop + viewH) * ky).toInt().coerceIn(y0 + 1, bgb.height)
                    tmpSrc.set(x0, y0, x1, y1)
                    canvas.drawBitmap(bgb, tmpSrc, RectF(0f, 0f, viewW, viewH), bgPaint)
                } else {
                    canvas.drawBitmap(bgb, null, RectF(0f, 0f, viewW, viewH), bgPaint)
                }
                val cols: IntArray = when {
                    qyin && light -> intArrayOf(
                        android.graphics.Color.argb(0x66, 236, 250, 255),
                        android.graphics.Color.argb(0x55, 172, 224, 255)
                    )
                    qyin -> intArrayOf(
                        android.graphics.Color.argb(0x55, 54, 118, 164),
                        android.graphics.Color.argb(0x66, 10, 30, 56)
                    )
                    light -> intArrayOf(
                        android.graphics.Color.argb(0xDC, 248, 250, 255),
                        android.graphics.Color.argb(0xE6, 232, 237, 246)
                    )
                    else -> intArrayOf(
                        android.graphics.Color.argb(0xD9, 19, 21, 27),
                        android.graphics.Color.argb(0xE6, 8, 9, 12)
                    )
                }
                tintPaint.shader = LinearGradient(0f, gy0, 0f, gy1, cols, null, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, tintPaint)
                if (qyin) {
                    // 青音液态玻璃：斜向青蓝折射高光 + 顶部水珠反光 + 底部淡青透光
                    sheenPaint.shader = LinearGradient(
                        rect.left, gy0, rect.right, gy1,
                        intArrayOf(
                            android.graphics.Color.argb(0x38, 198, 246, 255),
                            android.graphics.Color.argb(0x0D, 255, 255, 255),
                            android.graphics.Color.argb(0x24, 132, 220, 255),
                            android.graphics.Color.argb(0x00, 255, 255, 255)
                        ),
                        floatArrayOf(0f, 0.34f, 0.68f, 1f), Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(rect, sheenPaint)
                    sheenPaint.shader = LinearGradient(
                        0f, gy0, 0f, maxOf(gy0 + 0.5f, gy0 + dp(26f)),
                        android.graphics.Color.argb(0x52, 255, 255, 255),
                        android.graphics.Color.argb(0x00, 255, 255, 255),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(rect, sheenPaint)
                } else {
                    // 顶部高光（只扫过前 30dp），给玻璃一点厚度和弧面感
                    sheenPaint.shader = LinearGradient(
                        0f, gy0, 0f, maxOf(gy0 + 0.5f, gy0 + dp(30f)),
                        ink(0x26), 0x00FFFFFF, Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(rect, sheenPaint)
                }
            } else {
                val matteCols = when {
                    qyin && light -> intArrayOf(
                        android.graphics.Color.argb(0xF2, 224, 245, 255),
                        android.graphics.Color.argb(0xF2, 187, 224, 247)
                    )
                    qyin -> intArrayOf(
                        android.graphics.Color.argb(0xF2, 58, 100, 134),
                        android.graphics.Color.argb(0xF2, 20, 42, 70)
                    )
                    light -> intArrayOf(
                        android.graphics.Color.argb(0xFC, 249, 251, 255),
                        android.graphics.Color.argb(0xFC, 231, 236, 245)
                    )
                    else -> intArrayOf(
                        android.graphics.Color.argb(0xFC, 27, 29, 36),
                        android.graphics.Color.argb(0xFC, 8, 9, 12)
                    )
                }
                mattePaint.shader = LinearGradient(0f, gy0, 0f, gy1, matteCols, null, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, mattePaint)
            }
            canvas.restore()
            // 外沿：深色/浅色是金属描边；青音液态玻璃是清透的青蓝折射边；底部都渐隐避免小白线
            edgePaint.strokeWidth = dp(0.9f)
            edgePaint.shader = LinearGradient(
                0f, gy0, 0f, gy1,
                when {
                    qyin -> intArrayOf(
                        android.graphics.Color.argb(0x99, 220, 250, 255),
                        android.graphics.Color.argb(0x4D, 148, 228, 255),
                        0x00FFFFFF
                    )
                    light -> intArrayOf(
                        android.graphics.Color.argb(0x3D, 20, 28, 44),
                        android.graphics.Color.argb(0x1F, 20, 28, 44),
                        0x00000000
                    )
                    else -> intArrayOf(ink(0x52), ink(0x22), 0x00FFFFFF)
                },
                floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, rad, rad, edgePaint)
            // 内沿
            edgePaint.strokeWidth = dp(0.6f)
            edgePaint.shader = LinearGradient(
                0f, gy0, 0f, gy1,
                when {
                    qyin -> intArrayOf(
                        android.graphics.Color.argb(0x66, 255, 255, 255),
                        android.graphics.Color.argb(0x1F, 255, 255, 255),
                        0x00FFFFFF
                    )
                    light -> intArrayOf(
                        android.graphics.Color.argb(0x1A, 0, 0, 0),
                        android.graphics.Color.argb(0x0D, 0, 0, 0),
                        0x00000000
                    )
                    else -> intArrayOf(ink(0x18), ink(0x08), 0x00FFFFFF)
                },
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
            val inset = dp(1.2f)
            if (rect.width() > inset * 2f + 2f && rect.height() > inset * 2f + 2f) {
                tmpRect2.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                canvas.drawRoundRect(tmpRect2, (rad - inset).coerceAtLeast(0f), (rad - inset).coerceAtLeast(0f), edgePaint)
            }
            edgePaint.shader = null
        }

        /** 弹出：小圆点从屏幕最上方落到胶囊位置 → 展开成胶囊（首帧起表，720ms 完整播放）。 */
        private fun drawIntro(canvas: Canvas, m: Model, pl: Plan, now: Long) {
            if (introStartMs == 0L) introStartMs = now
            val k = ((now - introStartMs).toFloat() / INTRO_MS).coerceIn(0f, 1f)
            introK = k
            if (k >= 1f) {
                finishIntro()
                // 立即补画落位后的胶囊，避免结束帧出现 1 帧空白
                if (!closing && shown) drawAll(canvas)
                return
            }
            val w = width.toFloat()
            val vh = height.toFloat()
            val cw = compactWidth(m)
            val ch = dp(COMPACT_H)
            val dotR = dp(5f)
            val dotD = dotR * 2f
            val startCy = -dotR * 0.3f
            val targetCy = baseTopPx + ch / 2f
            val fallEnd = 0.36f
            if (k < fallEnd) {
                val t = (k / fallEnd).coerceIn(0f, 1f)
                val e = t * t * (3f - 2f * t)
                val cy = startCy + (targetCy - startCy) * e
                tmpRect.set(w / 2f - dotR, cy - dotR, w / 2f + dotR, cy + dotR)
                val a = (k / 0.07f).coerceIn(0f, 1f)
                val layer = canvas.saveLayerAlpha(null, (255 * a).toInt().coerceIn(0, 255))
                drawGlassMaterial(canvas, tmpRect, dotR, w, vh, 0f)
                // 圆点中心点一粒高光，保证在亮/暗背景上都看得见
                dotPaint.color = ink(0xCC).toInt()
                canvas.drawCircle(w / 2f, cy, dp(1.6f) * (0.6f + 0.4f * e), dotPaint)
                canvas.restoreToCount(layer)
            } else {
                val t = ((k - fallEnd) / (1f - fallEnd)).coerceIn(0f, 1f)
                val e = easeOutBack(t, 1.05f).coerceAtLeast(0f)
                val curW = dotD + (cw - dotD) * e
                val curH = dotD + (ch - dotD) * e
                val left = w / 2f - curW / 2f
                val top = targetCy - curH / 2f
                tmpRect.set(left, top, left + curW, top + curH)
                drawGlassMaterial(canvas, tmpRect, curH / 2f, w, vh, 0f)
                if (e > 0.35f) {
                    val a = ((e - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    canvas.save()
                    canvas.clipPath(pillPath)
                    canvas.translate(left, top)
                    canvas.scale(curW / cw, curH / ch)
                    canvas.saveLayerAlpha(null, (255 * a).toInt().coerceIn(0, 255))
                    drawCompact(canvas, m, cw, ch)
                    canvas.restore()
                    canvas.restore()
                }
            }
            if (!closing && !shown) postInvalidateOnAnimation()
        }

        /** 关闭：两侧收紧成小圆点 → 小圆点向上收回屏幕顶并淡出（620ms，首帧起表）。 */
        private fun drawClosing(canvas: Canvas, now: Long) {
            if (closeStartMs == 0L) closeStartMs = now
            val k = ((now - closeStartMs).toFloat() / CLOSE_MS).coerceIn(0f, 1f)
            closeK = k
            if (k >= 1f) {
                finishDismiss()
                return
            }
            val w = dismissW.toFloat().coerceAtLeast(1f)
            val vh = dismissH.toFloat().coerceAtLeast(1f)
            val dotR = dp(5f)
            val cx = w / 2f
            val cy = dismissRect.centerY().coerceAtLeast(dotR + dp(1f))
            val g = (k / 0.58f).coerceIn(0f, 1f)
            val ge = easeInOutCubic(g)
            var left = dismissRect.left + (cx - dotR - dismissRect.left) * ge
            var right = dismissRect.right + (cx + dotR - dismissRect.right) * ge
            var top = dismissRect.top + (cy - dotR - dismissRect.top) * ge
            var bottom = dismissRect.bottom + (cy + dotR - dismissRect.bottom) * ge
            var alpha = 1f
            if (g >= 1f) {
                val t2 = ((k - 0.58f) / 0.42f).coerceIn(0f, 1f)
                val te = t2 * t2 * (3f - 2f * t2)
                val curCy = cy + (-dotR - cy) * te
                left = cx - dotR
                right = cx + dotR
                top = curCy - dotR
                bottom = curCy + dotR
                alpha = (1f - t2 * t2).coerceIn(0f, 1f)
            }
            tmpRect.set(left, top, right, bottom)
            val rad = ((bottom - top) / 2f).coerceAtLeast(0f)
            val layer = if (alpha < 0.995f) canvas.saveLayerAlpha(null, (255 * alpha).toInt().coerceIn(0, 255)) else -1
            drawGlassMaterial(canvas, tmpRect, rad, w, vh, 0f)
            if (layer >= 0) canvas.restoreToCount(layer)
            if (closing) postInvalidateOnAnimation()
        }
        // ---- 充电中 ↔ 已充满 快速切换动画 ----
        /**
         * 正在充电(ID1) → 已充满(ID2)：旧充电胶囊加速向下掉出屏幕，紧接着充满胶囊从屏幕上方快速落下归位。
         * 全程 360ms（旧卡 144ms 下坠 + 新卡 216ms 落入），使用与弹出/收回相同的逐帧时钟。
         */
        private fun drawChargeSwap(canvas: Canvas, now: Long) {
            val m = model ?: return
            val w = width.toFloat()
            val vh = height.toFloat()
            if (w <= 0f || vh <= 0f) return
            if (chargeFxStartMs == 0L) chargeFxStartMs = now
            val k = ((now - chargeFxStartMs).toFloat() / CHARGE_SWAP_MS).coerceIn(0f, 1f)
            val ch = dp(COMPACT_H)
            val drop = chargeFxDropPx()
            val split = 0.40f
            if (k < split) {
                val old = chargeFxOld
                if (old == null) {
                    chargeFxMode = 0
                    chargeFxStartMs = 0L
                    windowUp = false
                    notifyWindowBounds()
                    invalidate()
                    return
                }
                val t = (k / split).coerceIn(0f, 1f)
                val e = t * t                                           // 加速下坠
                val topY = baseTopPx + drop * e
                drawFxCapsule(canvas, old, compactWidth(old), ch, w, vh, topY, 1f - 0.2f * t * t)
            } else {
                val t = ((k - split) / (1f - split)).coerceIn(0f, 1f)
                val e = 1f - (1f - t) * (1f - t) * (1f - t)              // 快速落下后减速
                val startTop = -ch - dp(12f)                            // 屏幕上方完全看不到的位置
                val topY = startTop + (baseTopPx - startTop) * e
                drawFxCapsule(canvas, m, compactWidth(m), ch, w, vh, topY, 1f)
            }
            if (k >= 1f) {
                chargeFxMode = 0
                chargeFxOld = null
                chargeFxStartMs = 0L
                windowUp = false
                notifyWindowBounds()
                invalidate()
            } else {
                postInvalidateOnAnimation()
            }
        }

        private fun drawFxCapsule(
            c: Canvas, m: Model, cw: Float, ch: Float, w: Float, vh: Float, topY: Float, alpha: Float
        ) {
            val left = (w - cw) / 2f
            tmpRect.set(left, topY, left + cw, topY + ch)
            val layer = if (alpha < 0.995f) c.saveLayerAlpha(null, (255f * alpha).toInt().coerceIn(0, 255)) else -1
            drawGlassMaterial(c, tmpRect, ch / 2f, w, ch, topY)
            c.save()
            c.clipPath(pillPath)
            c.translate(left, topY)
            drawCompact(c, m, cw, ch)
            c.restore()
            if (layer >= 0) c.restoreToCount(layer)
        }

        // ---- 紧凑态 ----
        private fun drawCompact(c: Canvas, m: Model, cw: Float, ch: Float) {
            val cy = ch / 2f
            // 电流异常提醒的紧凑态：黄色警告 + 红点呼吸
            if (m.alert != null) {
                drawWarningBadge(c, dp(22f), cy, dp(19f))
                titlePaint.textSize = sp(13.5f)
                c.drawText("电流异常", dp(37f), cy - (titlePaint.fontMetrics.ascent + titlePaint.fontMetrics.descent) / 2f, titlePaint)
                val t = SystemClock.uptimeMillis() / 1000f
                val pulse = 0.5f + 0.5f * sin(t * 3.4f)
                val rx = cw - dp(18f)
                glowPaint.color = 0xFFFF453A.toInt()
                glowPaint.alpha = (60 + 110 * pulse).toInt().coerceIn(0, 255)
                c.drawCircle(rx, cy, dp(6.5f) + dp(1.5f) * pulse, glowPaint)
                dotPaint.color = 0xFFFF453A.toInt()
                c.drawCircle(rx, cy, dp(4.4f), dotPaint)
                return
            }
            // 3.1.2：充满弹窗紧凑态：绿色对勾徽章 + 「已充满电」
            if (m.fullNotice) {
                drawFullCompact(c, m, cw, ch)
                return
            }
            val hero = m.items.firstOrNull()
            if (hero == null) {
                if (m.charging) {
                    drawChargingCompact(c, m, cw, ch)
                    return
                }
                // 仅相机：左侧相机图标 + 右侧呼吸黄点
                drawCameraGlyph(c, dp(12f) + dp(10f), cy, dp(21f), ink(0xEB).toInt())
                drawYellowDot(c, cw - dp(18f), cy, dp(5f))
                return
            }
            if (hero.media) {
                val sz = dp(30f)
                drawRoundMedia(c, hero.art, hero.icon, dp(8f), cy - sz / 2f, sz, dp(9f), hero.title)
            } else {
                val sz = dp(25f)
                val wig = if (hero.call) callWiggleAngle() else 0f
                if (wig != 0f) {
                    c.save()
                    c.rotate(wig, dp(11f) + sz / 2f, cy)
                }
                drawRoundMedia(c, null, hero.icon, dp(11f), cy - sz / 2f, sz, dp(7f), hero.title)
                if (wig != 0f) c.restore()
            }
            var trailRight = cw - dp(13f)
            if (m.camera) {
                drawYellowDot(c, cw - dp(18f), cy, dp(5f))
                trailRight = cw - dp(32f)
            }
            // 充电状态不再塞进带应用/媒体的紧凑胶囊：应用图标固定在左侧，胶囊宽度也不因充电变化
            if (!hero.media && (hero.pauseAction != null || hero.progressPct != null)) {
                // 下载/进度通知：右侧直接放暂停/继续按钮（外圈是进度环）
                drawDownloadControl(c, hero, trailRight - dp(14f), cy, dp(14f))
            } else if (hero.media) {
                drawWaveform(c, trailRight - dp(23f), cy - dp(8f), dp(23f), dp(16f), hero)
            } else {
                val n = m.items.size
                if (n > 1) {
                    val r = dp(9.5f)
                    val cx = trailRight - r
                    chipPaint.color = ink(0x3D)
                    c.drawCircle(cx, cy, r, chipPaint)
                    chipText.textSize = sp(10.5f)
                    chipText.color = ink(0xFF).toInt()
                    val label = if (n > 9) "9+" else n.toString()
                    val base = cy - (chipText.fontMetrics.ascent + chipText.fontMetrics.descent) / 2f
                    c.drawText(label, cx, base, chipText)
                } else {
                    dotPaint.color = if (hero.color != 0) hero.color else ink(0x99).toInt()
                    c.drawCircle(trailRight - dp(4.2f), cy, dp(4.2f), dotPaint)
                }
            }
        }

        /** 下载/进度通知右侧的圆形暂停/继续按钮；外圈按进度填充，暂停时变灰显示播放三角。 */
        private fun drawDownloadControl(c: Canvas, item: Item, cx: Float, cy: Float, r: Float) {
            val pct = (item.progressPct ?: 0f).coerceIn(0f, 1f)
            val canTap = item.pauseAction != null
            val active = !item.paused
            // 圆按钮底
            chipPaint.color = if (item.paused) ink(0x30) else ink(0x38)
            c.drawCircle(cx, cy, r, chipPaint)
            // 进度环轨道 + 进度弧
            chargeStroke.strokeWidth = dp(2.1f)
            chargeStroke.color = ink(0x33)
            c.drawCircle(cx, cy, r - dp(1.2f), chargeStroke)
            if (pct > 0f) {
                chargeStroke.color = if (item.paused) ink(0x99).toInt() else ink(0xFF).toInt()
                tmpRect2.set(cx - r + dp(1.2f), cy - r + dp(1.2f), cx + r - dp(1.2f), cy + r - dp(1.2f))
                c.drawArc(tmpRect2, -90f, 360f * pct, false, chargeStroke)
            }
            if (canTap) {
                drawGlyph(c, if (active) G_PAUSE else G_PLAY, cx, cy, r * 1.05f)
            }
        }

        /** 电话通知图标：每隔约 2.4 秒轻微抖动一下（±7° 衰减，不抢眼）。 */
        private fun callWiggleAngle(): Float {
            val cyc = (SystemClock.uptimeMillis() % 2400L) / 1000f
            if (cyc >= 0.55f) return 0f
            val t = cyc / 0.55f
            val env = sin(t * PI).toFloat().coerceIn(0f, 1f)
            return sin(t * PI.toFloat() * 5f) * 7f * env
        }

        /** 紧凑态下载暂停按钮的圆心（相对整个窗口坐标）。 */
        private fun compactDownloadCenterX(m: Model, cw: Float): Float {
            var trailRight = cw - dp(13f)
            if (m.camera) trailRight = cw - dp(32f)
            return trailRight - dp(14f)
        }

        private fun compactPauseHit(m: Model, xView: Float, yView: Float): Boolean {
            val hero = m.items.firstOrNull() ?: return false
            if (hero.media || hero.pauseAction == null) return false
            val cw = compactWidth(m)
            val cLeft = (width - cw) / 2f
            val cx = cLeft + compactDownloadCenterX(m, cw)
            val cy = dp(COMPACT_H) / 2f
            val dx = xView - cx
            val dy = yView - cy
            return dx * dx + dy * dy <= dp(19f) * dp(19f)
        }

        /** 只有充电（无通知/音乐/相机）时的紧凑胶囊：圆形闪电徽章 + 白色大数字 + 强调色“快充/充电”。 */
        private fun drawChargingCompact(c: Canvas, m: Model, cw: Float, ch: Float) {
            val cy = ch / 2f
            val boost = m.chargeBoost
            val pct = m.batteryPct
            val accent = if (boost) 0xFFFFC857.toInt() else 0xFF30D158.toInt()
            val r = dp(13f)
            val gap = dp(5f)

            titlePaint.textSize = sp(14.5f)
            titlePaint.color = ink(0xFF).toInt()
            val main = if (pct >= 0) "$pct%" else if (boost) "快充中" else "充电中"
            val avail = cw - if (m.camera) dp(22f) else 0f
            val maxText = (avail - 2 * r - dp(8f) - dp(14f)).coerceAtLeast(dp(20f))
            val shown = ellipsize(main, titlePaint, maxText)
            val mw = titlePaint.measureText(shown)
            val tag = if (pct >= 0) (if (boost) "快充" else "充电") else ""
            subPaint.textSize = sp(10.5f)
            val tagW = if (tag.isNotEmpty()) subPaint.measureText(tag) else 0f

            // 整组内容在胶囊内水平居中（有相机黄点时避开右侧黄点）
            val totalW = 2 * r + dp(8f) + mw + if (tagW > 0f) gap + tagW else 0f
            val startX = ((avail - totalW) / 2f).coerceAtLeast(dp(6f))
            val bx = startX + r
            chargeFill.color = (accent and 0x00FFFFFF) or 0x26_000000
            c.drawCircle(bx, cy, r, chargeFill)
            chargeStroke.color = (accent and 0x00FFFFFF) or 0x4D_000000
            chargeStroke.strokeWidth = dp(1.1f)
            c.drawCircle(bx, cy, r - dp(0.5f), chargeStroke)
            drawBolt(c, bx, cy, dp(14f), accent)

            val tx = startX + 2 * r + dp(8f)
            val base = cy - (titlePaint.fontMetrics.ascent + titlePaint.fontMetrics.descent) / 2f
            c.drawText(shown, tx, base, titlePaint)
            if (tagW > 0f) {
                subPaint.color = accent
                c.drawText(tag, tx + mw + gap, base - dp(0.5f), subPaint)
                subPaint.color = ink(0xB3).toInt()
            }
            if (m.camera) drawYellowDot(c, cw - dp(17f), cy, dp(4.8f))
        }

        /** 3.1.2：充满弹窗紧凑态：绿色对勾徽章 + 「已充满电 / 已充满 100%」。 */
        private fun drawFullCompact(c: Canvas, m: Model, cw: Float, ch: Float) {
            val cy = ch / 2f
            val green = 0xFF30D158.toInt()
            val r = dp(13f)
            val bx = dp(13f)
            chargeFill.color = (green and 0x00FFFFFF) or 0x26_000000
            c.drawCircle(bx, cy, r, chargeFill)
            // 白色对勾
            glyphPaint.style = Paint.Style.STROKE
            glyphPaint.color = ink(0xFF).toInt()
            glyphPaint.strokeWidth = dp(1.8f)
            val ck = Path()
            ck.moveTo(bx - r * 0.42f, cy)
            ck.lineTo(bx - r * 0.10f, cy + r * 0.38f)
            ck.lineTo(bx + r * 0.46f, cy - r * 0.36f)
            c.drawPath(ck, glyphPaint)
            glyphPaint.style = Paint.Style.FILL_AND_STROKE
            glyphPaint.color = ink(0xF5).toInt()

            titlePaint.textSize = sp(14.5f)
            titlePaint.color = ink(0xFF).toInt()
            val pct = m.batteryPct
            val main = if (pct >= 0) "已充满 $pct%" else "已充满电"
            val avail = (cw - dp(30f)).coerceAtLeast(dp(20f))
            val shown = ellipsize(main, titlePaint, avail)
            val base = cy - (titlePaint.fontMetrics.ascent + titlePaint.fontMetrics.descent) / 2f
            c.drawText(shown, dp(30f), base, titlePaint)
        }

        /** 3.1.2：充满弹窗展开态：满格环形电量 + 对勾 + 大号电量数字。 */
        private fun drawHeroFull(c: Canvas, m: Model, pl: Plan, w: Float) {
            val padH = dp(18f)
            val y = dp(15f)
            val green = 0xFF30D158.toInt()
            val pct = if (m.batteryPct >= 0) m.batteryPct.coerceIn(0, 100) else 100

            // 左侧：满格圆环 + 中央对勾
            val gx = padH + dp(27f)
            val gy = y + dp(27f)
            val gr = dp(26f)
            chargeStroke.color = (green and 0x00FFFFFF) or 0x26_000000
            chargeStroke.alpha = (24 + 14).coerceIn(0, 255)
            chargeStroke.strokeWidth = dp(7f)
            c.drawCircle(gx, gy, gr - dp(2.2f), chargeStroke)
            chargeFill.color = (green and 0x00FFFFFF) or 0x12_000000
            c.drawCircle(gx, gy, gr - dp(3.2f), chargeFill)
            chargeStroke.color = green
            tmpRect2.set(gx - gr, gy - gr, gx + gr, gy + gr)
            c.drawArc(tmpRect2, -90f, 360f * (pct / 100f), false, chargeStroke)
            glyphPaint.style = Paint.Style.STROKE
            glyphPaint.color = ink(0xFF).toInt()
            glyphPaint.strokeWidth = dp(2.4f)
            val ck = Path()
            ck.moveTo(gx - gr * 0.40f, gy)
            ck.lineTo(gx - gr * 0.08f, gy + gr * 0.36f)
            ck.lineTo(gx + gr * 0.44f, gy - gr * 0.34f)
            c.drawPath(ck, glyphPaint)
            glyphPaint.style = Paint.Style.FILL_AND_STROKE
            glyphPaint.color = ink(0xF5).toInt()

            // 右侧：小标签 + 大号电量数字 + 「已充满电」徽标
            val tx = padH + dp(54f) + dp(14f)
            subPaint.textSize = sp(11.5f)
            subPaint.color = ink(0x99).toInt()
            c.drawText("充电状态", tx, y + dp(12f), subPaint)
            subPaint.color = ink(0xB3).toInt()

            titlePaint.color = ink(0xFF).toInt()
            val big = "$pct%"
            boldPaint.textSize = sp(31f)
            c.drawText(big, tx, y + dp(46f), boldPaint)
            val bigW = boldPaint.measureText(big)

            val label = "已充满电"
            chipText.textSize = sp(10.5f)
            val bw2 = chipText.measureText(label) + dp(17f)
            val bh2 = dp(21f)
            val bl = tx + bigW + dp(8f)
            if (bl + bw2 <= w - padH) {
                val btop = y + dp(26f)
                chipPaint.color = (green and 0x00FFFFFF) or 0x26_000000
                tmpRect2.set(bl, btop, bl + bw2, btop + bh2)
                c.drawRoundRect(tmpRect2, bh2 / 2f, bh2 / 2f, chipPaint)
                chipText.color = green
                val base = btop + bh2 / 2f - (chipText.fontMetrics.ascent + chipText.fontMetrics.descent) / 2f
                c.drawText(label, bl + bw2 / 2f, base, chipText)
                chipText.color = ink(0xFF).toInt()
            }

            // 底部：满格渐变条
            val bl2 = padH
            val br2 = w - padH
            val by = y + dp(67f)
            val bh = dp(5f)
            tmpRect2.set(bl2, by, br2, by + bh)
            trackPaint.color = ink(0x24)
            c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, trackPaint)
            barPaint.shader = LinearGradient(
                bl2, 0f, br2, 0f,
                intArrayOf(0xFF7BF0A6.toInt(), green),
                null, Shader.TileMode.CLAMP
            )
            c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, barPaint)
            barPaint.shader = null
            trackPaint.color = ink(0x3D)
        }

        /** 小电池充电图标：普通 = 绿色电池 + 闪电；快充 = 金色电池 + 闪电。 */
        private fun drawBatteryGlyph(c: Canvas, cx: Float, cy: Float, h: Float, pct: Int, boost: Boolean) {
            val col = if (boost) 0xFFFFC53D.toInt() else 0xFF34DE83.toInt()
            val bw = h * 1.60f
            val bodyW = bw * 0.88f
            val left = cx - bw / 2f
            val top = cy - h / 2f
            val right = left + bodyW
            val bottom = cy + h / 2f
            tmpRect2.set(left, top, right, bottom)
            val rad = h * 0.27f
            chargeStroke.color = col
            chargeStroke.strokeWidth = dp(1.8f)
            c.drawRoundRect(tmpRect2, rad, rad, chargeStroke)
            // 电池正极帽
            chargeFill.color = col
            tmpRect2.set(right + dp(1f), cy - h * 0.18f, right + dp(2.8f), cy + h * 0.18f)
            c.drawRoundRect(tmpRect2, dp(1f), dp(1f), chargeFill)
            // 内部电量填充
            val p = if (pct < 0) 100 else pct.coerceIn(0, 100)
            if (p > 0) {
                val pad = dp(2.4f)
                val innerL = left + pad
                val innerR = right - pad
                val innerW = ((innerR - innerL).coerceAtLeast(0f)) * (p / 100f)
                if (innerW > 0.5f) {
                    chargeFill.color = (col and 0x00FFFFFF) or 0x90000000.toInt()
                    tmpRect2.set(innerL, top + pad, innerL + innerW, bottom - pad)
                    c.drawRoundRect(tmpRect2, rad * 0.55f, rad * 0.55f, chargeFill)
                }
            }
            drawBolt(c, cx - dp(0.5f), cy, h * 0.62f, col)
        }

        private fun drawBolt(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
            val s = size / 2f
            val p = Path()
            p.moveTo(cx + s * 0.26f, cy - s)
            p.lineTo(cx - s * 0.58f, cy + s * 0.10f)
            p.lineTo(cx - s * 0.06f, cy + s * 0.10f)
            p.lineTo(cx - s * 0.26f, cy + s)
            p.lineTo(cx + s * 0.58f, cy - s * 0.12f)
            p.lineTo(cx + s * 0.06f, cy - s * 0.12f)
            p.close()
            glyphPaint.style = Paint.Style.FILL
            glyphPaint.color = color
            c.drawPath(p, glyphPaint)
            glyphPaint.style = Paint.Style.FILL_AND_STROKE
            glyphPaint.color = ink(0xF5).toInt()
        }

        private fun drawWarningBadge(c: Canvas, cx: Float, cy: Float, size: Float) {
            val p = Path()
            val r = size / 2f
            p.moveTo(cx, cy - r * 0.92f)
            p.lineTo(cx + r * 0.95f, cy + r * 0.78f)
            p.lineTo(cx - r * 0.95f, cy + r * 0.78f)
            p.close()
            chargeStroke.color = 0xFFFFB020.toInt()
            chargeFill.color = 0x33FFB020
            val rad = dp(2.2f)
            // 圆角三角：先描边再填充
            c.drawPath(p, chargeFill)
            chargeStroke.strokeWidth = dp(2f)
            c.drawPath(p, chargeStroke)
            chargeStroke.strokeWidth = dp(1.8f)
            chargeStroke.color = 0xFFFFD98A.toInt()
            val exX = cx
            c.drawLine(exX, cy - r * 0.28f, exX, cy + r * 0.24f, chargeStroke)
            c.drawPoint(exX, cy + r * 0.50f, chargeStroke)
        }

        private fun drawChargingStrip(c: Canvas, m: Model, w: Float, r: Row) {
            val padH = dp(18f)
            val cy = r.top + r.h / 2f
            val boost = m.chargeBoost
            val accent = if (boost) 0xFFFFC857.toInt() else 0xFF30D158.toInt()
            // 小号圆形闪电徽标
            val br = dp(8.4f)
            val bx = padH + br
            chargeFill.color = (accent and 0x00FFFFFF) or 0x26_000000
            c.drawCircle(bx, cy, br, chargeFill)
            drawBolt(c, bx, cy, dp(9.5f), accent)
            val pct = if (m.batteryPct >= 0) "${m.batteryPct}%" else ""
            val label = when {
                boost && pct.isNotEmpty() -> "非系统快充 · $pct"
                boost -> "非系统快充"
                pct.isNotEmpty() -> "正在充电 · $pct"
                else -> "正在充电"
            }
            subPaint.textSize = sp(12.5f)
            subPaint.color = ink(0xD9).toInt()
            c.drawText(
                ellipsize(label, subPaint, w - padH * 2f - dp(22f)),
                padH + dp(23f),
                cy - (subPaint.fontMetrics.ascent + subPaint.fontMetrics.descent) / 2f,
                subPaint
            )
            subPaint.color = ink(0xB3).toInt()
        }

        private fun drawHeroCharging(c: Canvas, m: Model, pl: Plan, w: Float) {
            val padH = dp(18f)
            val y = dp(15f)
            val boost = m.chargeBoost
            val accent = if (boost) 0xFFFFC857.toInt() else 0xFF30D158.toInt()
            val pct = m.batteryPct
            val p = if (pct < 0) 100 else pct.coerceIn(0, 100)

            // 左侧：细描边环形电量表 + 中央闪电；去掉旧版笨重的大号电池轮廓
            val gx = padH + dp(27f)
            val gy = y + dp(27f)
            val gr = dp(26f)
            // 柔和外晕（随呼吸轻微明暗）
            val pulse = 0.5f + 0.5f * sin(SystemClock.uptimeMillis() / 1000f * 2.1f)
            chargeStroke.color = (accent and 0x00FFFFFF) or 0x26_000000
            chargeStroke.alpha = (24 + (14 * pulse).toInt()).coerceIn(0, 255)
            chargeStroke.strokeWidth = dp(7f)
            c.drawCircle(gx, gy, gr - dp(2.2f), chargeStroke)
            chargeFill.color = (accent and 0x00FFFFFF) or 0x12_000000
            c.drawCircle(gx, gy, gr - dp(3.2f), chargeFill)
            // 轨道
            chargeStroke.color = ink(0x26)
            chargeStroke.strokeWidth = dp(4.4f)
            c.drawCircle(gx, gy, gr, chargeStroke)
            // 进度弧（12 点方向开始，圆头）
            if (p > 0) {
                chargeStroke.color = accent
                tmpRect2.set(gx - gr, gy - gr, gx + gr, gy + gr)
                c.drawArc(tmpRect2, -90f, 360f * (p / 100f), false, chargeStroke)
            }
            drawBolt(c, gx, gy, dp(22f), accent)

            // 右侧：小标签 + 大号电量数字 + 快充/标准充电胶囊徽标
            val tx = padH + dp(54f) + dp(14f)
            subPaint.textSize = sp(11.5f)
            subPaint.color = ink(0x99).toInt()
            c.drawText(if (pct >= 0) "当前电量" else "充电状态", tx, y + dp(12f), subPaint)
            subPaint.color = ink(0xB3).toInt()

            titlePaint.color = ink(0xFF).toInt()
            val big = if (pct >= 0) "$pct%" else "充电中"
            boldPaint.textSize = sp(if (pct >= 0) 31f else 22f)
            c.drawText(big, tx, y + dp(46f), boldPaint)
            val bigW = boldPaint.measureText(big)

            val label = if (boost) "非系统快充" else "标准充电"
            chipText.textSize = sp(10.5f)
            val bw2 = chipText.measureText(label) + dp(17f)
            val bh2 = dp(21f)
            val bl = tx + bigW + dp(8f)
            if (bl + bw2 <= w - padH) {
                val btop = y + dp(26f)
                chipPaint.color = (accent and 0x00FFFFFF) or 0x26_000000
                tmpRect2.set(bl, btop, bl + bw2, btop + bh2)
                c.drawRoundRect(tmpRect2, bh2 / 2f, bh2 / 2f, chipPaint)
                chipText.color = accent
                val base = btop + bh2 / 2f - (chipText.fontMetrics.ascent + chipText.fontMetrics.descent) / 2f
                c.drawText(label, bl + bw2 / 2f, base, chipText)
                chipText.color = ink(0xFF).toInt()
            }

            // 底部：一根渐变充能进度条，干净利落
            val bl2 = padH
            val br2 = w - padH
            val by = y + dp(67f)
            val bh = dp(5f)
            tmpRect2.set(bl2, by, br2, by + bh)
            trackPaint.color = ink(0x24)
            c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, trackPaint)
            if (p > 0) {
                val fillR = bl2 + ((br2 - bl2) * (p / 100f)).coerceAtLeast(dp(5f))
                tmpRect2.set(bl2, by, fillR, by + bh)
                barPaint.shader = LinearGradient(
                    bl2, 0f, fillR, 0f,
                    intArrayOf(if (boost) 0xFFFFE39A.toInt() else 0xFF7BF0A6.toInt(), accent),
                    null, Shader.TileMode.CLAMP
                )
                c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, barPaint)
                barPaint.shader = null
            }
            trackPaint.color = ink(0x3D)
            if (m.camera) drawYellowDot(c, w - padH - dp(4.5f), y + dp(7f), dp(4.5f))
        }

        private fun drawHeroAlert(c: Canvas, m: Model, pl: Plan, w: Float) {
            val alert = m.alert ?: return
            val padH = dp(18f)
            val y = dp(15f)
            drawWarningBadge(c, padH + dp(9f), y + dp(10f), dp(22f))
            titlePaint.textSize = sp(16.5f)
            c.drawText(ellipsize(alert.title, titlePaint, w - padH * 2f - dp(30f)), padH + dp(28f), y + dp(17f), titlePaint)
            pl.heroBody?.let { lay ->
                c.save()
                c.translate(padH, pl.heroBodyTop)
                lay.draw(c)
                c.restore()
            }
            val by = pl.heroBodyTop + (pl.heroBody?.height ?: 0) + dp(18f)
            val bh = dp(36f)
            val gap = dp(8f)
            val mid = w / 2f
            // 「知道了」：玻璃次要按钮
            tmpRect2.set(padH, by, mid - gap / 2f, by + bh)
            chipPaint.color = ink(0x22)
            c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, chipPaint)
            chipText.textSize = sp(13.5f)
            chipText.color = ink(0xFF).toInt()
            var base = by + bh / 2f - (chipText.fontMetrics.ascent + chipText.fontMetrics.descent) / 2f
            c.drawText("知道了", (padH + mid - gap / 2f) / 2f, base, chipText)
            // 「立即关闭」：红色强调按钮
            tmpRect2.set(mid + gap / 2f, by, w - padH, by + bh)
            chipPaint.color = 0xFFE5484D.toInt()
            c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, chipPaint)
            chipText.color = ink(0xFF).toInt()
            c.drawText("立即关闭", (mid + gap / 2f + w - padH) / 2f, base, chipText)
        }
        private fun drawRoundMedia(
            c: Canvas, art: Bitmap?, icon: Drawable?, x: Float, y: Float, sz: Float,
            radius: Float, fallbackTitle: String
        ) {
            c.save()
            tmpRect2.set(x, y, x + sz, y + sz)
            val clip = Path()
            clip.addRoundRect(tmpRect2, radius, radius, Path.Direction.CW)
            c.clipPath(clip)
            var drawn = false
            if (art != null && !art.isRecycled) {
                c.drawBitmap(art, null, tmpRect2, bgPaint)
                drawn = true
            }
            if (!drawn && icon != null) {
                try {
                    icon.setBounds(x.toInt(), y.toInt(), (x + sz).toInt(), (y + sz).toInt())
                    icon.draw(c)
                    drawn = true
                } catch (_: Throwable) {
                }
            }
            if (!drawn) {
                c.drawColor(ink(0x33))
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ink(0xCC).toInt()
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    textSize = sz * 0.46f
                }
                val ch0 = fallbackTitle.trim().firstOrNull()?.toString() ?: "?"
                val base = y + sz / 2f - (tp.fontMetrics.ascent + tp.fontMetrics.descent) / 2f
                c.drawText(ch0, x + sz / 2f, base, tp)
            }
            c.restore()
        }

        private fun drawWaveform(c: Canvas, x: Float, y: Float, w: Float, h: Float, item: Item) {
            val n = 4
            val barW = dp(2.6f)
            val gap = (w - n * barW) / (n - 1).coerceAtLeast(1)
            val t = SystemClock.uptimeMillis() / 1000f
            val frac = floatArrayOf(0.46f, 0.96f, 0.68f, 0.40f)
            barPaint.color = ink(0xF2).toInt()
            for (i in 0 until n) {
                val f = if (item.playing) {
                    val sp0 = 2.2f + i * 0.55f
                    val ph = i * 1.37f
                    (0.30f + 0.70f * abs(sin(t * sp0 + ph))).coerceIn(0.22f, 1f)
                } else {
                    frac[i]
                }
                val bh = (h * f).coerceAtLeast(dp(2.6f))
                val bx = x + i * (barW + gap)
                val by = y + (h - bh) / 2f
                tmpRect2.set(bx, by, bx + barW, by + bh)
                c.drawRoundRect(tmpRect2, barW / 2f, barW / 2f, barPaint)
            }
        }

        private fun drawYellowDot(c: Canvas, cx: Float, cy: Float, r: Float) {
            val t = SystemClock.uptimeMillis() / 1000f
            val pulse = 0.5f + 0.5f * sin(t * 2.8f)
            glowPaint.color = 0xFFFFD60A.toInt()
            glowPaint.alpha = (60 + 95 * pulse).toInt().coerceIn(0, 255)
            c.drawCircle(cx, cy, r * (1.85f + 0.4f * pulse), glowPaint)
            dotPaint.color = 0xFFFFD60A.toInt()
            c.drawCircle(cx, cy, r, dotPaint)
            c.drawCircle(cx - r * 0.3f, cy - r * 0.3f, r * 0.30f, hiPaint)
        }

        // ---- 展开态 ----
        private fun drawExpanded(c: Canvas, m: Model, pl: Plan, w: Float) {
            c.save()
            c.translate(0f, -scroll)
            // 行与行之间的细分隔线
            if (pl.rows.isNotEmpty() && pl.heroKind != 0) {
                val y = pl.rows[0].top - dp(1f)
                faintPaint.color = ink(0x1F)
                c.drawRect(dp(18f), y, w - dp(18f), y + dp(0.8f).coerceAtLeast(1f), faintPaint)
            }
            when (pl.heroKind) {
                1 -> drawHeroMedia(c, pl, w)
                2 -> drawHeroNoti(c, pl, w)
                3 -> drawHeroCamera(c, m, pl, w)
                4 -> drawHeroCharging(c, m, pl, w)
                5 -> drawHeroAlert(c, m, pl, w)
                6 -> drawHeroFull(c, m, pl, w)
            }
            for (r in pl.rows) {
                if (r.charging) drawChargingStrip(c, m, w, r)
                else if (r.camera) drawCameraStrip(c, m, pl, w, r)
                else r.item?.let { drawRow(c, it, pl, w, r) }
            }
            c.restore()
        }

        private fun currentPos(item: Item): Long {
            val dur = item.durMs
            if (dur <= 0L) return item.posMs
            var pos = posAnchorMs
            if (item.playing) {
                val dt = SystemClock.elapsedRealtime() - posAnchorAt
                if (dt > 0 && dt < 600_000L) pos += dt
            }
            return pos.coerceIn(0L, dur)
        }

        private fun drawHeroMedia(c: Canvas, pl: Plan, w: Float) {
            val item = pl.hero ?: return
            val padH = dp(18f)
            val y = dp(15f)
            val artSz = dp(52f)
            drawRoundMedia(c, item.art, item.icon, padH, y, artSz, dp(15f), item.title)
            val camOn = model?.camera == true
            val waveX = if (camOn) w - padH - dp(36f) else w - padH - dp(22f)
            drawWaveform(c, waveX, y + dp(4f), dp(22f), dp(16f), item)
            if (camOn) drawYellowDot(c, w - padH - dp(5f), y + dp(10f), dp(4.5f))

            val tx = padH + artSz + dp(12f)
            val tw = w - tx - padH - dp(30f)
            titlePaint.textSize = sp(17f)
            c.drawText(ellipsize(item.title, titlePaint, tw), tx, y + dp(22f), titlePaint)
            subPaint.textSize = sp(13.5f)
            subPaint.color = ink(0xB3).toInt()
            // 网易云等 App 在会话空闲时会把标题和副标题都填成应用名；重复两行“网易云音乐”很廉价，
            // 这种情况改为显示状态（播放中隐藏，暂停时显示“已暂停”）。
            val subRaw = item.text.trim()
            val titleRaw = item.title.trim()
            val subLabel = when {
                subRaw.isEmpty() -> ""
                subRaw == titleRaw -> if (item.playing) "" else "已暂停"
                else -> subRaw
            }
            if (subLabel.isNotEmpty()) c.drawText(ellipsize(subLabel, subPaint, tw), tx, y + dp(41f), subPaint)

            // 进度行
            val py = y + artSz + dp(13f)
            val dur = item.durMs
            val pos = currentPos(item)
            if (dur > 0L) {
                val pct = (pos.toFloat() / dur).coerceIn(0f, 1f)
                val txW = dp(34f)
                faintPaint.color = ink(0xA6).toInt()
                faintPaint.textSize = sp(11f)
                faintPaint.textAlign = Paint.Align.RIGHT
                val base = py + dp(10f)
                c.drawText(ms(pos), padH + txW, base, faintPaint)
                val remain = "-" + ms((dur - pos).coerceAtLeast(0L))
                faintPaint.textAlign = Paint.Align.LEFT
                c.drawText(remain, w - padH - txW, base, faintPaint)
                faintPaint.textAlign = Paint.Align.LEFT
                val bl = padH + txW + dp(8f)
                val br = w - padH - txW - dp(8f)
                val bh = dp(4f)
                val by = py + dp(3.5f)
                tmpRect2.set(bl, by, br, by + bh)
                c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, trackPaint)
                if (pct > 0f) {
                    tmpRect2.set(bl, by, bl + (br - bl) * pct, by + bh)
                    c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, barPaint)
                }
            } else if (item.progressPct != null) {
                val pct = item.progressPct.coerceIn(0f, 1f)
                val bh = dp(4f)
                val by = py + dp(3.5f)
                tmpRect2.set(padH, by, w - padH, by + bh)
                c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, trackPaint)
                tmpRect2.set(padH, by, padH + (w - 2 * padH) * pct, by + bh)
                c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, barPaint)
            }

            // 控制行：上一首 / 播放暂停 / 下一首
            val cy = py + dp(15f) + dp(13f) + dp(22f)
            val playing = item.playing
            drawGlyph(c, G_PREV, w / 2f - dp(64f), cy, dp(22f))
            drawGlyph(c, if (playing) G_PAUSE else G_PLAY, w / 2f, cy, dp(30f))
            drawGlyph(c, G_NEXT, w / 2f + dp(64f), cy, dp(22f))
        }

        private fun drawHeroNoti(c: Canvas, pl: Plan, w: Float) {
            val item = pl.hero ?: return
            val padH = dp(18f)
            val y = dp(15f)
            val iconSz = dp(50f)
            val hasPause = item.pauseAction != null
            if (item.call) {
                val wig = callWiggleAngle()
                if (wig != 0f) {
                    c.save()
                    c.rotate(wig, padH + iconSz / 2f, y + iconSz / 2f)
                }
                drawRoundMedia(c, null, item.icon, padH, y, iconSz, dp(14f), item.title)
                if (wig != 0f) c.restore()
            } else {
                drawRoundMedia(c, null, item.icon, padH, y, iconSz, dp(14f), item.title)
            }
            val tx = padH + iconSz + dp(12f)
            val tw = w - tx - padH - if (hasPause) dp(54f) else 0f
            titlePaint.textSize = sp(17f)
            c.drawText(ellipsize(item.title, titlePaint, tw), tx, y + dp(22f), titlePaint)
            subPaint.textSize = sp(12.5f)
            subPaint.color = ink(0x99).toInt()
            val meta = item.appLabel + " · " + hm.format(Date(item.time))
            c.drawText(ellipsize(meta, subPaint, tw), tx, y + dp(41f), subPaint)

            pl.heroBody?.let { lay ->
                c.save()
                c.translate(padH, pl.heroBodyTop)
                lay.draw(c)
                c.restore()
            }

            // 下载/进度通知：进度条
            if (item.progressPct != null) {
                val pct = item.progressPct.coerceIn(0f, 1f)
                val py = pl.heroProgressY
                val bh = dp(4f)
                tmpRect2.set(padH, py, w - padH, py + bh)
                c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, trackPaint)
                if (pct > 0f) {
                    tmpRect2.set(padH, py, padH + (w - 2 * padH) * pct, py + bh)
                    chargeFill.color = if (item.paused) ink(0x99).toInt() else ink(0xFF).toInt()
                    c.drawRoundRect(tmpRect2, bh / 2f, bh / 2f, chargeFill)
                }
            }

            // 右侧圆形暂停/继续按钮（外圈进度环）
            item.pauseAction?.let {
                val cx = w - padH - dp(22f)
                val cy = y + dp(25f)
                val r = dp(19f)
                chipPaint.color = if (item.paused) ink(0x2E) else ink(0x38)
                c.drawCircle(cx, cy, r, chipPaint)
                chargeStroke.strokeWidth = dp(2.4f)
                chargeStroke.color = ink(0x33)
                c.drawCircle(cx, cy, r - dp(1.5f), chargeStroke)
                val pct = (item.progressPct ?: 0f).coerceIn(0f, 1f)
                if (pct > 0f) {
                    chargeStroke.color = if (item.paused) ink(0x99).toInt() else ink(0xFF).toInt()
                    tmpRect2.set(cx - r + dp(1.5f), cy - r + dp(1.5f), cx + r - dp(1.5f), cy + r - dp(1.5f))
                    c.drawArc(tmpRect2, -90f, 360f * pct, false, chargeStroke)
                }
                drawGlyph(c, if (item.paused) G_PLAY else G_PAUSE, cx, cy, dp(19f))
            }

            if (item.actions.isNotEmpty()) {
                val ap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = sp(12.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }
                val ah = dp(32f)
                var ax = padH
                val ay = pl.heroActionsTop
                item.actions.forEach { act ->
                    val bw = (ap.measureText(act.label) + dp(28f)).coerceAtLeast(dp(64f))
                    tmpRect2.set(ax, ay, ax + bw, ay + ah)
                    chipPaint.color = if (act.destructive) 0xD9FF453A.toInt() else ink(0x2E)
                    c.drawRoundRect(tmpRect2, ah / 2f, ah / 2f, chipPaint)
                    chipText.textSize = sp(12.5f)
                    chipText.color = ink(0xFF).toInt()
                    val base = ay + ah / 2f - (chipText.fontMetrics.ascent + chipText.fontMetrics.descent) / 2f
                    c.drawText(act.label, ax + bw / 2f, base, chipText)
                    ax += bw + dp(8f)
                }
            }
        }

        private fun drawHeroCamera(c: Canvas, m: Model, pl: Plan, w: Float) {
            val padH = dp(18f)
            val y = dp(15f)
            drawYellowDot(c, padH + dp(5f), y + dp(13.5f), dp(5.2f))
            titlePaint.textSize = sp(16.5f)
            titlePaint.color = ink(0xFF).toInt()
            c.drawText("相机正在使用", padH + dp(20f), y + dp(19f), titlePaint)
            subPaint.textSize = sp(12.5f)
            subPaint.color = ink(0x99).toInt()
            c.drawText(
                ellipsize(m.cameraLabel ?: "某个应用正在调用相机", subPaint, w - padH * 2 - dp(52f)),
                padH, y + dp(44f), subPaint
            )
            subPaint.color = ink(0xB3).toInt()
            // 右侧相机徽标
            val cx = w - padH - dp(21f)
            val cy = y + dp(27f)
            chipPaint.color = ink(0x1C)
            c.drawCircle(cx, cy, dp(21f), chipPaint)
            chargeStroke.color = ink(0x2E)
            chargeStroke.strokeWidth = dp(0.9f)
            c.drawCircle(cx, cy, dp(21f), chargeStroke)
            drawCameraGlyph(c, cx, cy, dp(22f), ink(0xF2).toInt())
        }

        private fun drawCameraStrip(c: Canvas, m: Model, pl: Plan, w: Float, r: Row) {
            val padH = dp(18f)
            val cy = r.top + r.h / 2f
            drawYellowDot(c, padH + dp(5f), cy, dp(3.6f))
            subPaint.textSize = sp(12.5f)
            subPaint.color = ink(0xE6).toInt()
            c.drawText("相机正在使用", padH + dp(16f), cy - (subPaint.fontMetrics.ascent + subPaint.fontMetrics.descent) / 2f, subPaint)
            drawCameraGlyph(c, w - padH - dp(9f), cy, dp(16f), ink(0xB3).toInt())
        }

        private fun drawRow(c: Canvas, item: Item, pl: Plan, w: Float, r: Row) {
            val padH = dp(18f)
            val top = r.top
            val dx: Float
            val al: Float
            if (swipeItem === item) {
                dx = swipeDx
                al = (1f - abs(swipeDx) / (w * 1.2f)).coerceIn(0.25f, 1f)
            } else {
                dx = 0f
                al = 1f
            }
            val layer = if (al < 0.999f) c.saveLayerAlpha(null, (255 * al).toInt()) else -1
            c.save()
            c.translate(dx, 0f)
            val iconSz = dp(30f)
            val cy = top + r.h / 2f
            drawRoundMedia(c, null, item.icon, padH, cy - iconSz / 2f, iconSz, dp(9f), item.title)
            val tx = padH + iconSz + dp(11f)
            val tw = w - tx - padH - dp(50f)
            titlePaint.textSize = sp(13.5f)
            c.drawText(ellipsize(item.title, titlePaint, tw), tx, top + dp(20f), titlePaint)
            subPaint.textSize = sp(11.5f)
            subPaint.color = ink(0x99).toInt()
            c.drawText(ellipsize(item.text, subPaint, tw), tx, top + dp(36f), subPaint)
            faintPaint.color = ink(0x80).toInt()
            faintPaint.textSize = sp(10.5f)
            faintPaint.textAlign = Paint.Align.RIGHT
            c.drawText(hm.format(Date(item.time)), w - padH, top + dp(20f), faintPaint)
            faintPaint.textAlign = Paint.Align.LEFT
            if (item.media) {
                drawWaveform(c, w - padH - dp(14f), top + dp(27f), dp(14f), dp(10f), item)
            }
            c.restore()
            if (layer >= 0) c.restoreToCount(layer)
        }

        // ---- 小图标（24 单位网格，自绘路径，风格贴近 iOS 的圆角字形）----
        private fun drawGlyph(c: Canvas, path: Path, cx: Float, cy: Float, size: Float) {
            c.save()
            val k = size / 24f
            c.translate(cx - 12f * k, cy - 12f * k)
            c.scale(k, k)
            c.drawPath(path, glyphPaint)
            c.restore()
        }

        private fun drawCameraGlyph(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
            glyphPaint.color = color
            drawGlyph(c, G_CAMERA, cx, cy, size)
            glyphPaint.color = ink(0xF5).toInt()
        }

        private fun ellipsize(text: String, p: Paint, maxW: Float): String {
            if (maxW <= 0f) return ""
            if (p.measureText(text) <= maxW) return text
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            tp.set(p)
            return TextUtils.ellipsize(text, tp, maxW, TextUtils.TruncateAt.END).toString()
        }

        private fun ms(v: Long): String {
            val sec = (v / 1000L).coerceAtLeast(0L)
            return "%d:%02d".format(Locale.US, sec / 60L, sec % 60L)
        }

    }

    // ------------------------------------------------------------------
    //  背景实时模糊引擎（抓屏 → 高斯模糊 → 回传 Bitmap）
    // ------------------------------------------------------------------
    private class BlurEngine(private val stage: Stage) {

        private var thread: HandlerThread? = null
        private var worker: Handler? = null
        private val main = Handler(Looper.getMainLooper())
        private var failStreak = 0
        private var rs: android.renderscript.RenderScript? = null
        private var script: android.renderscript.ScriptIntrinsicBlur? = null
        private var inAlloc: android.renderscript.Allocation? = null
        private var outAlloc: android.renderscript.Allocation? = null
        private var rsW = 0
        private var rsH = 0
        private var rsBroken = false
        private var generation = 0

        /**
         * ★ 2026-12-19 重写：抓一次屏并模糊，**不改 root.alpha**（原来每 1.1 秒隐藏两帧 → 肉眼一闪一闪）。
         * 调用时机：每次岛弹出前（窗口还没挂上、屏幕上没有岛），所以抓到的就是纯背景。
         * 同一个 HandlerThread 串行执行；用 generation 丢弃已经过期的结果。
         */
        fun capture(a: Application, crop: Rect, outW: Int, outH: Int) {
            if (failStreak >= 4) return
            if (thread == null) {
                try {
                    val t = HandlerThread("mimu-island-blur")
                    t.start()
                    thread = t
                    worker = Handler(t.looper)
                } catch (_: Throwable) {
                    failStreak = 4
                    return
                }
            }
            val wk = worker ?: return
            val gen = ++generation
            try {
                wk.post {
                    var blurred: Bitmap? = null
                    try {
                        val shot = shot(crop, outW, outH)
                        if (shot != null) {
                            val argb = if (shot.config == Bitmap.Config.ARGB_8888) shot
                            else {
                                val cp = Bitmap.createBitmap(shot.width, shot.height, Bitmap.Config.ARGB_8888)
                                Canvas(cp).drawBitmap(shot, 0f, 0f, null)
                                cp
                            }
                            blurred = blur(a, argb)
                        }
                    } catch (t: Throwable) {
                        log("worker ${t.javaClass.simpleName}: ${t.message}")
                    }
                    val res = blurred
                    main.post {
                        if (gen != generation) return@post
                        if (res != null) {
                            failStreak = 0
                            try {
                                stage.setBackdrop(res)
                            } catch (_: Throwable) {
                            }
                        } else {
                            failStreak++
                            if (failStreak == 4) log("抓屏连续失败，退回纯半透明材质")
                        }
                    }
                }
            } catch (t: Throwable) {
                log("capture ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        /**
         * ★ 2026-12-19：同步版本（主线程，只在岛弹出前调一次）。
         * 本机 Android 8.1 上 RenderScript 的 ScriptIntrinsicBlur 静默返回原图（不报错但完全没模糊），
         * 所以这里不再走 RS，直接用自写三次盒式模糊；尺寸约 117x98，耗时毫秒级。
         */
        fun captureNow(a: Application, crop: Rect, outW: Int, outH: Int) {
            try {
                val dm = a.resources.displayMetrics
                val shot = shot(crop, outW, outH, dm.widthPixels, dm.heightPixels)
                if (shot == null) {
                    log("captureNow: shot=null")
                    return
                }
                val argb = if (shot.config == Bitmap.Config.ARGB_8888) shot
                else {
                    val cp = Bitmap.createBitmap(shot.width, shot.height, Bitmap.Config.ARGB_8888)
                    Canvas(cp).drawBitmap(shot, 0f, 0f, null)
                    cp
                }
                val out = Bitmap.createBitmap(argb.width, argb.height, Bitmap.Config.ARGB_8888)
                val px = argb.getPixel(argb.width / 2, argb.height / 2)
                boxBlur(argb, out, 12)
                stage.setBackdrop(out)
                val msg = "captureNow ok ${argb.width}x${argb.height} src=${shot.width}x${shot.height} px=${Integer.toHexString(px)}"
                log(msg)
                android.util.Log.i("MIMUIsland", msg)
            } catch (t: Throwable) {
                log("captureNow ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        fun cancel() {
            generation++
        }

        // ★ 2026-12-19 修正（第三次）：Android 8.1 上 `SurfaceControl.screenshot(int,int)` 返回的是**整屏缩放到参数尺寸**
        //   的图；传 117x98 再按全分辨率坐标裁 → 裁到画布外得到全黑（之前"黑胶囊/透明"的根因）。
        //   正确做法：传整屏尺寸 368x448 拿 1:1 整屏图，再自己 crop + 缩放到 117x98。
        private fun shot(crop: Rect, outW: Int, outH: Int, fullW: Int = 0, fullH: Int = 0): Bitmap? {
            try {
                val cls = Class.forName("android.view.SurfaceControl")
                val INT = java.lang.Integer.TYPE
                val fw = if (fullW > 0) fullW else android.content.res.Resources.getSystem().displayMetrics.widthPixels
                val fh = if (fullH > 0) fullH else android.content.res.Resources.getSystem().displayMetrics.heightPixels
                try {
                    val m = cls.getMethod("screenshot", INT, INT)
                    val b = m.invoke(null, fw, fh) as? Bitmap
                    if (b != null && b.width > 0 && b.height > 0) {
                        android.util.Log.i("MIMUIsland", "shot(i,i) ${b.width}x${b.height} cfg=${b.config}")
                        return scaleCrop(b, crop, outW, outH)
                    }
                } catch (t: Throwable) {
                    android.util.Log.i("MIMUIsland", "shot(i,i) fail ${t.javaClass.simpleName}: ${t.message}")
                }
                try {
                    val m = cls.getMethod("screenshot", Rect::class.java, INT, INT)
                    val b = m.invoke(null, crop, outW, outH) as? Bitmap
                    if (b != null) return b
                } catch (_: Throwable) {
                }
                val m = cls.getMethod("screenshot")
                val b = m.invoke(null) as? Bitmap
                if (b != null) return scaleCrop(b, crop, outW, outH)
            } catch (t: Throwable) {
                android.util.Log.i("MIMUIsland", "shot fail ${t.javaClass.simpleName}: ${t.message}")
            }
            return null
        }

        private fun scaleCrop(full: Bitmap, crop: Rect, outW: Int, outH: Int): Bitmap {
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val cv = Canvas(out)
            cv.drawBitmap(full, crop, Rect(0, 0, outW, outH), bgFilterPaint)
            return out
        }

        private fun blur(a: Application, src: Bitmap): Bitmap {
            val w = src.width
            val h = src.height
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            if (!rsBroken) {
                try {
                    if (script == null || rsW != w || rsH != h) {
                        val r = rs ?: android.renderscript.RenderScript.create(a.applicationContext).also { rs = it }
                        val ia = android.renderscript.Allocation.createFromBitmap(r, src)
                        val oa = android.renderscript.Allocation.createTyped(r, ia.type)
                        val sc = android.renderscript.ScriptIntrinsicBlur.create(r, android.renderscript.Element.U8_4(r))
                        inAlloc = ia
                        outAlloc = oa
                        script = sc
                        rsW = w
                        rsH = h
                    }
                    val sc = script!!
                    sc.setRadius(11f)
                    sc.setInput(inAlloc)
                    sc.forEach(outAlloc)
                    outAlloc!!.copyTo(out)
                    return out
                } catch (t: Throwable) {
                    rsBroken = true
                    log("RenderScript 不可用，改用自写盒式模糊: ${t.message}")
                }
            }
            boxBlur(src, out, 6)
            return out
        }

        /** 无 RenderScript 时的兜底：三次可分离盒式模糊（近似高斯）。 */
        private fun boxBlur(src: Bitmap, dst: Bitmap, radius: Int) {
            val w = src.width
            val h = src.height
            val np = w * h
            val p1 = IntArray(np)
            val p2 = IntArray(np)
            src.getPixels(p1, 0, w, 0, 0, w, h)
            // ★ 2026-12-19：SurfaceControl.screenshot 返回的 Bitmap 像素 alpha 是 0（RGBX 被当成 ARGB），
            //   直接模糊后整张图全透明 → 画上去等于没画，只能透出壁纸原图（看起来像"没模糊"）。
            //   这里强制把 alpha 补成 255，模糊结果才是真正不透明的背景。
            for (i in 0 until np) p1[i] = p1[i] or 0xFF000000.toInt()
            val r = radius.coerceIn(1, 20)
            for (pass in 0 until 3) {
                blurH(p1, p2, w, h, r)
                blurV(p2, p1, w, h, r)
            }
            dst.setPixels(p1, 0, w, 0, 0, w, h)
        }

        private fun blurH(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
            val div = 2 * r + 1
            for (y in 0 until h) {
                val row = y * w
                var a = 0; var rr = 0; var g = 0; var b = 0
                for (i in -r..r) {
                    val c = src[row + i.coerceIn(0, w - 1)]
                    a += (c ushr 24) and 0xFF; rr += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
                }
                for (x in 0 until w) {
                    dst[row + x] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (b / div)
                    val ci = src[row + (x + r + 1).coerceIn(0, w - 1)]
                    val co = src[row + (x - r).coerceIn(0, w - 1)]
                    a += ((ci ushr 24) and 0xFF) - ((co ushr 24) and 0xFF)
                    rr += ((ci shr 16) and 0xFF) - ((co shr 16) and 0xFF)
                    g += ((ci shr 8) and 0xFF) - ((co shr 8) and 0xFF)
                    b += (ci and 0xFF) - (co and 0xFF)
                }
            }
        }

        private fun blurV(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
            val div = 2 * r + 1
            for (x in 0 until w) {
                var a = 0; var rr = 0; var g = 0; var b = 0
                for (i in -r..r) {
                    val c = src[i.coerceIn(0, h - 1) * w + x]
                    a += (c ushr 24) and 0xFF; rr += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
                }
                for (y in 0 until h) {
                    dst[y * w + x] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (b / div)
                    val ci = src[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    val co = src[(y - r).coerceIn(0, h - 1) * w + x]
                    a += ((ci ushr 24) and 0xFF) - ((co ushr 24) and 0xFF)
                    rr += ((ci shr 16) and 0xFF) - ((co shr 16) and 0xFF)
                    g += ((ci shr 8) and 0xFF) - ((co shr 8) and 0xFF)
                    b += (ci and 0xFF) - (co and 0xFF)
                }
            }
        }

        private fun log(s: String) = IslandUi.log("blur: $s")
    }

    // 24×24 单位网格上的图标路径（全部以 12,12 为中心）
    private val G_PLAY: Path = Path().apply {
        moveTo(8.6f, 5.6f); lineTo(18.8f, 12f); lineTo(8.6f, 18.4f); close()
    }
    private val G_PAUSE: Path = Path().apply {
        addRoundRect(RectF(6.2f, 5f, 9.6f, 19f), 1.6f, 1.6f, Path.Direction.CW)
        addRoundRect(RectF(14.4f, 5f, 17.8f, 19f), 1.6f, 1.6f, Path.Direction.CW)
    }
    private val G_PREV: Path = Path().apply {
        addRoundRect(RectF(4.2f, 6f, 6.4f, 18f), 1.1f, 1.1f, Path.Direction.CW)
        moveTo(19.4f, 6.4f); lineTo(9.6f, 12f); lineTo(19.4f, 17.6f); close()
    }
    private val G_NEXT: Path = Path().apply {
        addRoundRect(RectF(17.6f, 6f, 19.8f, 18f), 1.1f, 1.1f, Path.Direction.CW)
        moveTo(4.6f, 6.4f); lineTo(14.4f, 12f); lineTo(4.6f, 17.6f); close()
    }
    private val G_CAMERA: Path = Path().apply {
        addRoundRect(RectF(3f, 7.2f, 21f, 19.2f), 3.2f, 3.2f, Path.Direction.CW)
        moveTo(8.2f, 7.2f); lineTo(9.7f, 4.4f); lineTo(14.3f, 4.4f); lineTo(15.8f, 7.2f); close()
        addCircle(12f, 13.2f, 3.3f, Path.Direction.CCW)
    }

    private val bgFilterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
}