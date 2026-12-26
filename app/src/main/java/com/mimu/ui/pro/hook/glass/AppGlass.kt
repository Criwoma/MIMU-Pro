package com.mimu.ui.pro.hook.glass

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.mimu.ui.pro.core.GlassCfg
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.SystemUiGuard
import java.util.concurrent.atomic.AtomicBoolean

/**
 * AppGlass —— MIMU Pro **应用内**「真实液态玻璃」后端（复用 SystemUI 侧同一套
 * GLES20 shader / EGL / 两遍 box blur，见 GlassView / GlassBlur / GlassShaders）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  闸门（三者全部满足才出玻璃，任一不满足立刻停用并释放 GL 资源）
 * ══════════════════════════════════════════════════════════════════════
 *  1. [SystemUiGuard.masterOff] == false：第三级保底已停用全部 Hook / Root 提权；
 *  2. [GlassCfg.P_ON] 属性 != "0"：第一级保底把 persist.mimupro.glass_on 置 0 时，
 *     **应用内玻璃一并停止**（与 SystemUI 侧同一属性契约，不另开开关）；
 *  3. 偏好 [KEY_LIQUID] == true：外观 → 液态玻璃外观 开关（使用者主动打开）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  背景来源（与 SystemUI 侧的差别）
 * ══════════════════════════════════════════════════════════════════════
 *  应用进程拿不到其它窗口截图，这里把**本窗口根 DecorView** 软件绘制到 Bitmap：
 *  下采样 → [GlassBlur] 两遍盒式模糊 → 交给 [GlassView] 跑桌面原版 GLSL
 *  （sdRoundBox + Snell 折射 + Schlick 菲涅尔 + bevel 银边 + 方向高光 + 顶部细高光 + tint）。
 *  所有异常只静默丢弃，绝不冒泡到宿主应用。
 */
object AppGlass {

    /** 外观开关偏好键：液态玻璃外观（true = 应用内走真实 GL 玻璃）。 */
    const val KEY_LIQUID = "liquid_glass_on"
    private const val P_GLASS2 = "persist.mimupro.glass2_on"
    private const val SP = "mimu_settings"

