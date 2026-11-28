package com.mimu.ui.pro.hook

import android.animation.ValueAnimator
import android.app.Application
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import com.mimu.ui.pro.hook.xp.Hook

/**
 * IslandWindow —— MIMU Pro **自己的**灵动通知窗口。
 *
 * 改造前是借 ROM 的 `statusbar.phone.m`（type=2020 的 Dialog）来画：
 *   · 那张窗口的宽高、gravity、显示时机都归系统管，系统一 dismiss 我们就丢了画布；
 *   · 系统的触发条件（白名单 / channel importance / ro.sys.island ...）一直想收回去；
 *   · 展开态需要更高的窗口，改 Dialog 的 layout 会和系统自己的 3 秒收起打架。
 *
 * 现在整张窗口都是我们自己的：
 *   · SystemUI 进程实测持有 `INTERNAL_SYSTEM_WINDOW` 与 `SYSTEM_ALERT_WINDOW`
 *     （`dumpsys package com.android.systemui` → granted=true），
 *     所以可以直接 `WindowManager.addView`，不需要任何运行时授权；
 *   · 依次尝试 TYPE_SYSTEM_ERROR → TYPE_APPLICATION_OVERLAY → TYPE_SYSTEM_ALERT，
 *     谁先成功就用谁（不同 ROM 对窗口层级的限制不一样）；
 *   · 窗口本身 `FLAG_NOT_FOCUSABLE`：不抢输入焦点，物理返回键、输入法都不受影响；
 *     `FLAG_WATCH_OUTSIDE_TOUCH`：点窗口外面能收到事件，方便收起；
 *   · 尺寸由我们按内容算，展开态可以长到 66% 屏高，不受系统那 126px 的限制。
 *
 * 所有状态都是懒的：<clinit> 里不碰 WindowManager，避免在 zygote fork 阶段炸掉 SystemUI。
 */
object IslandWindow {

    private const val TAG_ROOT = "mimu_island_root_v3"
    private const val TITLE = "MIMUPro-Island"

    /** TYPE_SYSTEM_ERROR（2010）：SystemUI 有 INTERNAL_SYSTEM_WINDOW，最稳。 */
    private const val TYPE_ERROR = 2010

    /** TYPE_APPLICATION_OVERLAY（2038）：8.0+ 的悬浮窗类型，个别 ROM 只放这个。 */
    private const val TYPE_OVERLAY = 2038

    /** TYPE_SYSTEM_ALERT（2003）：老类型，兜底。 */
    private const val TYPE_ALERT = 2003

    private var wm: WindowManager? = null
    private var root: FrameLayout? = null
    private var lp: WindowManager.LayoutParams? = null
    private var added = false
    private var curW = 0
    private var curH = 0

    /** 真正加成功的窗口类型；0 表示还没加过。诊断页会显示它。 */
    @Volatile
    var type = 0
        private set

    /** 当前是否已经挂在 WindowManager 上。 */
    val attached: Boolean get() = added

    /** 当前用的画布；没成功时是 null。 */
    val canvas: FrameLayout? get() = if (added) root else null

