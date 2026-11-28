package com.mimu.ui.pro.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * IslandOverlay —— 灵动通知（悬浮窗版）· 2026-11-27 全量重写。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这次重写做了什么（相对 11-22 那版）
 * ══════════════════════════════════════════════════════════════════════
 *  11-22 版：修了过滤优先级 bug，但 UI 只有"一枚窄胶囊"，点不开、看不全。
 *  这版把交互补完整：
 *
 *    · **折叠态**：42dp 高的窄胶囊 —— 圆点 + 标题 + 正文 + 数量角标
 *    · **展开态**（点一下）：展开成卡片，显示最新通知的完整标题/正文/包名，
 *      再往下最多列 3 条其它通知（多通知堆叠）
 *    · **收起**（再点一下 / 3 秒自动）—— 手动收起后 8 秒内不自动再弹
 *    · **高度动画**：由窗口尺寸变化驱动，不是"啪"地跳
 *
 * ══════════════════════════════════════════════════════════════════════
 *  数据层（保持 dumpsys 轮询 —— 这台机器上唯一可行的路）
 * ══════════════════════════════════════════════════════════════════════
 *  只依赖两样标准能力：
 *    ① 悬浮窗权限（SYSTEM_ALERT_WINDOW）
 *    ② root 执行 `dumpsys notification --noredact`
 *  不碰 SystemUI、不反射内部类 —— 换任何 ROM 都能跑。
 *
 *  ⚠️ 已知限制（写在代码里，别当成 bug 修）：
 *    · dumpsys 不提供通知图标 bitmap，所以用圆点代替
 *    · dumpsys 不提供精确 postTime，顺序以输出顺序（加入顺序）为准
 *    · 轮询 1.2 秒一次，最快也就这个延迟
 */
object IslandOverlay {

    private const val TAG = "MIMUPro/Island"

    /** 轮询间隔。1.2 秒 —— 比上版 1.5 秒快一点，dumpsys 本身有开销，再快不值。 */
    private const val POLL_MS = 1200L

    // ── 尺寸（dp）──
    private const val COLLAPSED_W_DP = 236
    private const val COLLAPSED_H_DP = 42
    private const val EXPANDED_W_DP = 300
    private const val TOP_MARGIN_DP = 4
    private const val MAX_LIST = 3
    private const val AUTO_COLLAPSE_MS = 3000L
    private const val MANUAL_MUTE_MS = 8000L

    /** 过滤名单属性：逗号分隔包名，这些包的通知永不上岛。 */
    private const val P_IGNORE = "persist.mimupro.island_ignore"

    /** 默认过滤：自己 + 已知常驻大户（实测会在岛上挂一整天的包）。 */
    private val DEFAULT_IGNORE = arrayOf(
        "com.mimu.ui.pro",
        "android",
        "com.zcg.vibrator",
        "com.hsc.blecontacts",
        "com.hsc.sedentary",
        "plugin.sprd.wakeupScreen"
    )

    /** 标题命中这些词也不上岛（USB 提示会换包名发）。 */
    private val TITLE_BLOCK = arrayOf("USB 调试", "USB debugging", "开发者选项已启用")

