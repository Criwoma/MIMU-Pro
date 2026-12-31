package com.mimu.ui.pro.hook

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import com.qyin.liquidglass.GlassLens
import com.qyin.liquidglass.GlassStyle

/**
 * 青音液态玻璃 Drawable：给系统设置搜索条 / 结果卡片等普通 View 用作 background。
 *
 * 设置进程拿不到其它窗口截图，所以按青音规范走「分层光影」路径：
 * 先铺深色半透明底，再交给 GlassLens 画青音的穹顶染色、方向高光与菲涅尔银边。
 */
internal class QyinGlassDrawable(
    private val density: Float,
    private val radiusDp: Float,
    private val baseColor: Int,
    private val reflection: GlassStyle.Reflection = GlassStyle.Reflection.CRYSTAL,
    private val material: Float = 0f,
    private var backdrop: GlassLens.Backdrop? = null
) : Drawable() {

    /** 设置真实背景取样；传入后会走 GlassLens 的折射/模糊路径，而不是分层光影兜底。 */
    fun setBackdrop(b: GlassLens.Backdrop?) {
        if (backdrop === b) return
        backdrop = b
        invalidateSelf()
    }

    private val lens = GlassLens()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val style = GlassStyle().apply {
        quality = GlassStyle.Quality.HIGH
        this.material = material
        // 2026-12-27：统一锁定最强档（与系统增强/应用内液态外观一致）。
        frost = 0.85f
        clarity = 0.10f
        thickness = 2.2f
        refraction = 2.0f
        opacity = 1f
        shine = 1.0f
        this.reflection = GlassStyle.Reflection.CRYSTAL
        appearance = GlassStyle.Appearance.PERSISTENT
        ambient = true
        glint = false
        foreground = Color.WHITE
        radius(radiusDp)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val r = radiusDp * density
        rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        // 没有真实背景取样时才铺实色底；接入真实 backdrop 后由 GlassLens 自己处理折射/模糊，
        // 避免深色实底把真玻璃盖成“假液态玻璃”的观感。
        if (backdrop == null) {
            fill.style = Paint.Style.FILL
            fill.color = baseColor
            canvas.drawRoundRect(rect, r, r, fill)
        }
        try {
            lens.draw(
                canvas,
                rect.centerX(), rect.centerY(), w, h,
                1f, 1f, 0f,
                0f, 0f, 0f,
                GlassLens.BUTTON,
                style,
                density,
                backdrop
            )
        } catch (_: Throwable) {
            if (backdrop != null) {
                // 某些宿主 Canvas 不支持背景采样时退回实色底，至少不出现空白块
                fill.style = Paint.Style.FILL
                fill.color = baseColor
                canvas.drawRoundRect(rect, r, r, fill)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}