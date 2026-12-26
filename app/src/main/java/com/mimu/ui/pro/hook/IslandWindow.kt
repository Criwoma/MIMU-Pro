package com.mimu.ui.pro.hook

import android.animation.ValueAnimator
import android.app.Application
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import com.mimu.ui.pro.hook.xp.Hook

/**
 * IslandWindow —— 灵动岛的宿主。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  2026-11-28 重写：**直接绑定 SystemUI**（需求「直接绑定 System UI」）
 * ══════════════════════════════════════════════════════════════════════
 *  上一版是"自己的窗口"：SystemUI 持有 INTERNAL_SYSTEM_WINDOW，
 *  于是我们 addView 一张 type=2010 的独立 overlay。能跑，但代价一直都在：
 *
 *    ① **它是两张窗口**。SystemUI 自己那张（状态栏 / 通知栏）和我们这张之间
 *       没有父子关系，层级靠 type 硬排 —— 下拉通知栏时我们的岛还浮在上面，
 *       看起来像"贴在屏幕上的贴纸"，而不是系统的一部分。
 *    ② **每次展开都要 updateViewLayout**，那是**跨窗口**的 relayout：
 *       整屏重新 measure/layout 一次，184dp 的小屏上就是肉眼可见的掉帧
 *       （上一版为了不掉帧，把回弹动画整段删掉了，只能"变大"不能"弹出"）。
 *    ③ **截图 / 录屏 / 无障碍**里它是个独立 window，系统的屏幕录制
 *       经常把它录成"另一个图层"，边缘发虚。
 *
 *  现在：**把画布挂进 SystemUI 现有的状态栏窗口视图树**。
 *
 *    · 用 `WindowManagerGlobal` 反射枚举 SystemUI 进程里的所有窗口，
 *      找到 type = TYPE_STATUS_BAR(2000) 的那一张，取出它的根视图
 *      （AOSP 里是 `StatusBarWindowView`，Android 7 起就是全屏尺寸，
 *       因为下拉通知栏也画在这个窗口里）；把我们的 RootView 作为它的**子视图**加进去。
 *    · 于是只有**一张窗口**：层级、裁剪、输入分发、录屏全都跟状态栏同命运。
 *      下拉通知栏时岛自然被盖在下面，这才是"系统的一部分"。
 *    · 展开 / 收起只改这一个子视图的 LayoutParams 并 requestLayout ——
 *      不再有跨窗口 relayout，所以可以把"弹出"动效加回来（见 updateAnimated）。
 *    · 尺寸不够时（个别 ROM 的状态栏窗口不是全屏）自动**回落**到原来的
 *      独立窗口方案，功能不受影响；回落到哪种在诊断页能看见（[host]）。
 *
 *  ★ 所有状态仍然懒初始化：<clinit> 里不碰任何 View / WindowManager，
 *    避免在 zygote fork 阶段把 SystemUI 炸掉（历史上炸过）。
 */
object IslandWindow {

    private const val TAG_ROOT = "mimu_island_root_v4"
    private const val TITLE = "MIMUPro-Island"

    /** TYPE_SYSTEM_ERROR（2010）：回落方案里最稳的一档。 */
    private const val TYPE_ERROR = 2010

    /** TYPE_APPLICATION_OVERLAY（2038）：8.0+ 的悬浮窗类型，个别 ROM 只放这个。 */
    private const val TYPE_OVERLAY = 2038

    /** TYPE_SYSTEM_ALERT（2003）：老类型，兜底。 */
    private const val TYPE_ALERT = 2003

    /** TYPE_STATUS_BAR（2000）：SystemUI 状态栏窗口，我们要挂进去的那张。 */
    private const val TYPE_STATUS_BAR = 2000

    /**
     * 宿主类型：0 未挂载 / 1 已绑进 SystemUI 状态栏窗口 / 2 回落到独立窗口。
     * 诊断页直接读它，一眼看出"到底绑上了没有"。
     */
    @Volatile
    var host: Int = 0
        private set

    private var wm: WindowManager? = null
    private var root: FrameLayout? = null
    private var lp: WindowManager.LayoutParams? = null

