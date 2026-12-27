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
    private val material: Float = 0f
) : Drawable() {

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
        fill.style = Paint.Style.FILL
        fill.color = baseColor
        canvas.drawRoundRect(rect, r, r, fill)
        try {
            lens.draw(
                canvas,
                rect.centerX(), rect.centerY(), w, h,
                1f, 1f, 0f,
                0f, 0f, 0f,
                GlassLens.PANEL,
                style,
                density,
                null
            )
        } catch (_: Throwable) {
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