    fun prefs(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 外观开关：液态玻璃外观是否被使用者打开（默认关，不改变原有样式）。 */
    fun isLiquidOn(ctx: Context): Boolean = try {
        prefs(ctx).getBoolean(KEY_LIQUID, false)
    } catch (_: Throwable) {
        false
    }

    /** 第三级保底：全部 Hook / Root 提权停用。 */
    fun masterOff(): Boolean = SystemUiGuard.masterOff()

    /** 第一级保底：persist.mimupro.glass_on=0 时，应用内玻璃必须停止。 */
    fun systemGlassOff(): Boolean = GlassCfg.getProp(GlassCfg.P_ON, "1") == "0"

    /** 应用内真实玻璃当前是否启用（组合时读取；开关 / 属性变化即重组）。 */
    fun active(ctx: Context): Boolean =
        false // ★ 2026-12-20 紧急隐藏 2.0：开启会导致底栏位置异常，先强制停用（代码保留）
        // 原逻辑：!masterOff() && !systemGlassOff() && isLiquidOn(ctx)

    /** 紧急关闭 2.0 持久化状态与 SystemUI 侧开关（下次修好后可删）。 */
    fun forceHiddenOff(ctx: Context) {
        try {
            if (isLiquidOn(ctx) || GlassCfg.getProp(P_GLASS2, "0") == "1") {
                prefs(ctx).edit().putBoolean(KEY_LIQUID, false).commit()
                try { Root.setProp(P_GLASS2, 0) } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
    }

    /** 写入外观开关并持久化（SharedPreferences，apply 异步落盘）。 */
    fun setLiquidOn(ctx: Context, on: Boolean) {
        try {
            prefs(ctx).edit().putBoolean(KEY_LIQUID, on).apply()
        } catch (_: Throwable) {
        }
        // 2.0 建在 1.0 的真实 GL 玻璃管线之上：开 2.0 时强制打开 1.0，
        // 并把级别写给 SystemUI 侧（玻璃更强模糊 / 更通透 / 通知栏背景全透明）。
        try {
            Root.setProp("persist.mimupro.glass2_on", if (on) 1 else 0)
            if (on) Root.setProp(GlassCfg.P_ON, 1)
        } catch (_: Throwable) {
        }
    }
}

/**
 * AppGlassHost —— 单个玻璃表面的 View 侧宿主。
 *
 * 与 SystemUI 侧 [LiquidGlassHook.registerHost] 同一套链路：
 *   根 DecorView → 下采样 → 两遍 box blur → [GlassView] 提交背景纹理 →
 *   按宿主在屏幕里的真实位置计算 shader 参数（偏移 / 缩放 / 圆角 / 折射 / 高光 / tint）。
 *
 * 生命周期：由 Compose 侧 RealGlassLayer 在 onDispose 调用 [release]，
 * 释放 EGL / Bitmap / 捕获线程；不拦截任何触摸事件。
 */
internal class AppGlassHost(
    private val host: ViewGroup,
    private val cornerPx: Float
) {

    private val view: GlassView = GlassView(host.context)
    private val captureThread = HandlerThread("MIMUAppGlassCap", -4)
    private val captureHandler: Handler
    private val busy = AtomicBoolean(false)
    @Volatile private var released = false
    private var latestBg: Bitmap? = null

    init {
        captureThread.start()
        captureHandler = Handler(captureThread.looper)
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        host.addView(view, 0, lp)
        view.isClickable = false
        view.isFocusable = false
        view.isLongClickable = false
        host.post { applyGeometry() }
        scheduleCapture("attach")
    }

    private fun activity(): Activity? = host.context as? Activity

    private fun rootView(): View? = activity()?.window?.decorView

    private fun scheduleCapture(reason: String) {
        if (released) return
        if (!busy.compareAndSet(false, true)) return
        captureHandler.post { captureAndDeliver(reason) }
    }

    private fun captureAndDeliver(@Suppress("UNUSED_PARAMETER") reason: String) {
        var bmp: Bitmap? = null
        var work: Bitmap? = null
        try {
            val root = rootView() ?: return
            val sw = root.width
            val sh = root.height
            if (sw <= 0 || sh <= 0) return
            val style = GlassCfg.readStyle()

            bmp = drawToBitmap(root, sw, sh)
            val pct = style.downscalePct.coerceIn(25, 100)
            val dw = (sw * pct / 100).coerceAtLeast(1)
            val dh = (sh * pct / 100).coerceAtLeast(1)
            work = Bitmap.createScaledBitmap(bmp, dw, dh, true)
            if (work !== bmp) bmp.recycle()
            if (work.config != Bitmap.Config.ARGB_8888) {
                val conv = work.copy(Bitmap.Config.ARGB_8888, true)
                if (conv != null) {
                    work.recycle()
                    work = conv
                }
            }
            if (!work.isMutable) {
                val mut = work.copy(Bitmap.Config.ARGB_8888, true)
                if (mut != null) {
                    work.recycle()
                    work = mut
                }
            }
            // 液态玻璃 2.0：按钮/卡片更柔和的磨砂 + 更低不透明度（透出底下的内容）
            val r = (style.blur * 2 + 3).coerceIn(0, 25)
            if (r > 0) GlassBlur.blur(work, r)

            // 交付给 GlassView 的背景纹理必须保持存活（旧的在下一次更新时回收）。
            val delivered = work.copy(Bitmap.Config.ARGB_8888, false)
            if (delivered != null && delivered !== work) work.recycle()
            val old = latestBg
            latestBg = delivered
            if (old != null && old !== delivered && !old.isRecycled) old.recycle()

            view.post {
                if (released) return@post
                val cp = delivered?.copy(Bitmap.Config.ARGB_8888, false)
                if (cp != null) {
                    view.submitBackground(cp)
                    applyGeometry()
                }
            }
        } catch (_: Throwable) {
            // 任何绘制 / GL 异常都不冒泡到应用进程
        } finally {
            bmp?.let { if (it !== latestBg && !it.isRecycled) it.recycle() }
            work?.let { if (it !== latestBg && !it.isRecycled) it.recycle() }
            busy.set(false)
        }
    }

    private fun drawToBitmap(root: View, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        root.draw(canvas)
        return bmp
    }

    /** 按宿主当前位置 / 尺寸刷新 shader 参数（宿主移动、尺寸变化、背景更新后调用）。 */
    internal fun applyGeometry() {
        if (released) return
        val root = rootView() ?: return
        val rw = root.width
        val rh = root.height
        val vw = host.width
        val vh = host.height
        if (rw <= 0 || rh <= 0 || vw <= 0 || vh <= 0) return

        val loc = IntArray(2)
        try {
            host.getLocationOnScreen(loc)
        } catch (_: Throwable) {
        }
        val x = loc[0].coerceIn(0, (rw - vw).coerceAtLeast(0))
        val y = loc[1].coerceIn(0, (rh - vh).coerceAtLeast(0))

        val style = GlassCfg.readStyle()
        val argb = try {
            Color.parseColor(style.color)
        } catch (_: Throwable) {
            0x14E8EEFF
        }
        val tintA = if (style.tintPct > 0) style.tintPct / 100f else Color.alpha(argb) / 255f
        val refract = (style.refractPct / 100f) * 0.6f * (style.refractPx.coerceAtLeast(1) / 14f)

        view.updateParams(
            GlassView.Params(
                viewW = vw,
                viewH = vh,
                bgOffsetX = x.toFloat() / rw,
                bgOffsetY = y.toFloat() / rh,
                bgScaleX = vw.toFloat() / rw,
                bgScaleY = vh.toFloat() / rh,
                cornerPx = cornerPx,
                edgePx = 0f,
                alpha = 0.60f,
                refract = refract,
                liquid = 14f,
                highlight = 0.7f,
                topSpec = 0.6f,
                tintR = Color.red(argb) / 255f,
                tintG = Color.green(argb) / 255f,
                tintB = Color.blue(argb) / 255f,
                tintA = tintA * 0.55f
            )
        )
    }

    /** 移除玻璃层并释放 EGL / Bitmap / 捕获线程。 */
    fun release() {
        if (released) return
        released = true
        try {
            (view.parent as? ViewGroup)?.removeView(view)
        } catch (_: Throwable) {
        }
        try {
            view.releaseView()
        } catch (_: Throwable) {
        }
        try {
            captureThread.quitSafely()
        } catch (_: Throwable) {
        }
        latestBg?.let { if (!it.isRecycled) it.recycle() }
        latestBg = null
    }
}