    /** 绑进 SystemUI 时的父容器（状态栏窗口的根视图）。 */
    private var sysuiParent: ViewGroup? = null

    private var added = false
    private var curW = 0
    private var curH = 0
    /** 窗口当前顶部 y（px）：灵动岛弹出/收回动画期间会临时上移到 0。 */
    private var curTop = 0

    /** 真正加成功的窗口类型；0 表示还没加过。诊断页会显示它。 */
    @Volatile
    var type = 0
        private set

    /** 当前是否已经挂上（不管挂在 SystemUI 里还是自己的窗口里）。 */
    val attached: Boolean get() = added

    /** 当前用的画布；没成功时是 null。 */
    val canvas: FrameLayout? get() = if (added) root else null

    /**
     * 触摸调试开关：`setprop persist.mimupro.debug_touch 1` 打开。
     *
     * 排查「灵动岛点不动」时用，日志里能分清三种情况：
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
     * 灵动岛的根画布。
     *
     * 单独抽成一个类只为一件事：**能在日志里看见触摸到底有没有进来**。
     * 绑进 SystemUI 之后这一条更值钱了 —— 事件来源从「窗口」变成了
     * 「状态栏窗口里的一个子视图」，出问题时必须能分清是
     * ① 事件没进状态栏窗口 / ② 进了窗口没进我们的子视图 / ③ 进了子视图没触发 click。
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

    // ------------------------------------------------------------------
    //  找 SystemUI 的状态栏窗口（WindowManagerGlobal 反射）
    // ------------------------------------------------------------------

    /**
     * 从 `WindowManagerGlobal` 里抓出状态栏窗口的根视图。
     *
     * ★ 为什么走反射而不是 hook `addView` 存一份：
     *   hook addView 要赶在 SystemUI 加状态栏窗口之前装好，时序一旦错过就永远拿不到；
     *   WindowManagerGlobal 是**当下的事实**，任何时候问都有答案，也不会因为
     *   SystemUI 重启 / 换窗口而失效（下一次 ensure 会重新抓）。
     *
     * ★ static field / instance field 各取一次：8.x 上 `mViews` 在实例里，
     *   个别 ROM 挪到了静态；两种都试，取不到就当没有，回落独立窗口。
     */
    /**
     * 通知栏是否被拉下（2026-11-29）。
     *
     * ★ 为什么不用 IStatusBar 的事务码：这台设备是 Android 8.1，
     *   `IStatusBar$Stub` 上没有 TRANSACTION_* 字段（实测
     *   "shade watcher: no transaction codes found"），那条路走不通。
     *
     * ★ 改用**状态栏窗口高度**判断：通知栏拉下时，SystemUI 的状态栏窗口
     *   会从几十像素撑到接近整屏 —— AOSP 系 ROM 都是这个行为；
     *   反正我们本来就要遍历窗口列表（为了绑宿主），拿高度是顺手的事。
     */
    fun shadeExpanded(a: Application): Boolean = try {
        val g = Class.forName("android.view.WindowManagerGlobal")
        val inst = g.getMethod("getInstance").invoke(null)
        val fViews = g.getDeclaredField("mViews").apply { isAccessible = true }
        val fParams = g.getDeclaredField("mParams").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val views = fViews.get(inst) as? ArrayList<View> ?: return false
        @Suppress("UNCHECKED_CAST")
        val params = fParams.get(inst) as? ArrayList<WindowManager.LayoutParams> ?: return false
        val screenH = a.resources.displayMetrics.heightPixels
        for (i in 0 until minOf(views.size, params.size)) {
            val lp = params.getOrNull(i) ?: continue
            if (lp.type != TYPE_STATUS_BAR) continue
            val v = views.getOrNull(i) ?: continue
            if (v.height > screenH * 0.55f) return true
        }
        false
    } catch (_: Throwable) {
        false
    }