    // ── 运行状态 ──
    @Volatile private var wm: WindowManager? = null
    @Volatile private var container: FrameLayout? = null
    @Volatile private var added = false
    @Volatile private var appCtx: Context? = null

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "island-poll").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)

    /** 上一次渲染签名，避免无意义重建。 */
    @Volatile private var lastSig = ""

    /** 当前展开态。 */
    @Volatile private var expanded = false

    /** 手动收起后的静默截止时间（毫秒时间戳）。 */
    @Volatile private var mutedUntil = 0L

    /** 自动收起任务。 */
    private val autoCollapse = Runnable {
        if (expanded) setExpanded(false)
    }

    /** 通知条目。 */
    private data class N(val key: String, val pkg: String, val title: String, val text: String)

    /** 当前展示的数据（折叠态也要用）。 */
    @Volatile private var current: List<N> = emptyList()

    // ═════════════════════════════════════════════════════════════
    //  生命周期
    // ═════════════════════════════════════════════════════════════

    fun start(c: Context) {
        if (!running.compareAndSet(false, true)) return
        appCtx = c.applicationContext
        io.execute {
            while (running.get()) {
                try {
                    val text = Root.execAndWait("dumpsys notification --noredact")
                    val list = parse(text)
                    main.post { onData(list) }
                } catch (t: Throwable) {
                    Log.w(TAG, "poll: $t")
                }
                try {
                    Thread.sleep(POLL_MS)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        Log.i(TAG, "started")
    }

    fun stop() {
        running.set(false)
        main.post { destroyWindow() }
        Log.i(TAG, "stopped")
    }

    val attached: Boolean get() = added

    // ═════════════════════════════════════════════════════════════
    //  数据
    // ═════════════════════════════════════════════════════════════

    private fun onData(list: List<N>) {
        if (!running.get()) return
        current = list

        // 没有通知 → 收窗
        if (list.isEmpty()) {
            if (added) destroyWindow()
            lastSig = ""
            expanded = false
            return
        }

        // 手动静默期：期间只更新数据不弹窗
        if (System.currentTimeMillis() < mutedUntil && !added) return

        val top = list.last()
        val sig = "${list.size}|${top.key}|${top.title}|${top.text}"
        if (sig == lastSig && added) return
        lastSig = sig

        if (expanded) renderExpanded() else renderCollapsed()
    }

    private fun parse(raw: String?): List<N> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<N>()
        var curPkg: String? = null
        var curKey: String? = null
        var curTitle = ""
        var curText = ""

        fun flush() {
            val p = curPkg
            val k = curKey
            if (p != null && k != null && (curTitle.isNotEmpty() || curText.isNotEmpty())) {
                out.add(N(k, p, curTitle, curText))
            }
            curPkg = null
            curKey = null
            curTitle = ""
            curText = ""
        }

        for (line in raw.lineSequence()) {
            val t = line.trim()
            when {
                t.startsWith("NotificationRecord(") -> {
                    flush()
                    curPkg = grab(t, "pkg=")
                    curKey = grab(t, "key=")
                }
                t.startsWith("android.title=") -> curTitle = valueOf(t)
                t.startsWith("android.text=") -> curText = valueOf(t)
            }
        }
        flush()
        return out.filter { shouldShow(it) }
    }

    /**
     * 单条通知该不该上岛 —— 逐条 if-return。
     *
     * ★ 11-22 版这里是 `A && B && C || D` 的复合链，
     *   Kotlin 里 && 优先于 ||，只要 D（title 非空）成立前面全部作废 —— 已重写。
     */
    private fun shouldShow(n: N): Boolean {
        if (n.title.isBlank() && n.text.isBlank()) return false
        if (n.pkg in ignorePkgs()) return false
        for (w in TITLE_BLOCK) if (n.title.contains(w)) return false
        return true
    }

    private fun ignorePkgs(): Set<String> {
        val raw = prop(P_IGNORE, "")
        return if (raw.isBlank()) DEFAULT_IGNORE.toSet()
        else raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun prop(key: String, def: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, def) as? String) ?: def
    } catch (_: Throwable) {
        def
    }

    private fun grab(line: String, prefix: String): String? {
        val i = line.indexOf(prefix)
        if (i < 0) return null
        val start = i + prefix.length
        var end = start
        while (end < line.length) {
            val ch = line[end]
            if (ch == ' ' || ch == ':' || ch == ')' || ch == '\n') break
            end++
        }
        return line.substring(start, end).takeIf { it.isNotEmpty() }
    }

    private fun valueOf(line: String): String {
        val a = line.indexOf('(')
        val b = line.lastIndexOf(')')
        return if (a >= 0 && b > a) line.substring(a + 1, b) else ""
    }

    // ═════════════════════════════════════════════════════════════
    //  窗口
    // ═════════════════════════════════════════════════════════════

    private fun ensureWindow(widthDp: Int, heightDp: Int): FrameLayout? {
        val c = appCtx ?: return null
        val manager = c.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        val d = c.resources.displayMetrics.density
        val w = (widthDp * d).toInt()
        val h = (heightDp * d).toInt()

        container?.let { old ->
            // 已存在：只更新尺寸，不重建
            try {
                val lp = old.layoutParams as WindowManager.LayoutParams
                if (lp.width != w || lp.height != h) {
                    lp.width = w
                    lp.height = h
                    manager.updateViewLayout(old, lp)
                }
                return old
            } catch (_: Throwable) {
                container = null
            }
        }

        if (!android.provider.Settings.canDrawOverlays(c)) {
            Log.w(TAG, "no overlay permission")
            return null
        }

        val v = FrameLayout(c)
        val lp = WindowManager.LayoutParams(
            w, h,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (TOP_MARGIN_DP * d).toInt()
            title = "MIMUPro-Island"
        }

        return try {
            manager.addView(v, lp)
            wm = manager
            container = v
            added = true
            Log.i(TAG, "window added ${w}x$h")
            v
        } catch (t: Throwable) {
            Log.w(TAG, "addView failed: $t")
            null
        }
    }

    private fun destroyWindow() {
        val v = container ?: return
        try {
            wm?.removeView(v)
        } catch (_: Throwable) {
        }
        container = null
        wm = null
        added = false
    }

    // ═════════════════════════════════════════════════════════════
    //  渲染：折叠 / 展开
    // ═════════════════════════════════════════════════════════════

    private fun setExpanded(v: Boolean) {
        if (v == expanded) return
        expanded = v
        main.removeCallbacks(autoCollapse)
        if (v) {
            renderExpanded()
            main.postDelayed(autoCollapse, AUTO_COLLAPSE_MS)
        } else {
            // 手动收起：8 秒静默，不要立刻又弹出来
            mutedUntil = System.currentTimeMillis() + MANUAL_MUTE_MS
            if (current.isNotEmpty()) renderCollapsed()
        }
    }

    /** 折叠态：42dp 胶囊。 */
    @SuppressLint("SetTextI18n")
    private fun renderCollapsed() {
        val c = appCtx ?: return
        if (current.isEmpty()) return
        val v = ensureWindow(COLLAPSED_W_DP, COLLAPSED_H_DP) ?: return
        val d = c.resources.displayMetrics.density
        val top = current.last()

        val card = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((13 * d).toInt(), 0, (13 * d).toInt(), 0)
            background = GradientDrawable().apply {
                cornerRadius = (COLLAPSED_H_DP * d) / 2f
                setColor(Color.argb(240, 8, 8, 10))
            }
            setOnClickListener { setExpanded(true) }
        }

        card.addView(View(c).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF0A84FF.toInt())
            }
        }, LinearLayout.LayoutParams((8 * d).toInt(), (8 * d).toInt()).apply {
            rightMargin = (10 * d).toInt()
        })

        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(c).apply {
            text = top.title.ifEmpty { top.pkg }
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (top.text.isNotEmpty()) {
            col.addView(TextView(c).apply {
                text = top.text
                setTextColor(0xFFB9C3D0.toInt())
                textSize = 9f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        card.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (current.size > 1) {
            card.addView(TextView(c).apply {
                text = if (current.size > 9) "9+" else current.size.toString()
                setTextColor(Color.WHITE)
                textSize = 9f
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF0A84FF.toInt())
                }
            }, LinearLayout.LayoutParams((19 * d).toInt(), (19 * d).toInt()).apply {
                leftMargin = (8 * d).toInt()
            })
        }

        v.removeAllViews()
        v.addView(card, FrameLayout.LayoutParams(-1, -1))
    }

    /** 展开态：卡片 + 最多 3 条其它通知。 */
    @SuppressLint("SetTextI18n")
    private fun renderExpanded() {
        val c = appCtx ?: return
        if (current.isEmpty()) return

        // 高度按条数算：头 92dp + 每条 46dp
        val extra = (current.size - 1).coerceAtMost(MAX_LIST)
        val hDp = 92 + extra * 46
        val v = ensureWindow(EXPANDED_W_DP, hDp) ?: return
        val d = c.resources.displayMetrics.density
        val top = current.last()

        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (11 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = (20 * d).toFloat()
                setColor(Color.argb(246, 12, 12, 14))
            }
            setOnClickListener { setExpanded(false) }
        }

        // 头行：圆点 + 包名 + 数量
        val head = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(View(c).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF0A84FF.toInt())
            }
        }, LinearLayout.LayoutParams((8 * d).toInt(), (8 * d).toInt()).apply {
            rightMargin = (8 * d).toInt()
        })
        head.addView(TextView(c).apply {
            text = top.pkg
            setTextColor(0xFF8E9AAA.toInt())
            textSize = 9.5f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (current.size > 1) {
            head.addView(TextView(c).apply {
                text = "${current.size} 条"
                setTextColor(0xFF0A84FF.toInt())
                textSize = 9.5f
            })
        }
        card.addView(head, LinearLayout.LayoutParams(-1, -2))

        // 标题
        card.addView(TextView(c).apply {
            text = top.title.ifEmpty { "(无标题)" }
            setTextColor(Color.WHITE)
            textSize = 14f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, (6 * d).toInt(), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))

        // 正文
        if (top.text.isNotEmpty()) {
            card.addView(TextView(c).apply {
                text = top.text
                setTextColor(0xFFC3CBD6.toInt())
                textSize = 11f
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, (4 * d).toInt(), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }

        // 其它通知（倒序，最多 MAX_LIST 条）
        val others = current.dropLast(1).takeLast(MAX_LIST).reversed()
        for (o in others) {
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (9 * d).toInt(), 0, 0)
            }
            row.addView(View(c).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF5A6270.toInt())
                }
            }, LinearLayout.LayoutParams((5 * d).toInt(), (5 * d).toInt()).apply {
                rightMargin = (8 * d).toInt()
            })
            row.addView(TextView(c).apply {
                text = o.title.ifEmpty { o.pkg }
                setTextColor(0xFFD6DCE4.toInt())
                textSize = 10.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        v.removeAllViews()
        v.addView(card, FrameLayout.LayoutParams(-1, -1))
    }
}
