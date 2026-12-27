package com.mimu.ui.pro.hook.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import com.mimu.ui.pro.hook.xp.Hook
import com.qyin.liquidglass.GlassLens
import com.qyin.liquidglass.GlassStyle

/**
 * 青音液态玻璃 3.0.1（MIT）SystemUI 液态玻璃层——2026-12-27 全部重写。
 *
 * 与旧版彻底分开：不再做“底下铺一层低透明度玻璃 + 上面保留原生灰白描边”的拼贴，
 * 而是：
 *   1. 原生磁贴 / 通知卡片 / 胶囊的背景与渐变描边在液态模式下全部隐藏；
 *   2. 这一层按控件的真实可视边界，直接用 Qyin GlassLens 画出完整玻璃表面：
 *      实时背景 → 边缘法线折射（drawBitmapMesh）→ 无描边（shine=0）→ 自绘纯色填充；
 *   3. 质量锁定 Qyin 最高档 Quality.HIGH（极致），不使用 saveLayerAlpha 压暗或任何假亮边。
 *
 * 背景帧由 LiquidGlassHook 持续从 SystemUI 下方应用层抓取，本层只负责按目标矩形绘制，不截屏。
 */
internal class QyinGlassOverlay(
    ctx: Context,
    private val root: View,
    /** true：背景帧按整屏坐标绘制（挂在状态栏这类小容器里时，仍能采样整屏背景的正确位置）。 */
    private val fullScreenBackdrop: Boolean = false,
    private val targetProvider: (View) -> List<Target>
) : View(ctx) {

    /** 一个需要绘制玻璃表面的精确可视控件。tint 为玻璃上方的纯色填充，不带描边。 */
    data class Target(
        val l: Float,
        val t: Float,
        val r: Float,
        val b: Float,
        val radius: Float,
        val tint: Int
    )

    private class Entry(val lens: GlassLens, val style: GlassStyle)

    private var backdropBitmap: Bitmap? = null
    @Volatile private var targets: List<Target> = emptyList()
    private val lensPool = HashMap<Long, Entry>(16)
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val rect = RectF()
    private var lastDrawLogAt = 0L
    @Volatile private var lastActiveAt = 0L
    private var lastRefreshAt = 0L
    /** 背景帧像素指纹：背景没变时不重绘、也不重算 7 块镜片，静止界面零开销。 */
    private var lastPixels: IntArray? = null
    private var scratchPixels: IntArray? = null
    private var pixW = 0
    private var pixH = 0
    /** 当前帧背景位图要画到的本地矩形（整屏坐标或本层尺寸）。 */
    private var backdropDrawRect: Rect? = null

    private val backdrop = GlassLens.Backdrop { local ->
        val b = backdropBitmap
        val r = backdropDrawRect
        if (b != null && !b.isRecycled && r != null && width > 0 && height > 0) {
            local.drawBitmap(b, null, r, fgPaint)
        }
    }

    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { refreshTargets() }
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { refreshTargets() }

    init {
        isClickable = false
        isFocusable = false
        isLongClickable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
        tintPaint.style = Paint.Style.FILL
        try {
            root.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            root.viewTreeObserver.addOnScrollChangedListener(scrollListener)
        } catch (_: Throwable) {}
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false
    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    /** 主线程调用：接收一帧低分辨率实时背景；背景像素没变化时跳过重绘（静止/视频暂停不再空转）。 */
    fun submitBackground(bitmap: Bitmap?) {
        if (bitmap == null || bitmap.isRecycled) return
        backdropBitmap = bitmap
        val changed = pixelsChanged(bitmap)
        val now = SystemClock.uptimeMillis()
        if (changed) invalidate()
        // 磁贴开关/通知增减由 Hook 主动刷新；这里只做 0.9s 一次的兜底扫描，避免每 260ms 扫树+改 View。
        if (now - lastRefreshAt >= 900L) {
            lastRefreshAt = now
            post { refreshTargets() }
        }
    }

    /** 读入整帧像素（118x143≈67KB，亚毫秒）与上一帧逐像素比较；相同则无需任何绘制。 */
    private fun pixelsChanged(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val n = w * h
        if (n <= 0) return false
        try {
            if (pixW != w || pixH != h || lastPixels?.size != n) {
                val first = IntArray(n)
                bitmap.getPixels(first, 0, w, 0, 0, w, h)
                lastPixels = first
                scratchPixels = IntArray(n)
                pixW = w
                pixH = h
                return true
            }
            val last = lastPixels ?: return true
            val cur = scratchPixels ?: IntArray(n).also { scratchPixels = it }
            bitmap.getPixels(cur, 0, w, 0, 0, w, h)
            var same = true
            for (i in 0 until n) {
                if (cur[i] != last[i]) {
                    same = false
                    break
                }
            }
            if (!same) {
                // 交换数组引用，不产生新分配
                scratchPixels = last
                lastPixels = cur
            }
            return !same
        } catch (_: Throwable) {
            return true
        }
    }

    /** 主线程调用：重新读取当前可见控件并同步隐藏其原生玻璃底/描边。 */
    fun refreshTargets() {
        if (width <= 0 || height <= 0) return
        val list = try { targetProvider(root) } catch (_: Throwable) { emptyList() }
        if (list != targets) {
            targets = list
            invalidate()
        }
    }

    fun release() {
        try {
            root.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
            root.viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        } catch (_: Throwable) {}
        for (e in lensPool.values) {
            try { e.lens.release() } catch (_: Throwable) {}
        }
        lensPool.clear()
        backdropBitmap = null
        lastPixels = null
        scratchPixels = null
        pixW = 0
        pixH = 0
        targets = emptyList()
        lastActiveAt = 0L
    }

    /** 最近一段时间内是否确实在绘制玻璃目标（面板展开/通知栏可见）。 */
    fun activeWithin(ms: Long): Boolean {
        val t = lastActiveAt
        return t > 0L && SystemClock.uptimeMillis() - t <= ms
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { refreshTargets() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) post { refreshTargets() }
    }

    private fun styleFor(radiusDp: Float): GlassStyle {
        val s = GlassStyle()
        // 用户指定青音三档画质里的最高档：极致 HIGH。
        s.quality = GlassStyle.Quality.HIGH
        // 2026-12-27：按用户要求锁定「最强档」，所有可调项全部拉满，不再跟随旧预设：
        // quality HIGH、折射 2.0（GlassLens 有效上限）、厚度 2.2（折射带宽最大）、
        // 磨砂 0.85、高光 1.0、反射 CRYSTAL（gain=1）、低 clarity（减少削弱折射/高光）。
        s.material = 0.42f
        s.clarity = 0.08f
        s.smoothing = 0f
        s.frost = 0.85f
        s.thickness = 2.2f
        s.refraction = 2.0f
        s.opacity = 1f
        s.shine = 1.0f
        s.reflection = GlassStyle.Reflection.CRYSTAL
        s.appearance = GlassStyle.Appearance.PERSISTENT
        s.ambient = true
        s.glint = false
        s.foreground = Color.WHITE
        s.radius(radiusDp)
        return s
    }

    private fun entryFor(key: Long, radiusDp: Float): Entry {
        val old = lensPool[key]
        if (old != null) return old
        val style = styleFor(radiusDp)
        val lens = GlassLens()
        try { lens.refreshRate(60f) } catch (_: Throwable) {}
        val e = Entry(lens, style)
        lensPool[key] = e
        if (lensPool.size > 24) {
            val it = lensPool.entries.iterator()
            while (it.hasNext() && lensPool.size > 18) {
                val cur = it.next()
                if (cur.key != key) {
                    try { cur.value.lens.release() } catch (_: Throwable) {}
                    it.remove()
                }
            }
        }
        return e
    }

    private fun drawTint(canvas: Canvas, t: Target, w: Float, h: Float, rad: Float) {
        val a = Color.alpha(t.tint)
        if (a <= 0) return
        shape.reset()
        rect.set(t.l, t.t, t.r, t.b)
        shape.addRoundRect(rect, rad, rad, Path.Direction.CW)
        tintPaint.color = t.tint
        canvas.drawPath(shape, tintPaint)
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = backdropBitmap
        if (bmp == null || bmp.isRecycled) return
        val vw = width
        val vh = height
        if (vw <= 0 || vh <= 0) return
        val list = targets
        if (list.isEmpty()) return
        backdropDrawRect = if (fullScreenBackdrop) {
            val loc = IntArray(2)
            root.getLocationOnScreen(loc)
            val dm = resources.displayMetrics
            Rect(-loc[0], -loc[1], dm.widthPixels - loc[0], dm.heightPixels - loc[1])
        } else {
            Rect(0, 0, vw, vh)
        }
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val start = SystemClock.uptimeMillis()
        var drawn = 0
        lastActiveAt = start
        for (t in list) {
            val tw = t.r - t.l
            val th = t.b - t.t
            if (tw < 4f || th < 4f) continue
            if (t.r <= 0f || t.b <= 0f || t.l >= vw || t.t >= vh) continue
            val radius = minOf(t.radius, minOf(tw, th) * 0.5f).coerceAtLeast(0f)
            val radiusDp = radius / density
            // 同一尺寸 + 同圆角的镜片复用；圆角量化到 0.5dp 避免抖动导致缓存膨胀。
            val rq = (radiusDp * 2f).toInt().coerceAtLeast(0)
            val key = ((tw / 6f).toInt().toLong() shl 40) xor
                    ((th / 6f).toInt().toLong() shl 24) xor
                    (rq.toLong() shl 8) xor 0x51L
            val e = entryFor(key, radiusDp)
            val save = canvas.save()
            try {
                e.lens.draw(
                    canvas,
                    t.l + tw * 0.5f,
                    t.t + th * 0.5f,
                    tw,
                    th,
                    1f, 1f, 0f,
                    0f, 0f, 0f,
                    GlassLens.BUTTON,
                    e.style,
                    density,
                    backdrop
                )
                drawTint(canvas, t, tw, th, radius)
                drawn++
            } catch (_: Throwable) {
                // 单块异常不影响其它块；下一帧会继续。
            } finally {
                try { canvas.restoreToCount(save) } catch (_: Throwable) {}
            }
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastDrawLogAt > 2800L) {
            lastDrawLogAt = now
            val r = lensPool.values.firstOrNull()?.lens?.renderer()
            val q = lensPool.values.firstOrNull()?.lens?.effectiveQuality()
            Hook.log("$TAG: qyin HIGH lens draw n=$drawn cost=${now - start}ms pool=${lensPool.size} quality=$q renderer=$r")
        }
    }

    override fun onDetachedFromWindow() {
        try { release() } catch (_: Throwable) {}
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TAG = "MIMUPro/Glass"
    }
}