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
 * SidebarHook —— 侧边栏面板（2026-12-05 第二次重写，**只管显示与启动**）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  边界（这次定死，不再往回加）
 * ══════════════════════════════════════════════════════════════════════
 *  面板**不提供任何修改入口**：没有「＋」、没有长按菜单、不能拖、不能删。
 *  加应用、删应用、排顺序，全部在应用内「设置 → 侧边栏」里做。
 *
 *  为什么这样反而更好：
 *    · 这块屏只有 368×448，面板宽度不到 210dp。在这么小的浮层里做拖拽、
 *      做应用挑选、做删除，每个动作都要和"点一下启动"抢手势，怎么做都别扭；
 *    · 管理是低频操作，放进应用里能看清图标和名字、慢慢排；
 *      面板是高频操作，只该有一个动作：点开；
 *    · 上一版面板和应用各有一套写入口，数据双源、互相覆盖。
 *      这版让"写"只发生在一个地方，那类问题从结构上消失。
 *
 *  数据：属性 persist.mimupro.sb.*，应用侧写入；这里只读。
 *  每秒比对一次列表签名，变了就重建面板 —— 面板不缓存，所以不会显示旧内容。
 */
object SidebarHook {

    private const val TAG = "MIMUPro/Sidebar"

    private const val PROP_ON = "persist.mimupro.sidebar"
    private const val PROP_COUNT = "persist.mimupro.sb.count"
    private const val PROP_ITEM = "persist.mimupro.sb."

    private const val TYPE_OVERLAY = 2010          // TYPE_SYSTEM_ALERT
    /** 与 core/Sidebar.MAX_APPS 保持一致：两列 × 8 行，上限 15。 */
    private const val MAX_APPS = 15
    private const val ICON_DP = 56f
    private const val CELL_DP = 70f

    private var app: Application? = null
    private var wm: WindowManager? = null
    private var running = false
    private val main = Handler(Looper.getMainLooper())

    private var handle: View? = null

    /** 面板根视图（null = 没打开）。 */
    private var panel: FrameLayout? = null
    private var panelAttached = false

    /** 面板当前显示的是哪个列表 —— 用来发现"应用里刚改过"。 */
    private var shownSig = ""

    private fun dp(v: Float): Int {
        val d = app?.resources?.displayMetrics?.density ?: 2f
        return (v * d + 0.5f).toInt()
    }

    // ══════════════════════════════════════════════════════════════════
    //  入口
    // ══════════════════════════════════════════════════════════════════

    fun install(a: Application) {
        if (running) return
        running = true
        app = a
        wm = a.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        main.post(tick)
        Log.i(TAG, "installed (SystemUI-hosted)")
    }

    private val tick = object : Runnable {
        override fun run() {
            runCatching { sync() }.onFailure { Log.w(TAG, "sync: ${it.message}") }
            main.postDelayed(this, 1000L)
        }
    }

    private fun sync() {
        val on = prop(PROP_ON) == "1"
        if (on) {
            if (handle == null) addHandle()
            // 应用里改了列表：面板开着就重建，关着不用管（下次打开自然是最新的）
            if (panelAttached) {
                val sig = readList().joinToString("|")
                if (sig != shownSig) rebuild()
            }
        } else {
            if (handle != null) teardown()
            if (panel != null) closePanel(instant = true)
        }
    }

    // ══════════════════════════════════════════════════════════════════
    //  右缘把手
    // ══════════════════════════════════════════════════════════════════

