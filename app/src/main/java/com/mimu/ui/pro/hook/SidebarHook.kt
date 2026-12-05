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
 * SidebarHook —— 侧边栏面板（2026-12-05 整体重写）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么整份重写，而不是继续修
 * ══════════════════════════════════════════════════════════════════════
 *  旧版把面板做成「建一次、反复用」：收起时只把视图从窗口上摘下来，对象留着。
 *  于是所有"显示不对"的问题都变成了状态同步问题 —— 复用前要判断列表变没变、
 *  列表变了要重建、重建时不能把手势打断…… 每修一处就冒一处。
 *  这版直接把这条路堵死：**打开就建，关闭就拆，不缓存**。
 *  重新建十来个圆圈在这个尺寸上是毫秒级，换来的是"眼睛看到的一定是当前数据"。
 *
 *  数据只有一份：系统属性（persist.mimupro.sb.*）。
 *  面板读写它，应用侧也读写它，没有第二份副本可以打架。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  交互
 * ══════════════════════════════════════════════════════════════════════
 *  右缘白色小条 → 点一下或向左滑 → 面板从右侧滑入
 *  点图标       → 启动应用（整片图标一起放大淡出，再起 Activity）
 *  长按图标     → 抬起，跟着手指走；松手落位
 *  拖到左侧空白 → 松手即移除
 *  点 "＋"      → 就地浮出应用列表，选一个加入
 *  点面板外/关闭 → 收起
 */
object SidebarHook {

    private const val TAG = "MIMUPro/Sidebar"

    private const val PROP_ON = "persist.mimupro.sidebar"
    private const val PROP_COUNT = "persist.mimupro.sb.count"
    private const val PROP_ITEM = "persist.mimupro.sb."

    private const val TYPE_OVERLAY = 2010          // TYPE_SYSTEM_ALERT
    private const val MAX_APPS = 12
    private const val ICON_DP = 56f
    private const val CELL_DP = 70f

    /** 长按判定：手表的触摸采样偏低，400ms 比系统默认的 500ms 更跟手。 */
    private const val LONG_PRESS_MS = 400L

    private var app: Application? = null
    private var wm: WindowManager? = null
    private var running = false
    private val main = Handler(Looper.getMainLooper())

    // ── 把手 ──
    private var handle: View? = null

    // ── 面板（null 表示没打开） ──
    private var panel: FrameLayout? = null
    private var panelAttached = false

    /** 面板当前显示的列表（拖动时按它算顺序，落手后再写回属性）。 */
    private var shown: MutableList<String> = ArrayList()

    /** 每个应用的圆形容器，按显示顺序；拖动时靠它们算落点。 */
    private var cells: MutableList<View> = ArrayList()

    /** 面板是按哪个列表画出来的 —— 打开期间别处改了列表就靠它发现。 */
    private var shownSig = ""

    /** 面板左边界在屏幕上的位置（拖到它左边 = 移除）。 */
    private var cardLeft = 0f

    // ── 选择浮层 ──
    private var picker: FrameLayout? = null

    // ── 拖动状态 ──
    private var dragFrom = -1
    private var dragTarget = -1
    private var ghost: View? = null
    private var dropHint: View? = null
    private var pressCell: View? = null
    private var pressIdx = -1
    private var pressPkg = ""
    private var pressAt = 0L
    private var downX = 0f
    private var downY = 0f

    private val longPress = Runnable { beginDrag() }

    private fun dp(v: Float): Int {
        val d = app?.resources?.displayMetrics?.density ?: 2f
        return (v * d + 0.5f).toInt()
    }

    // ══════════════════════════════════════════════════════════════════
    //  入口与巡检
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

    /**
     * 每秒一次：按开关属性挂/摘把手；面板开着时若列表被别处改了就重建。
     *
     * ★ 这里不再有"复用旧面板"的分支 —— 面板要么是当前数据的，要么不存在。
     */
    private fun sync() {
        val on = prop(PROP_ON) == "1"
        if (on) {
            if (handle == null) addHandle()
            if (panelAttached && dragFrom < 0) {
                val sig = readList().joinToString("|")
                if (sig != shownSig) rebuild()
            }
        } else {
            if (handle != null) teardown()
            if (panel != null || picker != null) closeAll(instant = true)
        }
    }

