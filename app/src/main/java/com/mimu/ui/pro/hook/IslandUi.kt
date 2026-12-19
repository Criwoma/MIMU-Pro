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
        val onDismiss: () -> Unit
    )

    class Model(
        val items: List<Item>,
        val camera: Boolean,
        val cameraLabel: String?,
        // ★ 2026-12-19：侧滑删除做成开关，默认关闭（贴近原生灵动岛）
        val swipeDelete: Boolean = false
    )

    // 几何（dp）
    private const val COMPACT_H = 42f
    private const val EXPANDED_RADIUS = 42f
    private const val EXPANDED_MAX_DP = 260f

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
            val boxW = (dm.widthPixels - (14 * d).toInt()).coerceAtLeast((220 * d).toInt())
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
            st.onWindowBounds = { w, h ->
                try {
                    IslandWindow.update(w, h)
                } catch (_: Throwable) {
                }
            }
            // ★ 2026-12-19：在窗口还没挂上去（岛还没画出来）时抓一次屏做毛玻璃底；
            //   抓完直接铺上去 —— 不再「先隐身两帧再截图」，彻底去掉每秒一闪。
            if (!wasVisible) st.beginFreshBackdrop(a, boxW, maxH, top)
            st.setModel(model, boxW, maxH)
            val win = st.desiredWindowSize()
            val root = IslandWindow.ensure(a, win.first, win.second, top) ?: return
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

    /** 收起整个岛（没消息 / 关开关 / 下拉通知栏时调用）。 */
    fun hide() {
        visible = false
        try {
            stage?.onHidden()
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

    private class Hit(
        val l: Float, val t: Float, val r: Float, val b: Float,
        val kind: Int, val arg: Any?
    ) {
        fun contains(x: Float, y: Float) = x >= l && x <= r && y >= t && y <= b
    }

    private class Row(val item: Item?, val top: Float, val h: Float, val camera: Boolean)

    private class Plan {
        var heroKind = 0            // 0 空 / 1 媒体 / 2 通知 / 3 仅相机
        var hero: Item? = null
        var heroBody: StaticLayout? = null
        var heroBodyTop = 0f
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
        var onWindowBounds: ((Int, Int) -> Unit)? = null

        /** 当前应该给窗口多大：收起 = 胶囊 + 8dp 边距，展开 = 整宽 x 内容高。 */
        fun desiredWindowSize(): Pair<Int, Int> {
            val compactH = (dp(COMPACT_H) + dp(8f)).toInt()
            val m = model
            if (!windowExpanded || m == null) {
                val cwPx = if (m != null) compactWidth(m) else dp(146f)
                val compactW = (cwPx + dp(16f)).toInt()
                val bw = if (boxW > 0) minOf(compactW, boxW) else compactW
                return bw to compactH
            }
            val expH = plan?.expH?.toInt() ?: boxH
            return boxW to expH.coerceAtLeast(compactH)
        }

        private fun notifyWindowBounds() {
            val s = desiredWindowSize()
            try {
                onWindowBounds?.invoke(s.first, s.second)
            } catch (_: Throwable) {
            }
        }

        private val dd: Float get() = resources.displayMetrics.density
        private fun dp(v: Float) = v * dd
        private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

        // 动画与交互状态
        var isExpanded = false
            private set
        private var p = 0f                    // 0 胶囊 ↔ 1 展开（可被弹簧插值器短暂推过 1）
        private var anim: ValueAnimator? = null
        private var pressK = 1f
        private var pressAnim: ValueAnimator? = null
        private var touchActive = false
        private var moved = false
        private var longFired = false
        private var downX = 0f
        private var downY = 0f
        private var downT = 0L
        private var downScroll = 0f
        private var downHit: Hit? = null
        private var scroll = 0f
        private var swipeItem: Item? = null
        private var swipeDx = 0f
        private var rowPressItem: Item? = null
        private var backdrop: Bitmap? = null
        private var posAnchorMs = 0L
        private var posAnchorAt = 0L
        private val animating: Boolean get() = anim?.isRunning == true

        // 画笔（全部在 Stage 实例里复用，onDraw 零分配新建）
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val mattePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x30FFFFFF
        }
        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            color = 0xFFFFFFFF.toInt()
        }
        private val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            color = 0xFFFFFFFF.toInt()
        }
        private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            color = 0xB3FFFFFF.toInt()
        }
        private val faintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x80FFFFFF.toInt()
        }
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL_AND_STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 1.6f
            color = 0xF5FFFFFF.toInt()
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x3DFFFFFF
            style = Paint.Style.FILL
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.FILL
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66FFFFFF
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
                val crop = Rect(left, top, left + w, top + h)
                // ★ 2026-12-19：同步抓屏 + 自写模糊。必须在 ensure() 之前完成，窗口还没挂上，
                //   抓到的才是纯背景；异步抓可能把刚画出来的岛自己拍进去。
                blur.captureNow(a, crop, (w / 3).coerceAtLeast(24), (h / 3).coerceAtLeast(24))
            } catch (t: Throwable) {
                IslandUi.log("freshBackdrop ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        // ---- 生命周期 ----
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
        }

        override fun onDetachedFromWindow() {
            try {
                removeCallbacks(collapseTick)
                removeCallbacks(longPressRun)
                removeCallbacks(rowLongRun)
                removeCallbacks(swipeOutRun)
                pressAnim?.cancel()
            } catch (_: Throwable) {
            }
            super.onDetachedFromWindow()
        }

        fun onHidden() {
            try {
                removeCallbacks(collapseTick)
                removeCallbacks(longPressRun)
                removeCallbacks(rowLongRun)
                removeCallbacks(swipeOutRun)
                anim?.cancel()
                anim = null
                pressAnim?.cancel()
                pressAnim = null
            } catch (_: Throwable) {
            }
            isExpanded = false
            windowExpanded = false
            p = 0f
            pressK = 1f
            touchActive = false
            moved = false
            longFired = false
            downHit = null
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

        fun setModel(m: Model, w: Int, h: Int) {
            try {
                model = m
                boxW = w
                boxH = h
                posAnchorMs = m.items.firstOrNull { it.media }?.posMs ?: 0L
                posAnchorAt = SystemClock.elapsedRealtime()
                plan = buildPlan(m, w, h)
                val mx = plan?.maxScroll ?: 0f
                if (scroll > mx) scroll = mx
                if (isExpanded && m.items.isEmpty() && !m.camera) {
                    collapse()
                }
                if (isExpanded) armCollapse()
                invalidate()
            } catch (t: Throwable) {
                IslandUi.log("setModel ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        // ---- 布局计算 ----
        private fun buildPlan(m: Model, w: Int, h: Int): Plan {
            val pl = Plan()
            val padH = dp(18f)
            val contentW = (w - padH * 2f).toInt().coerceAtLeast(40)
            var y = dp(15f)
            val hero = m.items.firstOrNull()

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
                pl.hits.add(Hit(padH, dp(8f), w - padH, y + dp(54f), KIND_OPEN, hero))
                y += dp(50f) + dp(10f)
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = sp(14f)
                    color = 0xEAFFFFFF.toInt()
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                }
                val body = StaticLayout.Builder
                    .obtain(hero.text, 0, hero.text.length, tp, contentW)
                    .setMaxLines(3)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setLineSpacing(0f, 1.18f)
                    .setIncludePad(false)
                    .build()
                pl.heroBody = body
                pl.heroBodyTop = y
                y += body.height.toFloat()
                if (hero.actions.isNotEmpty()) {
                    y += dp(10f)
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
                if (m.camera) {
                    pl.heroKind = 3
                    y += dp(94f)
                } else {
                    y = dp(COMPACT_H)
                }
            }
            pl.totalH = y + dp(14f)
            pl.expH = minOf(pl.totalH, h.toFloat())
            pl.maxScroll = (pl.totalH - pl.expH).coerceAtLeast(0f)
            return pl
        }

        private fun compactWidth(m: Model): Float {
            // ★ 2026-12-19：胶囊整体放大（原 36dp 高 / 112dp 宽在小圆表上太小）
            val hero = m.items.firstOrNull() ?: return dp(122f)
            val base = if (hero.media) dp(160f) else dp(146f)
            return if (m.camera && !hero.media) base + dp(14f) else base
        }

        // ---- 模型签名：内容没变时 setModel 不重建 StaticLayout ----
        private fun sameModel(a: Model?, b: Model): Boolean {
            if (a == null) return false
            if (a.camera != b.camera || a.cameraLabel != b.cameraLabel) return false
            if (a.items.size != b.items.size) return false
            for (i in a.items.indices) {
                val x = a.items[i]; val y = b.items[i]
                if (x.key != y.key || x.title != y.title || x.text != y.text ||
                    x.playing != y.playing || x.durMs != y.durMs ||
                    x.actions.size != y.actions.size || x.art !== y.art
                ) return false
            }
            return true
        }

        // ---- 动画 ----
        private fun expand() {
            if (isExpanded) return
            isExpanded = true
            scroll = 0f
            swipeItem = null
            swipeDx = 0f
            // 先放大窗口再跑形变动画：胶囊在整宽里居中，位置不会跳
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
            try {
                anim?.cancel()
            } catch (_: Throwable) {
            }
            val from = p
            val va = ValueAnimator.ofFloat(from, target)
            va.duration = if (target > from) 430L else 300L
            va.interpolator = if (target > from) {
                // 苹果式弹簧：冲过头一点点再稳稳落位
                PathInterpolator(0.30f, 1.24f, 0.52f, 1f)
            } else {
                PathInterpolator(0.4f, 0f, 0.2f, 1f)
            }
            va.addUpdateListener {
                try {
                    p = it.animatedValue as Float
                    invalidate()
                } catch (_: Throwable) {
                }
            }
            va.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    try {
                        p = target
                        if (target < 1f) {
                            scroll = 0f
                            swipeItem = null
                            swipeDx = 0f
                            if (windowExpanded) {
                                windowExpanded = false
                                notifyWindowBounds()
                            }
                        }
                        invalidate()
                    } catch (_: Throwable) {
                    }
                }
            })
            anim = va
            va.start()
        }

        private fun pressTo(down: Boolean) {
            try {
                pressAnim?.cancel()
                val target = if (down) 0.955f else 1f
                val va = ValueAnimator.ofFloat(pressK, target)
                va.duration = if (down) 110L else 160L
                va.addUpdateListener {
                    pressK = it.animatedValue as Float
                    invalidate()
                }
                pressAnim = va
                va.start()
            } catch (_: Throwable) {
            }
        }

        private val collapseTick = Runnable {
            if (isExpanded && !touchActive) collapse()
        }

        private fun armCollapse() {
            removeCallbacks(collapseTick)
            postDelayed(collapseTick, 10000L)
        }

        private val longPressRun = Runnable {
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
                        pressTo(true)
                        removeCallbacks(longPressRun)
                        postDelayed(longPressRun, 430L)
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
                            expand()
                        }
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
            } catch (_: Throwable) {
            }
        }

        private fun drawAll(canvas: Canvas) {
            val m = model ?: return
            val pl = plan ?: return
            val w = width.toFloat()
            if (w <= 0f || height <= 0f) return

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

            pillPath.reset()
            pillPath.addRoundRect(tmpRect, rad, rad, Path.Direction.CW)

            // ① 毛玻璃材质
            canvas.save()
            canvas.clipPath(pillPath)
            val bgb = backdrop
            if (bgb != null && !bgb.isRecycled) {
                // 窗口现在比抓屏时的整块 box 小（胶囊态）：只取屏幕里对应这一小块背景，
                // 否则会把整屏挤进胶囊里，模糊出来颜色位置都对不上。
                if (boxW > 0 && boxH > 0 && (w < boxW - 0.5f || height < boxH - 0.5f)) {
                    val sx = (((boxW - w) / 2f).coerceAtLeast(0f) / boxW) * bgb.width
                    val sw = (w / boxW.toFloat()) * bgb.width
                    val sh = (height / boxH.toFloat()) * bgb.height
                    tmpSrc.set(
                        sx.toInt(), 0,
                        (sx + sw).toInt().coerceAtMost(bgb.width),
                        sh.toInt().coerceIn(1, bgb.height)
                    )
                    tmpDst.set(0, 0, w.toInt(), height)
                    canvas.drawBitmap(bgb, tmpSrc, tmpDst, bgPaint)
                } else {
                    canvas.drawBitmap(bgb, null, RectF(0f, 0f, w, height.toFloat()), bgPaint)
                }
                tintPaint.shader = LinearGradient(
                    0f, tmpRect.top, 0f, tmpRect.bottom,
                    intArrayOf(0x94151A23.toInt(), 0xA60A0B0E.toInt()),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawRect(tmpRect, tintPaint)
                // 顶部一层玻璃高光，让"半透明材质"有厚度
                sheenPaint.shader = LinearGradient(
                    0f, tmpRect.top, 0f, tmpRect.top + dp(24f),
                    0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
                )
                canvas.drawRect(tmpRect, sheenPaint)
            } else {
                mattePaint.shader = LinearGradient(
                    0f, tmpRect.top, 0f, tmpRect.bottom,
                    intArrayOf(0xF2181C25.toInt(), 0xF20A0B0E.toInt()),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawRect(tmpRect, mattePaint)
            }
            canvas.restore()

            edgePaint.strokeWidth = dp(0.9f)
            canvas.drawRoundRect(tmpRect, rad, rad, edgePaint)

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

            // ③ 逐帧刷新的场合：播放中的波形/进度、相机黄点呼吸、形变动画
            val playing = m.items.any { it.media && it.playing }
            if (playing || m.camera || animating) {
                postInvalidateOnAnimation()
            }
        }

        // ---- 紧凑态 ----
        private fun drawCompact(c: Canvas, m: Model, cw: Float, ch: Float) {
            val cy = ch / 2f
            val hero = m.items.firstOrNull()
            if (hero == null) {
                // 仅相机：左侧相机图标 + 右侧呼吸黄点
                drawCameraGlyph(c, dp(12f) + dp(10f), cy, dp(21f), 0xEBFFFFFF.toInt())
                drawYellowDot(c, cw - dp(18f), cy, dp(5f))
                return
            }
            if (hero.media) {
                val sz = dp(30f)
                drawRoundMedia(c, hero.art, hero.icon, dp(8f), cy - sz / 2f, sz, dp(9f), hero.title)
            } else {
                val sz = dp(25f)
                drawRoundMedia(c, null, hero.icon, dp(11f), cy - sz / 2f, sz, dp(7f), hero.title)
            }
            var trailRight = cw - dp(13f)
            if (m.camera) {
                drawYellowDot(c, cw - dp(18f), cy, dp(5f))
                trailRight = cw - dp(32f)
            }
            if (hero.media) {
                drawWaveform(c, trailRight - dp(23f), cy - dp(8f), dp(23f), dp(16f), hero)
            } else {
                val n = m.items.size
                if (n > 1) {
                    val r = dp(9.5f)
                    val cx = trailRight - r
                    chipPaint.color = 0x3DFFFFFF
                    c.drawCircle(cx, cy, r, chipPaint)
                    chipText.textSize = sp(10.5f)
                    chipText.color = 0xFFFFFFFF.toInt()
                    val label = if (n > 9) "9+" else n.toString()
                    val base = cy - (chipText.fontMetrics.ascent + chipText.fontMetrics.descent) / 2f
                    c.drawText(label, cx, base, chipText)
                } else {
                    dotPaint.color = if (hero.color != 0) hero.color else 0x99FFFFFF.toInt()
                    c.drawCircle(trailRight - dp(4.2f), cy, dp(4.2f), dotPaint)
                }
            }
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
                c.drawColor(0x33FFFFFF)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xCCFFFFFF.toInt()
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
            barPaint.color = 0xF2FFFFFF.toInt()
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
                faintPaint.color = 0x1FFFFFFF
                c.drawRect(dp(18f), y, w - dp(18f), y + dp(0.8f).coerceAtLeast(1f), faintPaint)
            }
            when (pl.heroKind) {
                1 -> drawHeroMedia(c, pl, w)
                2 -> drawHeroNoti(c, pl, w)
                3 -> drawHeroCamera(c, m, pl, w)
            }
            for (r in pl.rows) {
                if (r.camera) drawCameraStrip(c, m, pl, w, r)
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
            subPaint.color = 0xB3FFFFFF.toInt()
            c.drawText(ellipsize(item.text, subPaint, tw), tx, y + dp(41f), subPaint)

            // 进度行
            val py = y + artSz + dp(13f)
            val dur = item.durMs
            val pos = currentPos(item)
            if (dur > 0L) {
                val pct = (pos.toFloat() / dur).coerceIn(0f, 1f)
                val txW = dp(34f)
                faintPaint.color = 0xA6FFFFFF.toInt()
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
            drawRoundMedia(c, null, item.icon, padH, y, iconSz, dp(14f), item.title)
            val tx = padH + iconSz + dp(12f)
            val tw = w - tx - padH
            titlePaint.textSize = sp(17f)
            c.drawText(ellipsize(item.title, titlePaint, tw), tx, y + dp(22f), titlePaint)
            subPaint.textSize = sp(12.5f)
            subPaint.color = 0x99FFFFFF.toInt()
            val meta = item.appLabel + " · " + hm.format(Date(item.time))
            c.drawText(ellipsize(meta, subPaint, tw), tx, y + dp(41f), subPaint)

            pl.heroBody?.let { lay ->
                c.save()
                c.translate(padH, pl.heroBodyTop)
                lay.draw(c)
                c.restore()
            }

            if (item.actions.isNotEmpty()) {
                val ap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = sp(12.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }
                val ah = dp(32f)
                var ax = padH
                val ay = pl.heroBodyTop + (pl.heroBody?.height ?: 0) + dp(10f)
                item.actions.forEach { act ->
                    val bw = (ap.measureText(act.label) + dp(28f)).coerceAtLeast(dp(64f))
                    tmpRect2.set(ax, ay, ax + bw, ay + ah)
                    chipPaint.color = if (act.destructive) 0xD9FF453A.toInt() else 0x2EFFFFFF
                    c.drawRoundRect(tmpRect2, ah / 2f, ah / 2f, chipPaint)
                    chipText.textSize = sp(12.5f)
                    chipText.color = 0xFFFFFFFF.toInt()
                    val base = ay + ah / 2f - (chipText.fontMetrics.ascent + chipText.fontMetrics.descent) / 2f
                    c.drawText(act.label, ax + bw / 2f, base, chipText)
                    ax += bw + dp(8f)
                }
            }
        }

        private fun drawHeroCamera(c: Canvas, m: Model, pl: Plan, w: Float) {
            val padH = dp(18f)
            val y = dp(15f)
            drawYellowDot(c, padH + dp(8f), y + dp(13f), dp(6.5f))
            titlePaint.textSize = sp(16.5f)
            c.drawText("相机正在使用", padH + dp(26f), y + dp(19f), titlePaint)
            subPaint.textSize = sp(13f)
            subPaint.color = 0xB3FFFFFF.toInt()
            c.drawText(ellipsize(m.cameraLabel ?: "某个应用正在调用相机", subPaint, w - padH * 2 - dp(56f)), padH, y + dp(46f), subPaint)
            faintPaint.color = 0x73FFFFFF.toInt()
            faintPaint.textSize = sp(11.5f)
            c.drawText("轻点空白处收起", padH, y + dp(74f), faintPaint)
            // 右侧相机徽标
            val cx = w - padH - dp(23f)
            val cy = y + dp(30f)
            chipPaint.color = 0x1FFFFFFF
            c.drawCircle(cx, cy, dp(23f), chipPaint)
            drawCameraGlyph(c, cx, cy, dp(24f), 0xF2FFFFFF.toInt())
        }

        private fun drawCameraStrip(c: Canvas, m: Model, pl: Plan, w: Float, r: Row) {
            val padH = dp(18f)
            val cy = r.top + r.h / 2f
            drawYellowDot(c, padH + dp(5f), cy, dp(3.6f))
            subPaint.textSize = sp(12.5f)
            subPaint.color = 0xE6FFFFFF.toInt()
            c.drawText("相机正在使用", padH + dp(16f), cy - (subPaint.fontMetrics.ascent + subPaint.fontMetrics.descent) / 2f, subPaint)
            drawCameraGlyph(c, w - padH - dp(9f), cy, dp(16f), 0xB3FFFFFF.toInt())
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
            subPaint.color = 0x99FFFFFF.toInt()
            c.drawText(ellipsize(item.text, subPaint, tw), tx, top + dp(36f), subPaint)
            faintPaint.color = 0x80FFFFFF.toInt()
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
            glyphPaint.color = 0xF5FFFFFF.toInt()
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