    private fun addHandle() {
        val a = app ?: return
        val v = View(a).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(7f).toFloat()   // 全圆角 → 胶囊形
                setColor(Color.WHITE)
                alpha = 205
            }
            setOnTouchListener(object : View.OnTouchListener {
                private var downY = 0f
                private var downAt = 0L
                override fun onTouch(view: View, e: MotionEvent): Boolean {
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = e.rawY
                            downAt = System.currentTimeMillis()
                            view.alpha = 1f
                        }
                        MotionEvent.ACTION_UP -> {
                            view.alpha = 0.82f
                            // 轻点、或向左滑一下都算打开 —— 小屏上"滑 20dp"经常滑不准
                            val quick = System.currentTimeMillis() - downAt < 600
                            Log.i(TAG, "handle tap")
                            if (quick || e.rawY - downY > -dp(40f)) openPanel()
                        }
                    }
                    return true
                }
            })
        }
        val lp = WindowManager.LayoutParams(
            dp(7f), dp(68f), TYPE_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 2
        }
        runCatching {
            wm?.addView(v, lp)
            handle = v
            Log.i(TAG, "handle added")
        }.onFailure { Log.w(TAG, "addHandle fail: ${it.message}") }
    }

    private fun teardown() {
        closePanel(instant = true)
        handle?.let { runCatching { wm?.removeView(it) } }
        handle = null
    }

    // ══════════════════════════════════════════════════════════════════
    //  面板
    // ══════════════════════════════════════════════════════════════════

    private fun panelLp(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, TYPE_OVERLAY,
            // 铺满全屏：面板只占右边一条，但空白处也要能收到点击，
            // 否则"点屏幕另一边收起"根本点不到
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 0
        }

    private fun openPanel() {
        if (panel != null) return
        attach(animateIn = true)
    }

    private fun rebuild() {
        removePanelView()
        attach(animateIn = false)
    }

    private fun attach(animateIn: Boolean) {
        val a = app ?: return
        val list = readList()
        val root = buildPanel(list) ?: return
        runCatching {
            wm?.addView(root, panelLp())
            panel = root
            panelAttached = true
            shownSig = list.joinToString("|")
            Log.i(TAG, "panel attached, apps=${list.size}")
            if (animateIn) {
                root.alpha = 0f
                root.translationX = dp(18f).toFloat()
                root.animate().alpha(1f).translationX(0f).setDuration(180L).start()
            }
        }.onFailure {
            // 挂不上去时把原因留下来：之前这里只吞异常，现象就是"点了没反应"
            Log.w(TAG, "openPanel fail: ${it.javaClass.simpleName} ${it.message}")
        }
    }

    private fun removePanelView() {
        panel?.let { p -> runCatching { wm?.removeView(p) } }
        panel = null
        panelAttached = false
        shownSig = ""
    }

    private fun closePanel(instant: Boolean = false) {
        val p = panel ?: return
        if (instant) {
            removePanelView()
            return
        }
        // 先把引用清掉：淡出期间再点一次关闭，不该重复操作同一棵树
        panel = null
        panelAttached = false
        shownSig = ""
        p.animate()
            .alpha(0f).scaleX(0.97f).scaleY(0.97f)
            .setDuration(130L)
            .withEndAction { runCatching { wm?.removeView(p) } }
            .start()
    }

    private fun buildPanel(list: List<String>): FrameLayout? {
        val a = app ?: return null
        val width = (a.resources.displayMetrics.widthPixels * 0.58f).toInt()

        val root = FrameLayout(a).apply {
            setOnClickListener { closePanel() }   // 点空白收起
        }

        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                // 左侧大圆角、右侧贴边直角 —— 从屏幕右边滑出来的一张卡片
                cornerRadii = floatArrayOf(
                    dp(28f).toFloat(), dp(28f).toFloat(), 0f, 0f,
                    0f, 0f, dp(28f).toFloat(), dp(28f).toFloat()
                )
                gradientType = GradientDrawable.LINEAR_GRADIENT
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(0xF8FFFFFF.toInt(), 0xEAF2F6FC.toInt())
                setStroke(dp(1f), 0x33FFFFFF)
            }
            setPadding(dp(10f), dp(9f), dp(10f), dp(6f))
            setOnClickListener { /* 吃掉点击，别传给 root */ }
        }

        card.addView(TextView(a).apply {
            text = "应用"
            textSize = 10.5f
            setTextColor(0xFF9CA3AF.toInt())
            setPadding(dp(2f), dp(1f), 0, dp(7f))
        }, LinearLayout.LayoutParams(-1, -2))

        val grid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            addView(grid, ViewGroup.LayoutParams(-1, -2))
        }
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        if (list.isEmpty()) {
            // 面板不再给「＋」：添加统一在应用里做，这里只说清去哪儿加
            grid.addView(TextView(a).apply {
                text = "还没有应用\n在 MIMU Pro → 设置 → 侧边栏 里添加"
                setTextColor(0xFF9CA3AF.toInt())
                textSize = 11f
                setPadding(0, dp(6f), 0, dp(10f))
            })
        }

        var row: LinearLayout? = null
        list.forEachIndexed { i, pkg ->
            if (i % 2 == 0) {
                row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row, LinearLayout.LayoutParams(-1, dp(CELL_DP)))
            }
            row?.addView(appCell(a, pkg), LinearLayout.LayoutParams(0, dp(CELL_DP), 1f))
        }

        card.addView(TextView(a).apply {
            text = "关闭"
            textSize = 10.5f
            gravity = Gravity.CENTER
            setTextColor(0xFF9A9AA0.toInt())
            isClickable = true
            setPadding(0, dp(7f), 0, dp(2f))
            setOnClickListener { closePanel() }
        }, LinearLayout.LayoutParams(-1, -2))

        root.addView(card, FrameLayout.LayoutParams(width, -1, Gravity.END).apply {
            topMargin = dp(8f)
            bottomMargin = dp(8f)
        })
        return root
    }

    /** 一个应用格：圆形图标，点一下启动。 */
    private fun appCell(a: Application, pkg: String): View {
        val wrap = FrameLayout(a).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x14000000)
            }
            clipToOutline = true
            contentDescription = runCatching {
                a.packageManager.getApplicationLabel(
                    a.packageManager.getApplicationInfo(pkg, 0)
                ).toString()
            }.getOrDefault(pkg)
            isClickable = true
            setOnClickListener { launch(pkg, this) }
            // 按下的即时反馈：缩到 0.88 并压暗，松手弹回
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.animate()
                        .scaleX(0.88f).scaleY(0.88f).alpha(0.72f)
                        .setDuration(90L).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate()
                        .scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(150L).start()
                }
                false   // 不消费：click 仍由 View 自己处理
            }
        }
        val icon = ImageView(a)
        runCatching { icon.setImageDrawable(a.packageManager.getApplicationIcon(pkg)) }
        icon.scaleType = ImageView.ScaleType.CENTER_CROP
        wrap.addView(icon, FrameLayout.LayoutParams(-1, -1))

        val slot = FrameLayout(a)
        slot.addView(wrap, FrameLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER))
        return slot
    }

    /**
     * 启动应用，并给面板一段退场。
     *
     * 顺序：被点的图标放大淡出 → 整片面板淡出微缩（170ms）→ 再 startActivity。
     * 反过来的话 Activity 会立刻抢占窗口，动画被截断，看到的就是"啪一下换屏"。
     */
    private fun launch(pkg: String, tapped: View) {
        val a = app ?: return
        val intent = runCatching { a.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        if (intent == null) return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        val p = panel
        if (p == null) {
            runCatching { a.startActivity(intent) }
            return
        }
        panel = null
        panelAttached = false
        shownSig = ""

        tapped.animate().scaleX(1.08f).scaleY(1.08f).alpha(0f).setDuration(170L).start()
        p.animate()
            .alpha(0f).scaleX(0.96f).scaleY(0.96f)
            .setDuration(170L)
            .withEndAction {
                runCatching { wm?.removeView(p) }
                runCatching { a.startActivity(intent) }
            }
            .start()
    }

    // ══════════════════════════════════════════════════════════════════
    //  属性读取（应用侧写入，这里只读）
    // ══════════════════════════════════════════════════════════════════

    private fun readList(): List<String> {
        val count = prop(PROP_COUNT)?.toIntOrNull() ?: 0
        return (0 until count.coerceIn(0, MAX_APPS))
            .mapNotNull { prop(PROP_ITEM + it)?.takeIf { p -> p.isNotBlank() } }
    }

    private fun prop(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }
}
