package com.mimu.ui.pro.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import com.qyin.liquidglass.GlassLens
import com.qyin.liquidglass.GlassStyle
import kotlin.math.min

/**
 * 应用内青音液态玻璃（替代原 Haze 毛玻璃）。
 *
 * 应用进程不抓屏：按青音规范使用「分层光影」路径，先铺半透明主题底色，
 * 再由 GlassLens 画穹顶染色、方向高光与菲涅尔银边；没有假模糊截图。
 */
@Composable
fun Modifier.qyinGlass(color: Color, alpha: Float, shape: Shape): Modifier {
    val density = LocalDensity.current.density
    val direction = LocalLayoutDirection.current
    return this.drawWithCache {
        val outline = shape.createOutline(size, direction, this)
        var radiusPx = min(size.width, size.height) * 0.5f
        if (outline is Outline.Rounded) {
            val rr = outline.roundRect
            radiusPx = min(rr.topLeftCornerRadius.x, rr.topRightCornerRadius.x)
            if (radiusPx <= 0f) radiusPx = min(rr.bottomLeftCornerRadius.x, rr.bottomRightCornerRadius.x)
        }
        val r = if (radiusPx > 0f) radiusPx else 22f * density
        val lens = GlassLens()
        val style = GlassStyle().apply {
            quality = GlassStyle.Quality.STANDARD
            material = 0f
            frost = 0.9f
            clarity = 0.28f
            refraction = 1.2f
            thickness = 1f
            opacity = 0.95f
            reflection = GlassStyle.Reflection.CRYSTAL
            appearance = GlassStyle.Appearance.PERSISTENT
            ambient = true
            glint = false
            foreground = Color.White.toArgb()
            radius((r / density).coerceAtLeast(0f))
        }
        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@onDrawBehind
            drawRoundRect(color = color.copy(alpha = alpha), cornerRadius = CornerRadius(r, r))
            try {
                val c = drawContext.canvas.nativeCanvas
                val save = c.save()
                try {
                    lens.draw(
                        c, w / 2f, h / 2f, w, h,
                        1f, 1f, 0f,
                        0f, 0f, 0f,
                        GlassLens.BUTTON,
                        style,
                        density,
                        null
                    )
                } finally {
                    c.restoreToCount(save)
                }
            } catch (_: Throwable) {
            }
        }
    }
}

/**
 * 应用内「液态外观」专用青音玻璃：更通透的水晶材质 + 青音 3.0.1 的最高档 Quality.HIGH。
 * 和普通卡片玻璃相比：底色更薄、背景透出更多，反射/边缘由青音 GlassLens 自己绘制，
 * 不叠任何旧版假高光渐变。
 */
@Composable
fun Modifier.qyinLiquidGlass(
    color: Color,
    alpha: Float = 0.16f,
    shape: Shape,
    shine: Float = 1f
): Modifier {
    val density = LocalDensity.current.density
    val direction = LocalLayoutDirection.current
    return this.drawWithCache {
        val outline = shape.createOutline(size, direction, this)
        var radiusPx = min(size.width, size.height) * 0.5f
        if (outline is Outline.Rounded) {
            val rr = outline.roundRect
            radiusPx = min(rr.topLeftCornerRadius.x, rr.topRightCornerRadius.x)
            if (radiusPx <= 0f) radiusPx = min(rr.bottomLeftCornerRadius.x, rr.bottomRightCornerRadius.x)
        }
        val r = if (radiusPx > 0f) radiusPx else 22f * density
        val lens = GlassLens()
        val style = GlassStyle().apply {
            quality = GlassStyle.Quality.HIGH
            material = 0f                    // 水晶（通透）
            // 2026-12-27：液态外观统一锁定最强档，折射/厚度/磨砂/高光/反射全部拉满。
            frost = 0.85f
            clarity = 0.10f
            smoothing = 0f
            refraction = 2.0f
            thickness = 2.2f
            opacity = 1f
            this.shine = shine
            reflection = GlassStyle.Reflection.CRYSTAL
            appearance = GlassStyle.Appearance.PERSISTENT
            ambient = true
            glint = false
            foreground = Color.White.toArgb()
            radius((r / density).coerceAtLeast(0f))
        }
        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@onDrawBehind
            drawRoundRect(color = color.copy(alpha = alpha), cornerRadius = CornerRadius(r, r))
            try {
                val c = drawContext.canvas.nativeCanvas
                val save = c.save()
                try {
                    lens.draw(
                        c, w / 2f, h / 2f, w, h,
                        1f, 1f, 0f,
                        0f, 0f, 0f,
                        GlassLens.BUTTON,
                        style,
                        density,
                        null
                    )
                } finally {
                    c.restoreToCount(save)
                }
            } catch (_: Throwable) {
            }
        }
    }
}

private fun Color.toArgb(): Int = android.graphics.Color.argb(
    (alpha * 255f + 0.5f).toInt(),
    (red * 255f + 0.5f).toInt(),
    (green * 255f + 0.5f).toInt(),
    (blue * 255f + 0.5f).toInt()
)