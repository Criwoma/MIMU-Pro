package com.mimu.ui.pro.hook

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * SidebarHook —— 侧边栏**搬进 SystemUI**（2026-11-29 重做）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么不再用「App 里的悬浮窗服务」
 * ══════════════════════════════════════════════════════════════════════
 *  旧实现是 App 里起一个前台 Service 加 type=2010 的窗口，问题一串：
 *    · 需要 SYSTEM_ALERT_WINDOW，没授权时 addView 抛异常被 runCatching 吞掉，
 *      表现就是"开了跟没开一样"（使用者踩了两次）；
 *    · 必须常驻一条通知才能不被杀，那条通知还会被灵动通知当成普通通知浮出来；
 *    · App 进程被回收，栏就没了。
 *
 *  现在整个栏由 SystemUI 进程持有：
 *    · SystemUI 是系统进程，加窗口不需要悬浮窗权限；
 *    · 不需要前台服务，也就不需要那条常驻通知；
 *    · 任何应用在前台（包括全屏游戏）栏都在最上层。
 *
 * ── 数据从哪来 ─────────────────────────────────────────────────────
 *  开关：`persist.mimupro.sidebar`（1/0）
 *  应用：`persist.mimupro.sb.apps`（逗号分隔的包名，顺序即显示顺序）
 *  App 侧改完立刻 setprop，这边每秒轮询一次，最迟 1 秒生效（无需重启 SystemUI）。
 */
object SidebarHook {

    private const val TAG = "MIMUPro/Sidebar"
    private const val PROP_ON = "persist.mimupro.sidebar"
    private const val PROP_COUNT = "persist.mimupro.sb.count"
    private const val PROP_ITEM = "persist.mimupro.sb."
    private const val TYPE_OVERLAY = 2010        // TYPE_SYSTEM_ALERT

    private var app: Application? = null
    private var wm: WindowManager? = null
    private var strip: View? = null
    private var panel: View? = null

    /** ★ 2026-11-29：面板**建一次，反复用**。以前每次打开都重建整棵视图树（十几个图标），
     *  小屏上首次弹出要顿一下；现在只是把它从窗口上摘下来/挂回去。 */
    private var panelAttached = false
    private var running = false

