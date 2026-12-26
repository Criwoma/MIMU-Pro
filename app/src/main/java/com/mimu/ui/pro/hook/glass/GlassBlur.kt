package com.mimu.ui.pro.hook.glass

import android.graphics.Bitmap

/**
 * GlassBlur —— 与桌面 LiquidGlassTextureOverlayView 使用的 C2617x 相同的
 * 纯 Java 两遍滑动盒式模糊（横向 + 纵向），不依赖 RenderScript / JNI / GPU blur。
 */
internal object GlassBlur {

    fun blur(bitmap: Bitmap, radius: Int) {
        if (radius < 1) return
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        blurH(pixels, temp, w, h, radius)
        blurV(temp, pixels, w, h, radius)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun clamp(v: Int, size: Int): Int = when {
        v < 0 -> 0
        v >= size -> size - 1
        else -> v
    }

    private fun makeColor(r: Int, g: Int, b: Int, mul: Long): Int {
        val rr = ((r * mul) ushr 24).toInt() and 0xFF
        val gg = ((g * mul) ushr 24).toInt() and 0xFF
        val bb = ((b * mul) ushr 24).toInt() and 0xFF
        return rr or (gg shl 8) or (bb shl 16) or (0xFF shl 24)
    }

    private fun blurH(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val mul = ((1 shl 24) + (radius * 2 + 1) - 1).toLong() / (radius * 2 + 1)
        for (y in 0 until h) {
            val row = y * w
            var r = 0
            var g = 0
            var b = 0
            for (i in -radius..radius) {
                val c = src[row + clamp(i, w)]
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
            }
            dst[row] = makeColor(r, g, b, mul)
            for (x in 1 until w) {
                val out = src[row + clamp(x - radius - 1, w)]
                r -= (out shr 16) and 0xFF
                g -= (out shr 8) and 0xFF
                b -= out and 0xFF
                val inc = src[row + clamp(x + radius, w)]
                r += (inc shr 16) and 0xFF
                g += (inc shr 8) and 0xFF
                b += inc and 0xFF
                dst[row + x] = makeColor(r, g, b, mul)
            }
        }
    }

    private fun blurV(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val mul = ((1 shl 24) + (radius * 2 + 1) - 1).toLong() / (radius * 2 + 1)
        for (x in 0 until w) {
            var r = 0
            var g = 0
            var b = 0
            for (i in -radius..radius) {
                val c = src[clamp(i, h) * w + x]
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
            }
            dst[x] = makeColor(r, g, b, mul)
            for (y in 1 until h) {
                val out = src[clamp(y - radius - 1, h) * w + x]
                r -= (out shr 16) and 0xFF
                g -= (out shr 8) and 0xFF
                b -= out and 0xFF
                val inc = src[clamp(y + radius, h) * w + x]
                r += (inc shr 16) and 0xFF
                g += (inc shr 8) and 0xFF
                b += inc and 0xFF
                dst[y * w + x] = makeColor(r, g, b, mul)
            }
        }
    }
}