    // ══════════════════════════════════════════════════════════════════
    //  把手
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
                            // 轻点、或向左滑一下都算「打开」——小圆屏上滑 20dp 经常滑不准
                            val quick = System.currentTimeMillis() - downAt < 600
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
        }.onFailure { Log.w(TAG, "addHandle fail: ${it.message}") }
    }

    // ══════════════════════════════════════════════════════════════════
    //  面板：开 / 关 / 重建
    // ══════════════════════════════════════════════════════════════════

    private fun panelLp(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, TYPE_OVERLAY,
            // 窗口铺满全屏：面板只占右边一条，但**空白处也要能收到点击**，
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
        buildAndAttach(animateIn = true)
    }

    /** 列表变了就拆掉重建 —— 不缓存，也就不会出现旧内容。 */
    private fun rebuild() {
        removePanel()
        buildAndAttach(animateIn = false)
    }

    private fun buildAndAttach(animateIn: Boolean) {
        val a = app ?: return
        val list = readList()
        val root = buildPanel(list) ?: return
        shown = list.toMutableList()
        runCatching {
            wm?.addView(root, panelLp())
            panel = root
            panelAttached = true
            shownSig = list.joinToString("|")
            if (animateIn) {
                root.alpha = 0f
                root.translationX = dp(18f).toFloat()
                root.animate().alpha(1f).translationX(0f).setDuration(180L).start()
            }
        }.onFailure { Log.w(TAG, "openPanel fail: ${it.message}") }
    }

    /** 摘掉面板视图（不做动画）。 */
    private fun removePanel() {
        main.removeCallbacks(longPress)
        endDrag(commit = false)
        panel?.let { p ->
            runCatching { wm?.removeView(p) }
        }
        panel = null
        panelAttached = false
        cells = ArrayList()
        shownSig = ""
    }

    /** 收起（带淡出）。[instant] 用于关掉开关时立即消失。 */
    private fun closePanel(instant: Boolean = false) {
        val p = panel ?: return
        main.removeCallbacks(longPress)
        endDrag(commit = false)
        if (instant) {
            removePanel()
            return
        }
        panelAttached = false
        // 立刻把引用清掉：动画期间再触发一次关闭，不应该重复操作同一棵树
        panel = null
        p.animate()
            .alpha(0f).scaleX(0.97f).scaleY(0.97f)
            .setDuration(130L)
            .withEndAction { runCatching { wm?.removeView(p) } }
            .start()
    }

    private fun closeAll(instant: Boolean) {
        dismissPicker(instant)
        closePanel(instant)
    }

    private fun teardown() {
        closeAll(instant = true)
        handle?.let { runCatching { wm?.removeView(it) } }
        handle = null
    }

    // ══════════════════════════════════════════════════════════════════
    //  面板视图
    // ══════════════════════════════════════════════════════════════════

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
            text = if (list.isEmpty()) "应用" else "应用 · 长按可拖动排序"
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

        cells = ArrayList()
        if (list.isEmpty()) {
            grid.addView(TextView(a).apply {
                text = "还没有应用\n点下面的 ＋ 添加"
                setTextColor(0xFF9CA3AF.toInt())
                textSize = 11.5f
                setPadding(0, dp(4f), 0, dp(10f))
            })
        }

        var row: LinearLayout? = null
        list.forEachIndexed { i, pkg ->
            if (i % 2 == 0) {
                row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row, LinearLayout.LayoutParams(-1, dp(CELL_DP)))
            }
            row?.addView(appCell(a, pkg, i), LinearLayout.LayoutParams(0, dp(CELL_DP), 1f))
        }

        // 「＋」补到偶数位，单独占最后一格
        if (list.isEmpty() || list.size % 2 == 0) {
            row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(row, LinearLayout.LayoutParams(-1, dp(CELL_DP)))
        }
        row?.addView(plusCell(a), LinearLayout.LayoutParams(0, dp(CELL_DP), 1f))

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

        // 卡片左边界要等布局完成才知道；拖动时用它判断"是不是拖到面板外了"
        root.post {
            cardLeft = (root.width - width).toFloat()
        }
        return root
    }

    /** 一个应用格：圆形图标，短按启动，长按抬起。 */
    private fun appCell(a: Application, pkg: String, index: Int): View {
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
            // ★ 整段手势自己接管：系统的 click/longClick 一旦触发就收不到后续 MOVE，
            //   做不了"按住拖"。轻点改为在 UP 分支里自己判定。
            setOnTouchListener { v, e -> onCellTouch(v, e, index, pkg) }
        }
        val icon = ImageView(a)
        runCatching { icon.setImageDrawable(a.packageManager.getApplicationIcon(pkg)) }
        icon.scaleType = ImageView.ScaleType.CENTER_CROP
        wrap.addView(icon, FrameLayout.LayoutParams(-1, -1))

        val slot = FrameLayout(a)
        slot.addView(wrap, FrameLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER))
        cells.add(wrap)
        return slot
    }

    /** 「＋」格。 */
    private fun plusCell(a: Application): View {
        val circle = FrameLayout(a).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x1A1187FF)
            }
            clipToOutline = true
            setOnClickListener { showPicker() }
        }
        circle.addView(TextView(a).apply {
            text = "＋"
            textSize = 20f
            setTextColor(0xFF1187FF.toInt())
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-1, -1))

        val slot = FrameLayout(a)
        slot.addView(circle, FrameLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER))
        return slot
    }

    // ══════════════════════════════════════════════════════════════════
    //  触摸：轻点启动 / 长按拖动 / 拖出移除
    // ══════════════════════════════════════════════════════════════════

    private fun onCellTouch(v: View, e: MotionEvent, index: Int, pkg: String): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressAt = System.currentTimeMillis()
                downX = e.rawX
                downY = e.rawY
                pressCell = v
                pressIdx = index
                pressPkg = pkg
                v.animate().scaleX(0.88f).scaleY(0.88f).alpha(0.72f).setDuration(90L).start()
                main.removeCallbacks(longPress)
                main.postDelayed(longPress, LONG_PRESS_MS)
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragFrom < 0) {
                    // 还没到长按时长手指就移动了：这是想滚面板，不是想拖图标。
                    // 撤掉长按、把事件交还 ScrollView —— 不这么做的话面板内容一多就滚不动。
                    if (Math.abs(e.rawY - downY) > dp(8f) || Math.abs(e.rawX - downX) > dp(8f)) {
                        main.removeCallbacks(longPress)
                        resetPress()
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                } else {
                    moveDrag(e)
                }
            }

            MotionEvent.ACTION_UP -> {
                main.removeCallbacks(longPress)
                if (dragFrom < 0) {
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(150L).start()
                    // 轻点：没超时才算，长按抬起后原地松手不算点击
                    if (System.currentTimeMillis() - pressAt < LONG_PRESS_MS) {
                        launch(pkg, v)
                    }
                } else {
                    endDrag(commit = true)
                }
                resetPress()
            }

            MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(longPress)
                endDrag(commit = false)
                resetPress()
            }
        }
        return true
    }

    private fun resetPress() {
        pressCell?.animate()?.scaleX(1f)?.scaleY(1f)?.alpha(1f)?.setDuration(150L)?.start()
        pressCell = null
        pressIdx = -1
        pressPkg = ""
    }

    /**
     * 长按到点：把这一格"拿起来"。
     *
     * 造一个跟手的影子，而不是搬动原视图 —— 原格留在网格里变淡，
     * 影子浮在最上层。这样整段手势里不需要重建网格，MOVE/UP 不会丢。
     */
    private fun beginDrag() {
        val a = app ?: return
        val source = pressCell ?: return
        val root = panel ?: return
        if (dragFrom >= 0) return
        val pkg = pressPkg
        val idx = pressIdx
        if (pkg.isBlank() || idx < 0) return

        val size = dp(ICON_DP * 1.06f)
        val g = FrameLayout(a).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x22000000)
            }
            clipToOutline = true
            elevation = dp(10f).toFloat()   // 阴影抬起来 = "离开桌面"
            alpha = 0f
        }
        val iv = ImageView(a)
        runCatching { iv.setImageDrawable(a.packageManager.getApplicationIcon(pkg)) }
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        g.addView(iv, FrameLayout.LayoutParams(-1, -1))
        root.addView(g, FrameLayout.LayoutParams(size, size))

        // 影子先落在原格中心
        val cellPos = IntArray(2)
        val rootPos = IntArray(2)
        source.getLocationOnScreen(cellPos)
        root.getLocationOnScreen(rootPos)
        g.translationX = cellPos[0] - rootPos[0] + source.width / 2f - size / 2f
        g.translationY = cellPos[1] - rootPos[1] + source.height / 2f - size / 2f
        g.animate().alpha(1f).scaleX(1.08f).scaleY(1.08f).setDuration(90L).start()

        source.animate().alpha(0.22f).scaleX(1f).scaleY(1f).setDuration(90L).start()

        // 左侧提示：否则"拖到左边能删"没人猜得到
        val hint = TextView(a).apply {
            text = "拖到这里移除"
            textSize = 10.5f
            setTextColor(0xFF9A9AA0.toInt())
            gravity = Gravity.CENTER
            alpha = 0f
        }
        root.addView(hint, FrameLayout.LayoutParams(dp(96f), dp(30f)).apply {
            leftMargin = dp(6f)
            topMargin = dp(56f)
        })
        hint.animate().alpha(1f).setDuration(120L).start()

        ghost = g
        dropHint = hint
        dragFrom = idx
        dragTarget = idx

        runCatching {
            val vib = a.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            vib?.vibrate(12L)
        }
        source.parent?.requestDisallowInterceptTouchEvent(true)
    }

    /** 手指移动：影子跟手 + 算落点。 */
    private fun moveDrag(e: MotionEvent) {
        val g = ghost ?: return
        val root = panel ?: return
        val rootPos = IntArray(2)
        root.getLocationOnScreen(rootPos)
        val w = g.width.toFloat()
        val h = g.height.toFloat()
        g.translationX = e.rawX - rootPos[0] - w / 2f
        g.translationY = e.rawY - rootPos[1] - h / 2f - dp(10f)

        val cx = e.rawX - rootPos[0]
        val cy = e.rawY - rootPos[1]

        // 落在面板左边 = 移除
        var best = -1
        if (cardsReady() && cx > cardLeft) {
            var bestDist = Float.MAX_VALUE
            val pos = IntArray(2)
            cells.forEachIndexed { i, c ->
                c.getLocationOnScreen(pos)
                val dx = cx - (pos[0] - rootPos[0] + c.width / 2f)
                val dy = cy - (pos[1] - rootPos[1] + c.height / 2f)
                val d = dx * dx + dy * dy
                if (d < bestDist) { bestDist = d; best = i }
            }
            // 离得太远就不改落点，避免手指在空白处时乱跳
            if (bestDist > dp(110f) * dp(110f)) best = dragTarget
        }

        if (best != dragTarget) {
            cells.getOrNull(dragTarget)?.animate()
                ?.scaleX(1f)?.scaleY(1f)?.setDuration(110L)?.start()
            cells.getOrNull(best)?.animate()
                ?.scaleX(1.12f)?.scaleY(1.12f)?.setDuration(110L)?.start()
            dragTarget = best
            dropHint?.alpha = if (best < 0) 1f else 0.4f
        }
    }

    private fun cardsReady() = cardLeft > 0f

    /**
     * 落手。[commit] 为 false 只清痕迹（手势被打断、面板被关）。
     */
    private fun endDrag(commit: Boolean) {
        if (dragFrom < 0) {
            ghost?.let { runCatching { (it.parent as? ViewGroup)?.removeView(it) } }
            dropHint?.let { runCatching { (it.parent as? ViewGroup)?.removeView(it) } }
            ghost = null
            dropHint = null
            return
        }
        val from = dragFrom
        val to = dragTarget
        dragFrom = -1
        dragTarget = -1

        cells.forEach { c -> c.animate().scaleX(1f).scaleY(1f).setDuration(110L).start() }
        pressCell?.animate()?.alpha(1f)?.setDuration(110L)?.start()
        ghost?.let { runCatching { (it.parent as? ViewGroup)?.removeView(it) } }
        dropHint?.let { runCatching { (it.parent as? ViewGroup)?.removeView(it) } }
        ghost = null
        dropHint = null

        if (!commit) return
        val a = app ?: return
        val list = shown.toMutableList()
        if (from !in list.indices) return

        if (to < 0) {
            val name = labelOf(list[from])
            list.removeAt(from)
            writeList(list)
            rebuild()
            toast(a, "已移除「$name」")
            return
        }
        if (to == from) {
            // 原地放下：什么都不用改
            return
        }
        val moved = list.removeAt(from)
        list.add(to.coerceIn(0, list.size), moved)
        writeList(list)
        rebuild()
    }

    private fun labelOf(pkg: String): String {
        val a = app ?: return pkg
        return runCatching {
            a.packageManager.getApplicationLabel(
                a.packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        }.getOrDefault(pkg)
    }

    // ══════════════════════════════════════════════════════════════════
    //  启动应用
    // ══════════════════════════════════════════════════════════════════

    /**
     * 启动应用，并给面板一段退场。
     *
     * 顺序是：图标一起放大淡出（170ms）→ 再 startActivity。
     * 反过来的话 Activity 会立刻抢占窗口，动画全被截断，看到的就是"啪一下换屏"。
     */
    private fun launch(pkg: String, tapped: View) {
        val a = app ?: return
        val intent = runCatching { a.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        val p = panel ?: run {
            runCatching { a.startActivity(intent) }
            return
        }
        panel = null
        panelAttached = false

        tapped.animate().scaleX(1.08f).scaleY(1.08f).alpha(0f).setDuration(170L).start()
        cells.forEach { c ->
            if (c !== tapped) {
                c.animate().scaleX(1.05f).scaleY(1.05f).alpha(0f).setDuration(170L).start()
            }
        }
        p.animate()
            .alpha(0f).scaleX(0.96f).scaleY(0.96f)
            .setDuration(170L)
            .withEndAction {
                runCatching { wm?.removeView(p) }
                cells = ArrayList()
                runCatching { a.startActivity(intent) }
            }
            .start()
    }

    // ══════════════════════════════════════════════════════════════════
    //  选应用
    // ══════════════════════════════════════════════════════════════════

    private fun showPicker() {
        if (picker != null) return
        val a = app ?: return
        val already = readList()
        val pm = a.packageManager
        val items = runCatching {
            pm.getInstalledApplications(0)
                .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                .filter { it.packageName !in already }
                .filter { it.packageName != "com.mimu.ui.pro" }
                .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        }.getOrDefault(emptyList())

        // 关掉面板再弹选择层，避免两层互相盖住、点击穿透
        closePanel(instant = true)

        val width = (a.resources.displayMetrics.widthPixels * 0.6f).toInt()
        val root = FrameLayout(a).apply { setOnClickListener { dismissPicker() } }

        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    dp(28f).toFloat(), dp(28f).toFloat(), 0f, 0f,
                    0f, 0f, dp(28f).toFloat(), dp(28f).toFloat()
                )
                setColor(0xF8FFFFFF.toInt())
                setStroke(dp(1f), 0x33000000)
            }
            setPadding(dp(10f), dp(9f), dp(10f), dp(8f))
            setOnClickListener { }
        }

        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(a).apply {
            text = "添加应用"
            textSize = 12f
            setTextColor(0xFF0F0F10.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(TextView(a).apply {
            text = "✕"
            textSize = 12f
            setTextColor(0xFF9A9AA0.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(2f), dp(6f), dp(2f))
            isClickable = true
            setOnClickListener { dismissPicker() }
        }, LinearLayout.LayoutParams(-2, -2))
        card.addView(head, LinearLayout.LayoutParams(-1, -2))

        val list = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4f), 0, 0)
        }
        if (items.isEmpty()) {
            list.addView(TextView(a).apply {
                text = if (already.size >= MAX_APPS) "已经放满了（${MAX_APPS} 个）"
                else "能加的都加进来了"
                setTextColor(0xFF9CA3AF.toInt())
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(dp(6f), dp(20f), dp(6f), dp(20f))
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            items.forEach { ai ->
                val pkg = ai.packageName
                val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
                val line = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(2f), dp(6f), dp(2f), dp(6f))
                    isClickable = true
                    setOnTouchListener { v, e ->
                        if (e.actionMasked == MotionEvent.ACTION_DOWN)
                            v.animate().alpha(0.55f).setDuration(70L).start()
                        else v.animate().alpha(1f).setDuration(120L).start()
                        false
                    }
                    setOnClickListener {
                        val next = readList().toMutableList()
                        if (pkg !in next && next.size < MAX_APPS) {
                            next.add(pkg)
                            writeList(next)
                        }
                        dismissPicker()
                        buildAndAttach(animateIn = true)
                        toast(a, "已添加「$label」")
                    }
                }
                val box = FrameLayout(a).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0x12000000)
                    }
                    clipToOutline = true
                }
                val iv = ImageView(a)
                runCatching { iv.setImageDrawable(pm.getApplicationIcon(ai)) }
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                box.addView(iv, FrameLayout.LayoutParams(-1, -1))
                line.addView(box, LinearLayout.LayoutParams(dp(30f), dp(30f)))
                line.addView(TextView(a).apply {
                    text = label
                    setTextColor(0xFF0F0F10.toInt())
                    textSize = 11f
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(9f), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, -2, 1f))
                list.addView(line, LinearLayout.LayoutParams(-1, -2))
            }
        }

        val scroll = ScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            addView(list, ViewGroup.LayoutParams(-1, -2))
        }
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(card, FrameLayout.LayoutParams(width, -1, Gravity.END).apply {
            topMargin = dp(8f)
            bottomMargin = dp(8f)
        })

        runCatching {
            wm?.addView(root, panelLp())
            picker = root
            root.alpha = 0f
            root.translationX = dp(18f).toFloat()
            root.animate().alpha(1f).translationX(0f).setDuration(180L).start()
        }.onFailure {
            Log.w(TAG, "showPicker fail: ${it.message}")
            picker = null
        }
    }

    private fun dismissPicker(instant: Boolean = false) {
        val p = picker ?: return
        picker = null
        if (instant) {
            runCatching { wm?.removeView(p) }
            return
        }
        p.animate()
            .alpha(0f).translationX(dp(12f).toFloat())
            .setDuration(120L)
            .withEndAction { runCatching { wm?.removeView(p) } }
            .start()
    }

    // ══════════════════════════════════════════════════════════════════
    //  属性读写（唯一数据源）
    // ══════════════════════════════════════════════════════════════════

    private fun readList(): List<String> {
        val count = prop(PROP_COUNT)?.toIntOrNull() ?: 0
        return (0 until count.coerceIn(0, MAX_APPS))
            .mapNotNull { prop(PROP_ITEM + it)?.takeIf { p -> p.isNotBlank() } }
    }

    /**
     * 写回列表。
     *
     * ★ 先清空全部槽位再按顺序写：只覆盖前 N 个的话，删掉一项后旧的第 N 个
     *   还留着包名，下次多读一格就"复活"。
     */
    private fun writeList(list: List<String>) {
        for (i in 0 until MAX_APPS) {
            setProp(PROP_ITEM + i, list.getOrElse(i) { "" })
        }
        setProp(PROP_COUNT, list.size.coerceAtMost(MAX_APPS).toString())
        shownSig = list.joinToString("|")
    }

    private fun prop(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    private fun setProp(key: String, value: String) {
        try {
            val cls = Class.forName("android.os.SystemProperties")
            val m = cls.getMethod("set", String::class.java, String::class.java)
            m.invoke(null, key, value)
        } catch (_: Throwable) {
        }
    }

    private fun toast(a: Application, text: String) {
        runCatching {
            android.widget.Toast.makeText(a, text, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