    private val main = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            try {
                sync()
            } catch (t: Throwable) {
                Log.w(TAG, "sync: ${t.message}")
            }
            main.postDelayed(this, 1000L)
        }
    }

    fun install(a: Application) {
        if (running) return
        running = true
        app = a
        wm = a.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        main.post(tick)
        Log.i(TAG, "installed (SystemUI-hosted)")
    }

    /** 按属性同步：开着要有把手与面板逻辑，关掉要清理干净。 */
    private fun sync() {
        val on = prop(PROP_ON) == "1"
        if (on && strip == null) addStrip()
        if (!on && strip != null) removeAll()
    }

    // ---------------- 把手 ----------------

    private fun addStrip() {
        val a = app ?: return
        val w = a.resources.displayMetrics.widthPixels
        val h = a.resources.displayMetrics.heightPixels
        val d = a.resources.displayMetrics.density
        val barW = (7 * d).toInt()
        val barH = (68 * d).toInt()

        val v = View(a).apply {
            background = GradientDrawable().apply {
                cornerRadius = barW.toFloat()      // 全圆角 → 胶囊形
                setColor(Color.WHITE)
                alpha = 210
            }
            setOnTouchListener(object : View.OnTouchListener {
                private var downX = 0f
                private var downY = 0f
                private var downAt = 0L
                override fun onTouch(view: View, e: MotionEvent): Boolean {
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = e.rawX; downY = e.rawY; downAt = System.currentTimeMillis()
                            view.alpha = 1f
                        }
                        MotionEvent.ACTION_UP -> {
                            view.alpha = 0.82f
                            // 轻点或向左滑都打开：小圆屏上"向左滑 20dp"经常滑不准
                            if (System.currentTimeMillis() - downAt < 600) openPanel()
                        }
                    }
                    return true
                }
            })
        }

        val lp = WindowManager.LayoutParams(
            barW, barH, TYPE_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 2
            y = 0
        }
        try {
            wm?.addView(v, lp)
            strip = v
            Log.i(TAG, "strip added on ${w}x$h")
        } catch (t: Throwable) {
            Log.w(TAG, "addStrip fail: ${t.message}")
        }
    }

    // ---------------- 面板 ----------------

    private fun openPanel() {
        val a = app ?: return
        // 已有面板：直接挂回去（比重建快一个数量级）
        panel?.let { p ->
            if (!panelAttached) {
                try {
                    wm?.addView(p, WindowManager.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                        TYPE_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        android.graphics.PixelFormat.TRANSLUCENT
                    ).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; x = -dp(a, 8f) })
                    panelAttached = true
                    p.alpha = 0f
                    p.animate().alpha(1f).setDuration(140L).start()
                } catch (_: Throwable) {
                }
            }
            return
        }
        val dm = a.resources.displayMetrics
        val d = dm.density
        val panelW = (dm.widthPixels * 0.56f).toInt()

        val root = FrameLayout(a).apply {
            // 点空白处关闭
            setOnClickListener { closePanel() }
        }

        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            // ★ 2026-11-29 重做：左侧大圆角 + 半透明白 + 1px 高光边，
            //   和主应用的玻璃卡片是同一套语言（旧版是生硬的白色方块）
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    dp(a, 30f).toFloat(), dp(a, 30f).toFloat(), 0f, 0f,
                    0f, 0f, dp(a, 30f).toFloat(), dp(a, 30f).toFloat()
                )
                gradientType = GradientDrawable.LINEAR_GRADIENT
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(0xF7FFFFFF.toInt(), 0xE8F2F6FF.toInt())
                setStroke(dp(a, 1f), 0x33FFFFFF)
            }
            setPadding(dp(a, 10f), dp(a, 8f), dp(a, 10f), dp(a, 6f))
            setOnClickListener { /* 吃掉点击，避免传给 root 关闭 */ }
        }

        // ★ 顶部一行：标题 + 关闭按钮（没有叉就关不掉，这是个真缺口）
        val headRow = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val close = TextView(a).apply {
            text = "✕"
            textSize = 17f
            setTextColor(0xFFDC2626.toInt())
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { closePanel() }
        }
        val title = TextView(a).apply {
            text = "应用"
            setTextColor(0xFF0F0F10.toInt())
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        card.addView(headRow, LinearLayout.LayoutParams(-1, -2))
        headRow.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        headRow.addView(close, LinearLayout.LayoutParams(dp(a, 28f), dp(a, 28f)))

        val grid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            addView(grid, ViewGroup.LayoutParams(-1, -2))
        }
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(a, 8f)
        })

        // ★ 2026-11-29：底部再放一个明确的「关闭侧边栏」。
        //   只靠右上角小叉，表盘上很容易点不到；这一条同时把属性关掉，
        //   回到 App 里看到的开关状态也是一致的（不会出现"关了又自己回来"）。
        card.addView(TextView(a).apply {
            text = "关闭侧边栏"
            textSize = 10.5f
            gravity = Gravity.CENTER
            setTextColor(0xFFDC2626.toInt())
            isClickable = true
            setPadding(0, dp(a, 8f), 0, dp(a, 2f))
            setOnClickListener {
                closePanel()
                try {
                    val cl = Class.forName("android.os.SystemProperties")
                    val m = cl.getMethod("set", String::class.java, String::class.java)
                    m.invoke(null, "persist.mimupro.sidebar", "0")
                } catch (_: Throwable) {
                }
                removeAll()
            }
        }, LinearLayout.LayoutParams(-1, -2))

        val count = prop(PROP_COUNT)?.toIntOrNull() ?: 0
        val pkgs = (0 until count.coerceIn(0, 12))
            .mapNotNull { prop(PROP_ITEM + it) }
        if (pkgs.isEmpty()) {
            grid.addView(TextView(a).apply {
                text = "还没有添加应用\n在 MIMU Pro → 侧边栏 里选"
                setTextColor(0xFF8A8A8E.toInt())
                textSize = 11.5f
            })
        }
        // ★ 单元格：36dp 圆形图标（浅蓝底）+ 下方 9.5sp 名字，
        //   两列布局。比旧版的「小图标 + 一行小字」更像手表上的应用栏。
        val cellH = dp(a, 60f)
        var row: LinearLayout? = null
        pkgs.forEachIndexed { i, pkg ->
            if (i % 2 == 0) {
                row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row, LinearLayout.LayoutParams(-1, cellH))
            }
            val cell = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener { launch(pkg) }
            }
            // ★ 2026-11-29：按需求**去掉圆形底板**，直接用应用自己的图标（32dp），
            //   名字放下面 —— 就是第一版那种"图标 + 应用名"的排法。
            val icon = ImageView(a)
            val ai = try { a.packageManager.getApplicationInfo(pkg, 0) } catch (_: Throwable) { null }
            if (ai != null) icon.setImageDrawable(a.packageManager.getApplicationIcon(ai))
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
            cell.addView(icon, LinearLayout.LayoutParams(dp(a, 32f), dp(a, 32f)))
            cell.addView(TextView(a).apply {
                text = try { a.packageManager.getApplicationLabel(ai!!).toString() }
                catch (_: Throwable) { pkg.substringAfterLast('.') }
                setTextColor(0xFF3C3C43.toInt())
                textSize = 10f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(0, dp(a, 4f), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
            row?.addView(cell, LinearLayout.LayoutParams(0, cellH, 1f))
        }

        root.addView(card, FrameLayout.LayoutParams(panelW, -1, Gravity.END).apply {
            topMargin = dp(a, 8f)
            bottomMargin = dp(a, 8f)
        })

        val lp = WindowManager.LayoutParams(
            panelW + dp(a, 40f), ViewGroup.LayoutParams.MATCH_PARENT, TYPE_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = -dp(a, 8f)
        }
        try {
            wm?.addView(root, lp)
            panel = root
            panelAttached = true
            // 入场：从右侧 12dp 滑入 + 淡入
            root.alpha = 0f
            root.translationX = dp(a, 16f).toFloat()
            root.animate().alpha(1f).translationX(0f).setDuration(180L).start()
        } catch (t: Throwable) {
            Log.w(TAG, "openPanel fail: ${t.message}")
        }
    }

    private fun closePanel() {
        val p = panel ?: return
        if (!panelAttached) return
        try {
            wm?.removeView(p)
        } catch (_: Throwable) {
        }
        panelAttached = false
    }

    private fun launch(pkg: String) {
        val a = app ?: return
        try {
            val i = a.packageManager.getLaunchIntentForPackage(pkg) ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            a.startActivity(i)
            closePanel()
        } catch (t: Throwable) {
            Log.w(TAG, "launch $pkg: ${t.message}")
        }
    }

    private fun removeAll() {
        closePanel()
        strip?.let {
            try {
                wm?.removeView(it)
            } catch (_: Throwable) {
            }
        }
        strip = null
        panel = null
        panelAttached = false
    }

    private fun dp(c: Context, v: Float): Int =
        (v * c.resources.displayMetrics.density + 0.5f).toInt()

    private fun prop(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }
}