    private fun statusBarRoot(): ViewGroup? {
        return try {
            val clz = Class.forName("android.view.WindowManagerGlobal")
            val inst = try {
                clz.getMethod("getInstance").invoke(null)
            } catch (_: Throwable) {
                null
            }

            fun fieldList(name: String): List<Any>? {
                // 先实例字段，再静态字段
                val f = try {
                    clz.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: Throwable) {
                    return null
                }
                val v = try {
                    f.get(inst)
                } catch (_: Throwable) {
                    try {
                        f.get(null)
                    } catch (_: Throwable) {
                        null
                    }
                }
                @Suppress("UNCHECKED_CAST")
                return v as? List<Any>
            }

            val views = fieldList("mViews") ?: return null
            val params = fieldList("mParams") ?: return null
            val n = minOf(views.size, params.size)
            for (i in 0 until n) {
                val p = params[i] as? WindowManager.LayoutParams ?: continue
                if (p.type != TYPE_STATUS_BAR) continue
                val v = views[i] as? ViewGroup ?: continue
                // Android 7+ 的状态栏窗口是全屏尺寸（下拉通知栏也画在里面），
                // 只有这种才装得下展开态的岛；矮的那种直接放弃，回落独立窗口。
                // 3.1.2 修复：SystemUI 刚重启时状态栏还没布局，height=0。
                // 以前会误以为"能装下"而提前绑进这张尚未成形的窗口，结果被裁成 0px，
                // 灵动岛整体看不见且再也不会回落。height<=0 一律跳过、不置 upgradeDead，
                // 等下一次心跳布局完成后再决定：装得下就迁入，装不下就永久回落独立窗口。
                if (v.height <= 0) continue
                if (v.height < v.resources.displayMetrics.heightPixels * 0.6f) {
                    // ★ 2026-12-19：这种 ROM 的状态栏窗口永远只有 1px，反复探测只会每秒刷一条日志、
                    //   还白白做一次反射；标记 upgradeDead 后就不再尝试迁回 SystemUI。
                    upgradeDead = true
                    if (!probed) {
                        probed = true
                        Hook.log("MIMUPro/Island: 状态栏窗口只有 ${v.height}px，装不下 → 回落独立窗口")
                    }
                    continue
                }
                return v
            }
            // ★ 找不到就**把现场打出来**（只打一次）：
            //   没有这份清单，就只能看到"回落独立窗口"，永远不知道为什么。
            if (!probed) {
                probed = true
                val types = StringBuilder()
                for (i in 0 until n) {
                    val p = params[i] as? WindowManager.LayoutParams ?: continue
                    val v = views[i] as? View
                    types.append(p.type).append('/')
                            .append(v?.javaClass?.simpleName ?: "?")
                            .append('(').append(v?.height ?: -1).append(") ")
                }
                Hook.log("MIMUPro/Island: 没找到 type=2000，当前窗口：$types")
            }
            null
        } catch (t: Throwable) {
            Hook.log("MIMUPro/Island: 找状态栏窗口失败 → ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    /** 诊断只打一次，避免每秒心跳刷日志。 */
    @Volatile
    private var probed = false

    /** 确认过状态栏窗口装不下之后置 true，不再每秒尝试迁回。 */
    @Volatile
    private var upgradeDead = false

    // ------------------------------------------------------------------
    //  挂载
    // ------------------------------------------------------------------

    /**
     * 确保画布存在并返回它。
     * 第一次调用会真的挂上去（优先 SystemUI，失败回落独立窗口）；之后只做尺寸更新。
     */
    fun ensure(a: Application, width: Int, height: Int, top: Int): FrameLayout? {
        val view = root ?: RootView(a).apply {
            tag = TAG_ROOT
            // 卡片自带圆角背景，根布局必须透明，否则会看到一块方角底板
            setBackgroundColor(0x00000000)
        }.also { root = it }

        if (!added) {
            // ① 首选：绑进 SystemUI 自己的状态栏窗口
            if (bindSystemUi(view, width, height, top)) {
                added = true
                host = 1
                type = TYPE_STATUS_BAR
                Hook.log("MIMUPro/Island: 已绑定 SystemUI 状态栏窗口 (${width}x$height)")
            } else {
                // ② 回落：自己的窗口（老方案，功能一样，只是多一张窗口）
                addOwnWindow(a, view, width, height, top)
                host = if (added) 2 else 0
            }
        } else if (host == 2) {
            // ★ 2026-11-28 补：**布局完成后再迁回 SystemUI**。
            //
            //   SystemUI 刚起来时状态栏窗口还没布局，读到的 height 只有 1px，
            //   于是第一次只能回落到独立窗口。等它布局好（几百毫秒后），
            //   下一次 ensure（每秒一次心跳）就能把它挪进状态栏窗口里 ——
            //   这样最终仍然是"只有一张窗口、跟着状态栏走"，而不是永久回落。
            tryUpgradeToSystemUi(a, view, width, height, top)
        }
        if (added) update(width, height)
        return if (added) view else null
    }

    /** 把画布作为子视图挂进状态栏窗口。成功返回 true。 */
    private fun bindSystemUi(view: FrameLayout, w: Int, h: Int, top: Int): Boolean {
        val parent = statusBarRoot() ?: return false
        return try {
            // 同一个 View 不能有两个父：重复 ensure 时先摘干净
            (view.parent as? ViewGroup)?.removeView(view)
            parent.addView(
                view,
                FrameLayout.LayoutParams(w, h).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    // ★ 2026-12-19：原来恒为 0，岛会压住状态栏时钟；新 UI 必须落在状态栏下方
                    topMargin = top
                }
            )
            sysuiParent = parent
            curW = w
            curH = h
            curTop = top
            true
        } catch (t: Throwable) {
            Hook.log("MIMUPro/Island: 挂进状态栏窗口失败 → ${t.javaClass.simpleName}: ${t.message}")
            try {
                (view.parent as? ViewGroup)?.removeView(view)
            } catch (_: Throwable) {
            }
            false
        }
    }

    /**
     * 把已经回落成独立窗口的画布，迁回 SystemUI 的状态栏窗口。
     *
     * 条件：目标窗口已经布局好（高度够装下展开态）。不满足就什么都不做，
     * 下一秒心跳会再试 —— 不阻塞、不打日志噪音。
     */
    private fun tryUpgradeToSystemUi(a: Application, view: FrameLayout, w: Int, h: Int, top: Int) {
        if (upgradeDead) return
        val parent = statusBarRoot() ?: return
        val manager = wm ?: return
        try {
            manager.removeViewImmediate(view)
        } catch (_: Throwable) {
            try {
                manager.removeView(view)
            } catch (_: Throwable) {
            }
        }
        added = false
        lp = null
        curTop = 0
        if (bindSystemUi(view, w, h, top)) {
            added = true
            host = 1
            type = TYPE_STATUS_BAR
            Hook.log("MIMUPro/Island: 已迁回 SystemUI 状态栏窗口 (${w}x$h)")
        } else {
            // 迁移失败就老老实实退回独立窗口，绝不留下"两边都没有"的状态
            addOwnWindow(a, view, w, h, top)
            host = if (added) 2 else 0
        }
    }

    /** 回落方案：自己的 overlay 窗口。 */
    private fun addOwnWindow(a: Application, view: FrameLayout, w: Int, h: Int, top: Int) {
        val manager = wmOf(a) ?: return
        for (t in intArrayOf(TYPE_ERROR, TYPE_OVERLAY, TYPE_ALERT)) {
            val p = params(t, w, h, top)
            try {
                manager.addView(view, p)
                lp = p
                added = true
                curW = w
                curH = h
                curTop = top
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

    /**
     * 只改尺寸；尺寸没变就什么都不做（每秒心跳都会调）。
     *
     * ★ 绑在 SystemUI 里时走 LayoutParams + requestLayout —— 那是**同一张窗口内**
     *   的重新布局，只脏状态栏这一棵子树；回落方案才需要 updateViewLayout。
     */
    fun update(width: Int, height: Int) {
        updateFrame(width, height, curTop)
    }

    /**
     * 同时更新窗口尺寸和顶部位置。
     * 3.1.1 灵动岛弹出/收回动画需要：先把窗口临时上沿拉到屏幕最顶（y=0、高度加上顶部偏移），
     * 在窗口内画「小圆点落下 / 圆点向上收回」，动画结束再切回正常位置或收起窗口。
     */
    fun updateFrame(width: Int, height: Int, top: Int) {
        if (!added) return
        if (width == curW && height == curH && top == curTop) return
        val view = root ?: return

        if (host == 1) {
            val p = view.layoutParams as? FrameLayout.LayoutParams ?: return
            // 3.1.2 动画修复：每次改尺寸都显式把水平居中写回 LayoutParams，避免收缩到小胶囊时
            // 根视图短暂丢失 CENTER_HORIZONTAL 对齐而横移 / 闪到左边；收缩全程居中到状态栏胶囊位置。
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            p.width = width
            p.height = height
            p.topMargin = top
            try {
                view.layoutParams = p
                view.requestLayout()
                (view.parent as? ViewGroup)?.requestLayout()
                curW = width
                curH = height
                curTop = top
            } catch (_: Throwable) {
                added = false
            }
            return
        }

        val p = lp ?: return
        val manager = wm ?: return
        p.width = width
        p.height = height
        p.y = top
        try {
            manager.updateViewLayout(view, p)
            curW = width
            curH = height
            curTop = top
        } catch (_: Throwable) {
            // 窗口已经被系统回收：下次 ensure 会重新 add
            added = false
        }
    }

    // ------------------------------------------------------------------
    //  弹出 / 收回动效（iOS 灵动岛的手感）
    // ------------------------------------------------------------------

    /** 正在跑的尺寸补间，再次展开/收起时先打断它，避免两条动画打架。 */
    private var sizeAnim: ValueAnimator? = null

    /**
     * 带「弹出」动效的尺寸更新。
     *
     * ★ 2026-11-28：**动效回来了**。
     *   上一版做容器整体缩放（0.86 → 1 回弹）+ 每帧跨窗口 updateViewLayout，
     *   两件事一起跑就掉帧，最后只能把回弹整段删掉，变成"啪一下变大"。
     *   现在绑在 SystemUI 内部，只有一次子视图 relayout，代价小得多，所以：
     *     ① 窗口高度用 ValueAnimator 补间（iOS 标准曲线 0.2,0,0,1）；
     *     ② 内容层做 0.92 → 1.0 的缩放（跑在 RenderThread，不占主线程）。
     *   这才是「从胶囊里长出来」而不是「变大」。
     *
     * @param mode 1 = 展开（弹出），2 = 收起（缩回），0 = 直接改尺寸（内容变化时不弹）
     */
    fun updateAnimated(width: Int, height: Int, mode: Int) {
        if (!added) return
        if (mode == 0) {
            update(width, height)
            return
        }

        val view = root ?: return

        // 打断上一次补间：连续点几下不会叠出两条动画
        try {
            sizeAnim?.cancel()
        } catch (_: Throwable) {
        }

        val fromW = if (curW > 0) curW else width
        val fromH = if (curH > 0) curH else height
        curW = width
        curH = height


        // ★ 2026-11-28 反馈「打开的时候感觉卡卡的」：
        //   展开时原来是**每帧改窗口尺寸**（updateViewLayout）× 内容缩放，
        //   在 8541E 上等于每帧一次跨窗口 relayout —— 那一下必然掉帧。
        //   现在展开/收起**直接给到目标尺寸**（一次 relayout），
        //   观感上的"弹出"交给内容层的缩放 + 淡入（跑在 RenderThread）。
        //   少一层逐帧布局，卡顿消失，而动效依然在。
        if (mode == 1) {
            update(width, height)
            animContentIn(view)
            return
        }

        val bound = host == 1
        val manager = wm
        val p = lp
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            // 230 / 200ms：尺寸变化短促一点更"跟手"，长补间在小屏上反而显得拖
            duration = if (mode == 1) 230L else 200L
            // 快起慢停：前 1/3 就走完大半行程，看起来像"弹开"但不做回弹
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                val w = (fromW + (width - fromW) * f).toInt()
                val h = (fromH + (height - fromH) * f).toInt()
                if (bound) {
                    val lpChild = view.layoutParams as? FrameLayout.LayoutParams
                    if (lpChild != null) {
                        lpChild.width = w
                        lpChild.height = h
                        try {
                            view.layoutParams = lpChild
                        } catch (_: Throwable) {
                        }
                    }
                } else if (manager != null && p != null) {
                    p.width = w
                    p.height = h
                    try {
                        manager.updateViewLayout(view, p)
                    } catch (_: Throwable) {
                        added = false
                    }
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

    /**
     * 内容层入场（2026-11-28 第二版）。
     *
     * ★ 上一版用的是 **整体缩放 0.92 → 1**，反馈"展开还是卡卡的"。
     *   原因很直接：缩放要给**整棵视图树**每帧重新栅格化 ——
     *   展开态有 5~10 张卡片、每张里还有封面图/进度条/按钮，
     *   在 8541E 上这一下必然掉帧。动效看着"高级"，代价是手感。
     *
     *   现在只用 **alpha 0.4 → 1**：alpha 走的是图层合成，主线程和 GPU 都便宜得多，
     *   而且 150ms 的淡入在圆屏上已经足够表达"浮出来"，不会显得拖。
     *   宁可少一点花活，也不要卡。
     */
    private fun animContentIn(view: View) {
        try {
            view.animate().cancel()
            view.alpha = 0.4f
            view.animate()
                .alpha(1f)
                .setDuration(150L)
                .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
                .start()
        } catch (_: Throwable) {
        }
    }

    /**
     * 应用自定义背景（2026-11-28 新增）。
     *
     * 三种模式（使用者指定）：
     *   0 不透明  —— 背景图 + 不透明暗色底，文字最清楚
     *   1 半透明  —— 背景图 + 40% 暗色蒙版，能隐约看到桌面
     *   2 纯背景  —— 只用背景图，不加蒙版（图本身很暗时才好看）
     *
     * ★ 为什么背景画在"整块画布"上而不是每张卡片上：
     *   岛是一叠卡片，逐张画背景会让每张图各自缩放、断层；
     *   铺一层在底层、卡片改成半透明黑，看起来才像"一张图上的玻璃片"。
     */
    fun applyBackground(a: Application, s: com.mimu.ui.pro.core.IslandCfg.Style) {
        val view = root ?: return
        if (!s.bgOn) {
            view.background = null
            return
        }
        try {
            val f = java.io.File(s.bgPath.ifBlank { com.mimu.ui.pro.core.IslandCfg.BG_FILE })
            if (!f.exists() || f.length() <= 0) {
                // 文件没了（比如使用者清了 /data/local/tmp）：静默退回纯色，不要让岛变透明看不见
                view.background = null
                return
            }
            // 采样解码：这块表内存很紧，原图直接 decode 很容易 OOM
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            val bmp = BitmapFactory.decodeFile(f.absolutePath, opts) ?: run {
                view.background = null
                return
            }
            val img = BitmapDrawable(a.resources, bmp).apply {
                // 铺满整块画布（岛的尺寸随内容变，缩放由 drawable 自己处理）
                gravity = Gravity.FILL
            }
            view.background = when (s.bgMode) {
                2 -> img
                0 -> LayerDrawable(arrayOf(ColorDrawable(0xF2101114.toInt()), img))
                else -> LayerDrawable(arrayOf(ColorDrawable(0x66000000), img))
            }
        } catch (t: Throwable) {
            Hook.log("MIMUPro/Island: 背景加载失败 → ${t.javaClass.simpleName}: ${t.message}")
            view.background = null
        }
    }

    /** 收起整个画布。通知栏完全不受影响。 */
    fun hide() {
        val view = root
        try {
            sizeAnim?.cancel()
        } catch (_: Throwable) {
        }
        if (added && view != null) {
            if (host == 1) {
                // 绑在 SystemUI 里：只摘子视图，绝不 removeViewImmediate 整张窗口
                try {
                    (view.parent as? ViewGroup)?.removeView(view)
                } catch (_: Throwable) {
                }
            } else {
                val manager = wm
                if (manager != null) {
                    try {
                        manager.removeViewImmediate(view)
                    } catch (_: Throwable) {
                        try {
                            manager.removeView(view)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
        added = false
        host = 0
        sysuiParent = null
        curW = 0
        curH = 0
        curTop = 0
    }

    /** 模块被卸载 / 作用域移除时用：连画布一起丢掉。 */
    fun destroy() {
        hide()
        root = null
        wm = null
        lp = null
    }
}
