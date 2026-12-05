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

    /** 图标直径（2026-12-05：42 → 56，使用者反馈"太小，摸不准"）。 */
private const val ICON_DP = 56f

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

        // ★ 2026-12-05 需求：去掉顶部那枚 AI 胶囊。
        //   它当初是照着参考图加的"视觉锚点"，但实际用起来只是一块占高度的蓝色条 ——
        //   侧边栏本来就窄，少一行就多一行图标。关闭仍然有两条路：
        //   点面板外的空白处，或点底部那条「关闭侧边栏」。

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
            textSize = 10f
            gravity = Gravity.CENTER
            // 按截图整体是浅色面板，红字太跳；改成中性灰，仍然可点
            setTextColor(0xFF9A9AA0.toInt())
            isClickable = true
            setPadding(0, dp(a, 7f), 0, dp(a, 1f))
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
        // ★ 2026-12-04 按截图重做单元格：**只有圆形图标，不再带名字**。
        //   图里是一枚枚 40dp 的圆，两列三行，上下留白均匀 ——
        //   名字那条文字会把圆挤扁，也让面板看起来像设置列表而不是"应用栏"。
        //   代价是认不出冷门应用：所以长按不取名，只在无障碍描述里保留应用名。
        val cellH = dp(a, 70f)
        var row: LinearLayout? = null
        pkgs.forEachIndexed { i, pkg ->
            if (i % 2 == 0) {
                row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row, LinearLayout.LayoutParams(-1, cellH))
            }
            val label = try {
                val ai = a.packageManager.getApplicationInfo(pkg, 0)
                a.packageManager.getApplicationLabel(ai).toString()
            } catch (_: Throwable) {
                pkg.substringAfterLast('.')
            }
            // 圆形裁切容器：clipToOutline + OVAL 背景 = 应用图标被裁成正圆
            val wrap = FrameLayout(a).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x14000000)
                }
                clipToOutline = true
                isClickable = true
                contentDescription = label
                setOnClickListener { launch(pkg) }
                // ★ 2026-12-05 需求：侧边栏里直接增删排序，不必回 App 操作。
                //   长按弹出三个动作（上移 / 下移 / 移除）—— 短按仍然是启动应用。
                setOnLongClickListener {
                    showItemMenu(it, i)
                    true
                }
            }
            val icon = ImageView(a)
            try {
                val ai = a.packageManager.getApplicationInfo(pkg, 0)
                icon.setImageDrawable(a.packageManager.getApplicationIcon(ai))
            } catch (_: Throwable) {
            }
            icon.scaleType = ImageView.ScaleType.CENTER_CROP
            wrap.addView(icon, FrameLayout.LayoutParams(-1, -1))
            val cell = FrameLayout(a).apply { isClickable = false }
            cell.addView(wrap, FrameLayout.LayoutParams(dp(a, ICON_DP), dp(a, ICON_DP), Gravity.CENTER))
            row?.addView(cell, LinearLayout.LayoutParams(0, cellH, 1f))
        }

        // ★ 2026-12-05 需求：末尾一个「＋」，点它打开 MIMU Pro 的侧边栏设置去挑应用。
        //   两列布局，所以先补到偶数位，让「＋」单独占最后一格。
        if (pkgs.size % 2 == 0 || pkgs.isEmpty()) {
            row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(row, LinearLayout.LayoutParams(-1, cellH))
        }
        val addCell = FrameLayout(a).apply {
            isClickable = true
            setOnClickListener { launchSidebarSettings() }
        }
        val addCircle = FrameLayout(a).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x1A1187FF)
            }
            clipToOutline = true
        }
        addCircle.addView(TextView(a).apply {
            text = "＋"
            textSize = 20f
            setTextColor(0xFF1187FF.toInt())
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-1, -1))
        addCell.addView(
            addCircle,
            FrameLayout.LayoutParams(dp(a, ICON_DP), dp(a, ICON_DP), Gravity.CENTER)
        )
        row?.addView(addCell, LinearLayout.LayoutParams(0, cellH, 1f))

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

    /** 打开 MIMU Pro 自己（AI 胶囊用）。 */
    private fun launchSelf() {
        // 这里跑在 SystemUI 进程里，本进程没有 Activity，
        // 只能借宿主的 Application 起一个 NEW_TASK 的 Intent。
        val ctx = app ?: return
        try {
            closePanel()
            val i = android.content.Intent()
                .setClassName(
                    "com.mimu.ui.pro",
                    "com.mimu.ui.pro.MainActivity"
                )
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (_: Throwable) {
        }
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

    /** 写系统属性（SystemUI 有 system 权限，可直接写）。 */
    private fun setProp(key: String, value: String) {
        try {
            val cls = Class.forName("android.os.SystemProperties")
            val m = cls.getMethod("set", String::class.java, String::class.java)
            m.invoke(null, key, value)
        } catch (_: Throwable) {
        }
    }

    /** 读当前侧边栏应用列表（按属性顺序）。 */
    private fun readList(): MutableList<String> {
        val count = prop(PROP_COUNT)?.toIntOrNull() ?: 0
        return (0 until count.coerceIn(0, 12))
            .mapNotNull { prop(PROP_ITEM + it)?.takeIf { p -> p.isNotBlank() } }
            .toMutableList()
    }

    /**
     * 写回应用列表。
     *
     * ★ 关键：先把旧的多余槽位清成空串，再写 count ——
     *   否则删掉一项之后，旧的第 N 个属性还留着包名，
     *   下次读 count 变小时虽然读不到它，但一旦再添加就会"复活"。
     */
    private fun writeList(list: List<String>) {
        val oldCount = prop(PROP_COUNT)?.toIntOrNull() ?: 0
        val maxSlot = maxOf(oldCount, list.size, 12)
        for (i in 0 until maxSlot) {
            setProp(PROP_ITEM + i, list.getOrElse(i) { "" })
        }
        setProp(PROP_COUNT, list.size.toString())
    }

    /** 长按图标弹出的就地菜单：上移 / 下移 / 移除。 */
    private fun showItemMenu(anchor: View, index: Int) {
        // ★ 这里是**类级方法**，不在 buildPanel 的作用域里，
        //   所以拿不到那边叫 `a` 的局部 Context —— 只能走类成员 app。
        val a = app ?: return
        val list = readList()
        if (index !in list.indices) return

        val menu = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(a, 14f).toFloat()
                setColor(0xF7FFFFFF.toInt())
                setStroke(dp(a, 1f), 0x1A000000)
            }
            setPadding(dp(a, 4f), dp(a, 4f), dp(a, 4f), dp(a, 4f))
        }

        fun row(label: String, danger: Boolean, act: () -> Unit) {
            menu.addView(TextView(a).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(if (danger) 0xFFDC2626.toInt() else 0xFF0F0F10.toInt())
                setPadding(dp(a, 16f), dp(a, 8f), dp(a, 16f), dp(a, 8f))
                isClickable = true
                setOnClickListener { act() }
            }, LinearLayout.LayoutParams(-1, -2))
        }

        val popup = android.widget.PopupWindow(
            menu, dp(a, 84f), ViewGroup.LayoutParams.WRAP_CONTENT, true
        ).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(null)
        }

        fun apply(newList: List<String>, tip: String) {
            writeList(newList)
            popup.dismiss()
            // 属性变了，但已经画好的 View 不会自己更新 —— 直接关掉让使用者重新呼出，
            // 比在 SystemUI 里做一套局部刷新逻辑可靠得多（这里没有 Compose 的状态树）。
            closePanel()
            android.widget.Toast.makeText(a, tip, android.widget.Toast.LENGTH_SHORT).show()
        }

        row("上移", false) {
            if (index == 0) {
                popup.dismiss()
            } else {
                val m = list.toMutableList()
                val tmp = m[index]
                m[index] = m[index - 1]
                m[index - 1] = tmp
                apply(m, "已上移")
            }
        }
        row("下移", false) {
            if (index >= list.size - 1) {
                popup.dismiss()
            } else {
                val m = list.toMutableList()
                val tmp = m[index]
                m[index] = m[index + 1]
                m[index + 1] = tmp
                apply(m, "已下移")
            }
        }
        row("移除", true) {
            val m = list.toMutableList()
            m.removeAt(index)
            apply(m, "已移除")
        }

        try {
            popup.showAsDropDown(anchor, -dp(a, 8f), -dp(a, ICON_DP))
        } catch (_: Throwable) {
            popup.dismiss()
        }
    }

    /** 「＋」：打开 App 的侧边栏设置页去挑应用。 */
    private fun launchSidebarSettings() {
        val ctx = app ?: return
        try {
            closePanel()
            ctx.startActivity(
                android.content.Intent()
                    .setClassName("com.mimu.ui.pro", "com.mimu.ui.pro.MainActivity")
                    .putExtra("route", "sidebar")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {
        }
    }

    private fun prop(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }
}