    /**
     * 触摸调试开关：`setprop persist.mimupro.debug_touch 1` 打开。
     *
     * 排查「灵动通知点不动」时用，日志里能分清三种情况：
     *   ① 连 root touch 都没有 → 事件没进窗口（窗口标志位 / 输入分发的问题）
     *   ② 有 root touch、没有 card touch → 进了窗口没进卡片（布局 / 视图树的问题）
     *   ③ 有 card touch、没有 click → 进了卡片但点击被判掉了（按下态 / 手势拦截）
     * 默认关闭，平时一行都不打。只记录按下 / 抬起这类离散事件，不记 MOVE，不会刷屏。
     */
    fun touchDebugOn(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, "persist.mimupro.debug_touch", "0") as? String) == "1"
    } catch (_: Throwable) {
        false
    }

    private fun wmOf(a: Application): WindowManager? {
        wm?.let { return it }
        return try {
            val w = a.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            wm = w
            w
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 灵动通知的根画布。
     *
     * 单独抽成一个类只为一件事：**能在日志里看见触摸到底有没有进来**。
     * 之前「点击展开」怎么都验不过，是因为分不清三种可能：
     *   ① 事件没进窗口（输入分发层的问题）
     *   ② 进了窗口但没进视图树
     *   ③ 进了视图树但点击回调没触发
     * 在这里打一行日志，① 和 ② 就分开了。
     */
    private class RootView(c: Context) : FrameLayout(c) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            // 只记录离散事件：MOVE 一秒几十条，日志会被刷爆，排查时反而看不清
            val act = when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> "DOWN"
                MotionEvent.ACTION_UP -> "UP"
                MotionEvent.ACTION_CANCEL -> "CANCEL"
                MotionEvent.ACTION_OUTSIDE -> "OUTSIDE"
                else -> null
            }
            if (act != null && touchDebugOn()) {
                try {
                    Hook.log(
                        "MIMUPro/Island: root touch $act @${ev.x.toInt()},${ev.y.toInt()}" +
                                " children=$childCount"
                    )
                } catch (_: Throwable) {
                }
            }
            return super.dispatchTouchEvent(ev)
        }
    }

    /** 状态栏高度（px）：窗口贴在状态栏下方，不要盖住时间和电量。 */
    fun statusBarHeight(c: Context): Int = try {
        val id = c.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) c.resources.getDimensionPixelSize(id) else 0
    } catch (_: Throwable) {
        0
    }

    /**
     * 确保窗口存在并返回画布。
     * 第一次调用会真的 addView；之后只做尺寸更新，绝不重复添加。
     */
    fun ensure(a: Application, width: Int, height: Int, top: Int): FrameLayout? {
        val view = root ?: RootView(a).apply {
            tag = TAG_ROOT
            // 卡片自带圆角背景，根布局必须透明，否则会看到一块方角底板
            setBackgroundColor(0x00000000)
        }.also { root = it }

        if (!added) add(a, view, width, height, top)
        if (added) update(width, height)
        return if (added) view else null
    }

    private fun add(a: Application, view: FrameLayout, w: Int, h: Int, top: Int) {
        val manager = wmOf(a) ?: return
        for (t in intArrayOf(TYPE_ERROR, TYPE_OVERLAY, TYPE_ALERT)) {
            val p = params(t, w, h, top)
            try {
                manager.addView(view, p)
                lp = p
                added = true
                curW = w
                curH = h
                type = t
                return
            } catch (t1: Throwable) {
                Hook.log("MIMUPro/Island: addView(type=$t) 失败 → ${t1.javaClass.simpleName}: ${t1.message}")
            }
        }
        added = false
        type = 0
    }

    private fun params(t: Int, w: Int, h: Int, top: Int) = WindowManager.LayoutParams(
        w, h, t,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                // 必须有：否则这是一张「模态」窗口，岛**矩形以外**的点击也会被它吃掉，
                // 下面的应用（表盘 / 正在用的 App）点不动。本文件注释里承诺的
                // 「点窗口外面能收到事件，方便收起」也依赖它。侧边栏用的是同一套标志位。
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        x = 0
        y = top
        title = TITLE
        // 让窗口跟着屏幕可用区域走，别被状态栏 / 导航栏裁掉
        if (t == TYPE_ERROR || t == TYPE_ALERT) {
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
        }
    }

    /** 只改尺寸；尺寸没变就什么都不做（每秒心跳都会调）。 */
    fun update(width: Int, height: Int) {
        if (!added) return
        if (width == curW && height == curH) return
        val p = lp ?: return
        val manager = wm ?: return
        val view = root ?: return
        p.width = width
        p.height = height
        try {
            manager.updateViewLayout(view, p)
            curW = width
            curH = height
        } catch (_: Throwable) {
            // 窗口已经被系统回收：下次 ensure 会重新 add
            added = false
        }
    }

    // ------------------------------------------------------------------
    //  弹出 / 收回动效（iOS 灵动通知的手感）
    // ------------------------------------------------------------------

    /** 正在跑的尺寸补间，再次展开/收起时先打断它，避免两条动画打架。 */
    private var sizeAnim: ValueAnimator? = null

    /**
     * 带「弹出」动效的尺寸更新。
     *
     * ★ 为什么不能只改 LayoutParams：那样高度是**瞬间跳到目标值**的，
     *   看起来就是「啪一下变大」，完全没有 iOS 灵动通知那种「从胶囊里长出来」的感觉。
     *   这里做两件事：
     *     ① 窗口高度用 ValueAnimator 补间（iOS 标准曲线 0.32,0.72,0,1）；
     *     ② 容器做 0.86 → 1.0 的**过冲回弹**（OvershootInterpolator）+ 淡入。
     *   两者叠加，就是「弹出」而不是「变大」。
     *
     * @param mode 1 = 展开（弹出），2 = 收起（缩回），0 = 直接改尺寸（内容变化时不弹）
     */
    fun updateAnimated(width: Int, height: Int, mode: Int) {
        if (!added) return
        if (mode == 0) {
            update(width, height)
            return
        }

        val p = lp ?: return
        val manager = wm ?: return
        val view = root ?: return

        // 打断上一次补间：连续点几下不会叠出两条动画
        try {
            sizeAnim?.cancel()
        } catch (_: Throwable) {
        }

        val fromW = if (curW > 0) curW else width
        val fromH = if (curH > 0) curH else height

        // ★ 2026-11-21 用户反馈「切换的时候卡卡的」——根因就在这里。
        //
        //   原来这一段在做**容器整体缩放**（0.86 → 1，Overshoot 回弹），
        //   而下面 ② 又在逐帧改窗口 width/height 并 updateViewLayout。
        //   两件事同时压在主线程上：
        //     · 每一次 updateViewLayout 都会触发整棵视图树重新 measure/layout；
        //     · 叠加一次全画布 scale，等于每帧都要重新栅格化整个窗口。
        //   184×224dp 的小屏上，这两样一起跑就是肉眼可见的掉帧。
        //
        //   现在把容器缩放**整段去掉**：形态变化交给窗口尺寸补间（那是必须做的），
        //   内容的入场感交给内容层自己的 alpha + 位移（跑在 RenderThread，不占主线程）。
        //   少一层就少一次全画布重绘，这是最直接的一刀。
        try {
            // 只清掉可能残留的缩放，保证窗口不会停在非 1 的比例上
            view.animate().cancel()
            view.scaleX = 1f
            view.scaleY = 1f
        } catch (_: Throwable) {
        }

        // ② 窗口尺寸补间
        curW = width
        curH = height
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            // 340 → 230ms：窗口尺寸变化短促一点更"跟手"，长补间在小屏上反而显得拖
            duration = if (mode == 1) 230L else 200L
            // 快起慢停：前 1/3 就走完大半行程，看起来像"弹开"但不做回弹
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                p.width = (fromW + (width - fromW) * f).toInt()
                p.height = (fromH + (height - fromH) * f).toInt()
                try {
                    manager.updateViewLayout(view, p)
                } catch (_: Throwable) {
                    added = false
                }
            }
            start()
        }
        sizeAnim = anim
    }

    /**
     * 展开态需要一块可读的底：半透明圆角面板。
     * 堆叠态不需要（卡片自己带背景），所以传 false 清掉。
     */
    fun setBackdrop(on: Boolean, radiusPx: Int = 0) {
        val view = root ?: return
        if (!on) {
            view.background = null
            return
        }
        view.background = GradientDrawable().apply {
            setColor(0xF20D0D10.toInt())
            cornerRadius = if (radiusPx > 0) radiusPx.toFloat() else 0f
        }
    }

    /** 收起整个窗口。通知栏完全不受影响。 */
    fun hide() {
        val manager = wm
        val view = root
        if (added && manager != null && view != null) {
            try {
                manager.removeViewImmediate(view)
            } catch (_: Throwable) {
                try {
                    manager.removeView(view)
                } catch (_: Throwable) {
                }
            }
        }
        added = false
        curW = 0
        curH = 0
    }

    /** 模块被卸载 / 作用域移除时用：连画布一起丢掉。 */
    fun destroy() {
        hide()
        root = null
        wm = null
        lp = null
    }
}
