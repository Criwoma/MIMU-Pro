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

    /** 「＋」弹出的应用选择浮层（2026-12-05）。 */
    private var picker: View? = null

    /**
     * 最近一次见到的应用列表签名（包名按顺序用 | 连起来）。
     * tick 靠比对它发现"列表被别处改了"，避免面板上显示的还是旧内容。
     */
    private var lastListSig = ""

    /** ★ 2026-11-29：面板**建一次，反复用**。以前每次打开都重建整棵视图树（十几个图标），
     *  小屏上首次弹出要顿一下；现在只是把它从窗口上摘下来/挂回去。 */
    private var panelAttached = false
    private var running = false

    /** 本 App 的包名 —— 选择列表里不该出现"把自己加进侧边栏"这种项。 */
    private const val SELF_PKG = "com.mimu.ui.pro"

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

        // ★ 列表可能被别处改掉（App 的设置页、或上一次 ＋/长按的结果）。
        //   面板开着就跟着重建，否则会出现"显示已添加、面板里却没有"。
        if (on && panelAttached && picker == null) {
            val sig = readList().joinToString("|")
            if (sig != lastListSig) {
                lastListSig = sig
                refreshPanel()
            }
        }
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
                    lastListSig = readList().joinToString("|")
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
        // ★ 2026-12-05：把每个图标都记下来。启动应用时要让**所有图标一起**淡出放大 ——
        //   这是 SpringBoard / MIUI 的做法（点的那枚放大淡出，其余图标同时轻微放大后消失），
        //   只让被点的那一枚动，其余"啪"一下消失，就是生硬感的来源。
        val iconCells = ArrayList<View>()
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
                setOnClickListener { launch(pkg, this, iconCells) }
                // ★ 2026-12-05 需求：侧边栏里直接增删排序，不必回 App 操作。
                //   长按弹出三个动作（上移 / 下移 / 移除）—— 短按仍然是启动应用。
                setOnLongClickListener {
                    showItemMenu(it, i)
                    true
                }
                // ★ 2026-12-05：按下的即时反馈。
                //   原来点图标在启动成功之前**没有任何视觉反应**（要等 Activity 起来），
                //   小屏上会让人觉得"没点中"。按下缩到 0.88 并压暗一档，松手弹回 ——
                //   这就是 iOS 图标"变暗提示被点击"那一步，成本极低但手感差一个档。
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> v.animate()
                            .scaleX(0.88f).scaleY(0.88f).alpha(0.72f)
                            .setDuration(90L).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate()
                            .scaleX(1f).scaleY(1f).alpha(1f)
                            .setDuration(150L).start()
                    }
                    false   // 不消费：click / longClick 仍然由 View 自己处理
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
            iconCells.add(wrap)
        }

        // ★ 2026-12-05 需求：末尾一个「＋」。点它**就地浮出应用列表**，选一个直接加入。
        //   两列布局，所以先补到偶数位，让「＋」单独占最后一格。
        if (pkgs.size % 2 == 0 || pkgs.isEmpty()) {
            row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(row, LinearLayout.LayoutParams(-1, cellH))
        }
        val addCell = FrameLayout(a).apply {
            isClickable = true
            setOnClickListener { showAppPicker() }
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

        // ★ 窗口刻意铺满全屏：面板本体只占右侧一条，但**空白区域也必须能被点到**，
        //   否则「点屏幕另一旁收起侧边栏」这件事根本收不到事件（旧版窗口只有面板那么宽，
        //   点左侧既不会关面板、也不会有任何反应）。
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, TYPE_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 0
        }
        try {
            wm?.addView(root, lp)
            panel = root
            panelAttached = true
            lastListSig = readList().joinToString("|")
            // 入场：从右侧 12dp 滑入 + 淡入
            root.alpha = 0f
            root.translationX = dp(a, 16f).toFloat()
            root.animate().alpha(1f).translationX(0f).setDuration(180L).start()
        } catch (t: Throwable) {
            Log.w(TAG, "openPanel fail: ${t.message}")
        }
    }

    /**
     * 收起面板。
     *
     * ★ 2026-12-05：原来是直接 removeView —— 面板是"瞬间消失"的，没有任何过渡。
     *   改成淡出 + 轻微内收，和 [launch] 的退场用同一套时长与曲线，
     *   这样"点空白收起"和"点应用收起"看起来是同一个动作。
     */
    private fun closePanel() {
        val p = panel ?: return
        if (!panelAttached) return
        panelAttached = false
        p.animate()
            .alpha(0f).scaleX(0.97f).scaleY(0.97f)
            .setDuration(130L)
            .withEndAction {
                // 130ms 内又被重新打开的话，这里不能把刚挂回去的面板摘掉
                if (!panelAttached) {
                    try {
                        wm?.removeView(p)
                    } catch (_: Throwable) {
                    }
                }
                p.alpha = 1f; p.scaleX = 1f; p.scaleY = 1f
            }
            .start()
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

    /**
     * 启动一个应用，并给面板一段"有始有终"的退场。
     *
     * ★ 2026-12-05 需求「打开应用的时候要有动画，不要生硬」。
     *
     *   原来的顺序是 startActivity 然后 removeView —— 两个动作**同一帧**发生：
     *   面板是被系统的新 Activity 直接盖掉的，眼睛看到的是"画面突然换了"，
     *   既没有图标的启动反馈，也没有面板退场。
     *
     *   现在的顺序参考 iOS SpringBoard 与 MIUI 的实际做法：
     *     ① 被点的那枚图标：继续放大到 1.08 并淡到透明（承接按下时的 0.88）
     *     ② 其余图标：一起放大到 1.04 并淡出（不是"啪"一下消失）
     *     ③ 面板本体：淡出 + 轻微缩小到 0.96
     *     ④ 以上 170ms 走完后，才真正 startActivity
     *
     *   为什么是 170ms：SpringBoard 从图标开到全屏是 0.24s（阻尼比 1，不回弹），
     *   但它那一段包含应用窗口从 0 长到全屏；我们这里只做"退场"，不承担窗口生长，
     *   所以取它的一半多一些。再长就会让人觉得"点完等了半天"。
     *
     *   为什么最后才 startActivity（而不是先起再动画）：Activity 一旦起来会立刻
     *   抢占窗口，我们这层 overlay 的动画会被直接截断 —— 动画再写也看不到。
     */
    private fun launch(pkg: String, tapped: View, siblings: List<View>) {
        val a = app ?: return
        val intent = try {
            a.packageManager.getLaunchIntentForPackage(pkg)
        } catch (_: Throwable) {
            null
        } ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        val p = panel
        if (p == null || !panelAttached) {
            // 面板已经不在（理论上不会），直接起，别让点击落空
            runCatching { a.startActivity(intent) }
            return
        }

        val OUT_MS = 170L
        // ★ 先置为未挂载：动画期间重复点击不该再把已经收起的面板当成"还开着"
        panelAttached = false
        // ① 被点的图标：从按下态继续放大、淡出
        tapped.animate()
            .scaleX(1.08f).scaleY(1.08f).alpha(0f)
            .setDuration(OUT_MS).start()
        // ② 其余图标：反向一点点放大后淡出 —— 「整块一起收」比逐枚消失更像一次整体动作
        siblings.filter { it !== tapped }.forEach { v ->
            v.animate().scaleX(1.04f).scaleY(1.04f).alpha(0f)
                .setDuration(OUT_MS).start()
        }
        // ③ 面板：淡出 + 轻微内收；④ 兜底：动画若因故没走完，也不能把面板留在屏上
        var finished = false
        val finish = Runnable {
            if (finished) return@Runnable
            finished = true
            runCatching { wm?.removeView(p) }
            // 还原属性，下次挂回来还是干净的（这个 View 是复用的）
            p.alpha = 1f; p.scaleX = 1f; p.scaleY = 1f
            siblings.forEach { v ->
                v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
            }
            runCatching { a.startActivity(intent) }
        }
        p.animate()
            .alpha(0f).scaleX(0.96f).scaleY(0.96f)
            .setDuration(OUT_MS)
            .withEndAction(finish)
            .start()
        p.postDelayed(finish, OUT_MS + 150L)
    }

    /**
     * 「＋」：就地浮出应用列表，点一个直接加进侧边栏。
     *
     * ★ 2026-12-05 需求：**不要跳去侧边栏设置页**，就地浮一层列表出来选。
     *   原来那条路（startActivity 带 route=sidebar）有两个硬伤：
     *     ① 手表屏上要离开当前场景、再找回来，绕；
     *     ② MainActivity 没实现 onNewIntent，App 已在后台时这次跳转的 route 会**丢**，
     *        表现就是"点了＋只把 App 调到前台，没进侧边栏"。
     *   现在整件事在 SystemUI 里完成，不切场景、不依赖 Activity 生命周期。
     */
    private fun showAppPicker() {
        val a = app ?: return
        if (picker != null) return

        val dm = a.resources.displayMetrics
        val panelW = (dm.widthPixels * 0.56f).toInt()
        val already = readList().toHashSet()

        // 系统里所有「有启动图标」的应用，去掉自己、去掉已经加过的
        val pm = a.packageManager
        val items = runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).mapNotNull { ri ->
                val ai = ri.activityInfo?.applicationInfo ?: return@mapNotNull null
                val pkg = ai.packageName
                if (pkg == SELF_PKG || pkg in already) return@mapNotNull null
                Triple(pkg, pm.getApplicationLabel(ai).toString(), ai)
            }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
        }.getOrDefault(emptyList())

        // 点空白关闭用的蒙层（很淡 —— 面板本身已经盖住大半屏，不需要重手遮罩）
        val root = FrameLayout(a).apply {
            setOnClickListener { dismissPicker() }
        }

        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(
                    dp(a, 28f).toFloat(), dp(a, 28f).toFloat(), 0f, 0f,
                    0f, 0f, dp(a, 28f).toFloat(), dp(a, 28f).toFloat()
                )
                setColor(0xFAFFFFFF.toInt())
                setStroke(dp(a, 1f), 0x33000000)
            }
            setPadding(dp(a, 12f), dp(a, 10f), dp(a, 12f), dp(a, 8f))
            setOnClickListener { /* 吃掉点击，别传给蒙层 */ }
        }

        // 标题行：说明 + 关闭
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(a).apply {
            text = "选择要添加的应用"
            setTextColor(0xFF0F0F10.toInt())
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(TextView(a).apply {
            text = "✕"
            setTextColor(0xFF9A9AA0.toInt())
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(a, 8f), dp(a, 2f), dp(a, 4f), dp(a, 2f))
            isClickable = true
            setOnClickListener { dismissPicker() }
        }, LinearLayout.LayoutParams(-2, -2))
        card.addView(head, LinearLayout.LayoutParams(-1, -2))

        val list = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(a, 4f), 0, 0)
        }

        if (items.isEmpty()) {
            list.addView(TextView(a).apply {
                text = if (already.isEmpty()) "系统里没有可添加的应用"
                else "能加的都加进来了\n长按图标可以移除"
                setTextColor(0xFF8A8A8E.toInt())
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(dp(a, 6f), dp(a, 18f), dp(a, 6f), dp(a, 18f))
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            items.forEach { (pkg, label, ai) ->
                val line = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(a, 2f), dp(a, 5f), dp(a, 2f), dp(a, 5f))
                    isClickable = true
                    background = GradientDrawable().apply {
                        cornerRadius = dp(a, 12f).toFloat()
                        setColor(0x00000000)
                    }
                    setOnTouchListener { v, e ->
                        if (e.actionMasked == MotionEvent.ACTION_DOWN)
                            v.animate().alpha(0.6f).setDuration(70L).start()
                        else v.animate().alpha(1f).setDuration(120L).start()
                        false
                    }
                    setOnClickListener {
                        val next = readList().toMutableList()
                        if (pkg !in next) {
                            next.add(pkg)
                            writeList(next)
                        }
                        dismissPicker()
                        refreshPanel()
                        android.widget.Toast.makeText(a, "已添加「$label」", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                val iv = ImageView(a)
                runCatching { iv.setImageDrawable(pm.getApplicationIcon(ai)) }
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                val box = FrameLayout(a).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0x12000000)
                    }
                    clipToOutline = true
                }
                box.addView(iv, FrameLayout.LayoutParams(-1, -1))
                line.addView(box, LinearLayout.LayoutParams(dp(a, 30f), dp(a, 30f)))
                line.addView(TextView(a).apply {
                    text = label
                    setTextColor(0xFF0F0F10.toInt())
                    textSize = 11f
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(a, 9f), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, -2, 1f))

                list.addView(line, LinearLayout.LayoutParams(-1, -2))
            }
        }

        val scroll = ScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            addView(list, ViewGroup.LayoutParams(-1, -2))
        }
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(card, FrameLayout.LayoutParams(panelW, -1, Gravity.END).apply {
            topMargin = dp(a, 8f)
            bottomMargin = dp(a, 8f)
        })

        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, TYPE_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 0
        }
        try {
            wm?.addView(root, lp)
            picker = root
            // 入场：比面板更"浮"一点 —— 从右侧 20dp 滑入 + 淡入
            root.alpha = 0f
            root.translationX = dp(a, 20f).toFloat()
            root.animate().alpha(1f).translationX(0f).setDuration(190L).start()
        } catch (t: Throwable) {
            Log.w(TAG, "showAppPicker fail: ${t.message}")
            picker = null
        }
    }

    /** 收起应用选择浮层。 */
    private fun dismissPicker() {
        val p = picker ?: return
        picker = null
        try {
            wm?.removeView(p)
        } catch (_: Throwable) {
        }
    }

    /**
     * 增删之后重建面板。
     *
     * ★ 为什么整棵重建而不是局部刷新：这里跑在 SystemUI 里，没有 Compose 的状态树，
     *   网格是手工拼的 View 层级，改一项要连带重排"每行两格、末尾补＋"的布局。
     *   重建一棵十几枚图标的树在这个尺寸上是毫秒级，比维护局部刷新可靠得多。
     */
    private fun refreshPanel() {
        val wasOpen = panelAttached
        val p = panel
        if (p != null && panelAttached) {
            try {
                wm?.removeView(p)
            } catch (_: Throwable) {
            }
        }
        panel = null
        panelAttached = false
        // 只是同步列表的话不要顺手把面板弹出来 —— 原来没开就别开
        if (wasOpen && prop(PROP_ON) == "1") openPanel()
    }

    private fun removeAll() {
        dismissPicker()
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
        // 立即记下签名，免得下一秒 tick 又当成"外部改动"重建一次
        lastListSig = list.joinToString("|")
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
            // 列表已由 writeList 记下签名，tick 下一轮会就地重建；这里直接重建省掉那一秒
            refreshPanel()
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

    /*
     * ★ 2026-12-05：原来的 launchSidebarSettings()「跳去 App 的侧边栏设置挑应用」已删除。
     *   它要 startActivity 带 route=sidebar，而 MainActivity 没有 onNewIntent ——
     *   App 已在后台时 route 会丢，点了「＋」只把 App 调到前台，不进设置页。
     *   现在「＋」由 showAppPicker() 就地弹列表完成，不需要跨进程跳转。
     */

    private fun prop(key: String): String? = try {
        val cls = Class.forName("android.os.SystemProperties")
        val m = cls.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }
}
