package com.mimu.ui.pro.hook.glass

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 重做的亮度/音量控制条（SystemUI 弹窗内使用）。
 * 画成一个居中的通透玻璃胶囊：左侧图标、右侧百分比、下方圆角滑槽 + 白色圆点。
 * 不替换/重绘背景，背景仍由系统原画面透过。
 */
class GlassSliderOverlay(
    context: Context,
    private val title: String,
    private val mode: Int,
    private val getFraction: () -> Float,
    private val setFraction: (Float) -> Unit,
    private val onTouchKeepAlive: (() -> Unit)? = null,
    private val onClose: () -> Unit
) : View(context) {

    companion object {
        const val MODE_BRIGHTNESS = 0
        const val MODE_VOLUME = 1
    }

    private val d = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.3f * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFFEAF6FF.toInt()
    }

    private var card = RectF()
    private var track = RectF()
    private var thumbX = 0f
    private var thumbY = 0f
    private var shownFraction = -1f
    private var dragging = false
    private var lastFraction = 0f

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        alpha = 0f
        scaleX = 0.96f
        scaleY = 0.96f
        isClickable = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160L).start()
        postOnAnimation(poller)
    }

    private val poller = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            val f = try { getFraction().coerceIn(0f, 1f) } catch (_: Throwable) { 0f }
            if (!dragging && kotlin.math.abs(f - lastFraction) > 0.002f) {
                lastFraction = f
                invalidate()
            }
            postOnAnimation(this)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cw = minOf(w - 28f * d, 336f * d)
        val ch = 132f * d
        val left = (w - cw) / 2f
        val top = (h - ch) / 2f
        card.set(left, top, left + cw, top + ch)
        track.set(left + 66f * d, top + 84f * d, left + cw - 24f * d, top + 100f * d)
        thumbY = track.centerY()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (card.width() <= 0f) return
        val f = try { getFraction() } catch (_: Throwable) { 0f }.coerceIn(0f, 1f)
        shownFraction = f
        lastFraction = f
        val r = 32f * d

        // 极轻的底部投影，让卡片浮在原来的背景上
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = 0x33000000
        val sh = RectF(card); sh.offset(0f, 5f * d)
        canvas.drawRoundRect(sh, r, r, paint)

        // 通透玻璃胶囊：暗色半透明底 + 上方柔光 + 白色细边
        paint.shader = LinearGradient(0f, card.top, 0f, card.bottom,
            intArrayOf(0x661B2029, 0x3D10141A), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(card, r, r, paint)
        paint.shader = LinearGradient(0f, card.top, 0f, card.top + card.height() * 0.55f,
            intArrayOf(0x3DFFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(card, r, r, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f * d
        paint.color = 0x73FFFFFF
        canvas.drawRoundRect(card, r, r, paint)

        // 图标
        val icx = card.left + 38f * d
        val icy = card.top + 46f * d
        if (mode == MODE_BRIGHTNESS) drawSun(canvas, icx, icy) else drawSpeaker(canvas, icx, icy)

        // 标题
        textPaint.color = 0xCCFFFFFF.toInt()
        textPaint.textSize = 15f * d
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(title, card.left + 66f * d, card.top + 50f * d, textPaint)

        // 百分比
        boldPaint.color = Color.WHITE
        boldPaint.textSize = 27f * d
        boldPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("${(f * 100f).roundToInt()}%", card.right - 24f * d, card.top + 52f * d, boldPaint)

        // 滑槽
        paint.style = Paint.Style.FILL
        paint.color = 0x3DFFFFFF
        canvas.drawRoundRect(track, track.height() / 2f, track.height() / 2f, paint)
        if (f > 0.001f) {
            val active = RectF(track.left, track.top, track.left + maxOf(track.width() * f, track.height()), track.bottom)
            paint.shader = LinearGradient(active.left, 0f, active.right, 0f,
                intArrayOf(0xFF7CDFFF.toInt(), 0xFF2F8CFF.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(active, active.height() / 2f, active.height() / 2f, paint)
            paint.shader = null
        }
        thumbX = track.left + track.width() * f
        // 滑块：外圈柔光 + 白色圆点
        paint.color = 0x33FFFFFF
        canvas.drawCircle(thumbX, thumbY, 19f * d, paint)
        paint.color = 0xF2FFFFFF.toInt()
        canvas.drawCircle(thumbX, thumbY, 11.5f * d, paint)
        paint.color = 0x552196F3
        canvas.drawCircle(thumbX, thumbY, 4f * d, paint)
    }

    private fun drawSun(canvas: Canvas, cx: Float, cy: Float) {
        iconPaint.color = 0xFFEAF6FF.toInt()
        canvas.drawCircle(cx, cy, 7f * d, iconPaint)
        for (i in 0 until 8) {
            val a = i * Math.PI / 4.0
            val x1 = cx + (cos(a) * 12f * d).toFloat()
            val y1 = cy + (sin(a) * 12f * d).toFloat()
            val x2 = cx + (cos(a) * 18f * d).toFloat()
            val y2 = cy + (sin(a) * 18f * d).toFloat()
            canvas.drawLine(x1, y1, x2, y2, iconPaint)
        }
    }

    private fun drawSpeaker(canvas: Canvas, cx: Float, cy: Float) {
        iconPaint.color = 0xFFEAF6FF.toInt()
        val p = Path()
        p.moveTo(cx - 10f * d, cy - 4f * d)
        p.lineTo(cx - 5f * d, cy - 4f * d)
        p.lineTo(cx + 2f * d, cy - 10f * d)
        p.lineTo(cx + 2f * d, cy + 10f * d)
        p.lineTo(cx - 5f * d, cy + 4f * d)
        p.lineTo(cx - 10f * d, cy + 4f * d)
        p.close()
        iconPaint.style = Paint.Style.FILL
        canvas.drawPath(p, iconPaint)
        iconPaint.style = Paint.Style.STROKE
        val wave = Path()
        wave.addArc(cx + 4f * d - 9f * d, cy - 9f * d, cx + 4f * d + 9f * d, cy + 9f * d, -42f, 84f)
        canvas.drawPath(wave, iconPaint)
        val wave2 = Path()
        wave2.addArc(cx + 4f * d - 15f * d, cy - 15f * d, cx + 4f * d + 15f * d, cy + 15f * d, -42f, 84f)
        canvas.drawPath(wave2, iconPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!card.contains(event.x, event.y)) {
                    onClose()
                    return true
                }
                dragging = true
                onTouchKeepAlive?.invoke()
                updateByX(event.x)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    onTouchKeepAlive?.invoke()
                    updateByX(event.x)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateByX(x: Float) {
        val f = ((x - track.left) / track.width()).coerceIn(0f, 1f)
        lastFraction = f
        try { setFraction(f) } catch (_: Throwable) {}
        invalidate()
    }
}