package com.mimu.ui.pro.hook.glass

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max

/**
 * GlassBlur —— 真正的可分离高斯模糊（横向 + 纵向），不依赖 RenderScript / JNI / GPU。
 *
 * radius 为配置的模糊半径（0..25），内部按 sigma = radius / 2 生成高斯核，
 * 核半径覆盖 ±2.5σ。液态玻璃模式先下采样到 50% 再做高斯，得到干净通透的
 * “背景虚化但保持原色”的毛玻璃底，不再使用盒式模糊或折射扭曲。
 */
internal object GlassBlur {

    fun blur(bitmap: Bitmap, radius: Int) {
        if (radius < 1) return
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return
        val sigma = max(radius * 0.5f, 0.8f)
        val kr = ceil(sigma * 2.5f).toInt().coerceIn(1, 30)
        val kernel = FloatArray(kr * 2 + 1)
        var sum = 0f
        for (i in -kr..kr) {
            val v = exp(-(i * i) / (2f * sigma * sigma))
            kernel[i + kr] = v
            sum += v
        }
        for (i in kernel.indices) kernel[i] /= sum

        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        blurH(pixels, temp, w, h, kernel, kr)
        blurV(temp, pixels, w, h, kernel, kr)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun blurH(src: IntArray, dst: IntArray, w: Int, h: Int, kernel: FloatArray, kr: Int) {
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var r = 0f; var g = 0f; var b = 0f
                for (k in -kr..kr) {
                    val xx = (x + k).coerceIn(0, w - 1)
                    val c = src[row + xx]
                    val a = kernel[k + kr]
                    r += ((c shr 16) and 0xFF) * a
                    g += ((c shr 8) and 0xFF) * a
                    b += (c and 0xFF) * a
                }
                dst[row + x] = (0xFF shl 24) or
                        (r.toInt().coerceIn(0, 255) shl 16) or
                        (g.toInt().coerceIn(0, 255) shl 8) or
                        b.toInt().coerceIn(0, 255)
            }
        }
    }

    private fun blurV(src: IntArray, dst: IntArray, w: Int, h: Int, kernel: FloatArray, kr: Int) {
        for (x in 0 until w) {
            for (y in 0 until h) {
                var r = 0f; var g = 0f; var b = 0f
                for (k in -kr..kr) {
                    val yy = (y + k).coerceIn(0, h - 1)
                    val c = src[yy * w + x]
                    val a = kernel[k + kr]
                    r += ((c shr 16) and 0xFF) * a
                    g += ((c shr 8) and 0xFF) * a
                    b += (c and 0xFF) * a
                }
                dst[y * w + x] = (0xFF shl 24) or
                        (r.toInt().coerceIn(0, 255) shl 16) or
                        (g.toInt().coerceIn(0, 255) shl 8) or
                        b.toInt().coerceIn(0, 255)
            }
        }
    }
}