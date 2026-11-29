package com.mimu.ui.pro.anim

import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.viewTokens

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * LoadDrawable —— 启动加载态的背景层（Kotlin 重写）。
 *
 * 用法：hook Activity.onCreate，在 super 之前 `window.setBackgroundDrawable(LoadDrawable(act))`，
 * 系统启动窗口就会用这张图当预览，使用者看到的是「居中图标 + 圆环」而不是白屏。
 *
 * 为什么必须自己画：
 *   系统预览窗口只显示 window 背景，任何 View 都还没 inflate，
 *   所以只能靠一个 Drawable 承担全部绘制。
 *
 * 颜色取 MIMUX 规范（背景 #F7F7F7、强调色 #3482FF）。
 *
 * ★ 2026-11-20：**改成完全静态的图**，不再自我重绘。
 *   它只负责冷启动「第一帧之前」那一瞬间的窗口背景，真实动画由 Compose 的
 *   LaunchGate 接手。以前这里也画旋转弧、还用 invalidateSelf 以 30fps 刷，
 *   结果同一个加载态被画了两遍（原生一遍、Compose 一遍），在 8541E 上纯属浪费。
 */
class LoadDrawable(private val act: Activity) : Drawable() {

    private val tokens = viewTokens(StylePref.system())

    private val density = act.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tokens.background
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        strokeCap = Paint.Cap.ROUND
        color = tokens.primary
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        color = 0x1A000000
    }

    private val icon: Drawable? = try {
        act.applicationInfo.loadIcon(act.packageManager)
    } catch (_: Throwable) {
        null
    }

    /** 外部调用的停止入口。静态图不需要停止重绘，保留这个方法是给旧调用点兼容。 */
    fun stop() {
        // no-op：本 Drawable 不做自我重绘
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0 || h <= 0) return

        // 背景
        canvas.drawRect(bounds, bgPaint)

        val cx = w / 2f
        val cy = h / 2f - dp(10f)
        val r = dp(26f)

        // 居中图标（应用自己的 launcher icon）
        icon?.let {
            it.setBounds(
                (cx - r).toInt(), (cy - r).toInt(),
                (cx + r).toInt(), (cy + r).toInt()
            )
            it.draw(canvas)
        }

        // 图标下方圆环：底轨 + 旋转的进度弧
        val ringR = dp(11f)
        val ringCy = cy + r + dp(22f)
        canvas.drawCircle(cx, ringCy, ringR, trackPaint)

        // 固定一段 300° 的弧，从 12 点开始顺时针 —— 交代"这是一圈进度"，
        // 但**不转**。真正的填充动画在 Compose 里（LaunchGate + WatchRings）。
        canvas.drawArc(
            (cx - ringR), (ringCy - ringR),
            (cx + ringR), (ringCy + ringR),
            -90f, 300f, false, ringPaint
        )
    }

    override fun setAlpha(alpha: Int) {
        bgPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bgPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    /** 给外部读取是否该继续动画（页面已销毁时停掉）。 */
    fun isActivityAlive(): Boolean = !act.isFinishing && !act.isDestroyed
}
