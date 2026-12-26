package com.mimu.ui.pro.core

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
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
import android.view.animation.PathInterpolator
import android.animation.ValueAnimator
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.MainActivity

/**
 * SidebarService —— 全局侧滑侧边栏（**应用快捷面板**）。
 *
 * 交互：
 *   · 屏幕右缘有 14dp 宽的透明热区（中间一条 6dp **白色**把手提示可以滑）；
 *   · 在热区上向左滑 → 面板从右侧滑入；
 *   · 面板里是**应用快捷方式**（在 App 里挑好的），点一下直接拉起那个应用；
 *   · 面板内向右滑或点「收起」收起面板。
 *
 * ★ 为什么放在前台 Service：
 *   悬浮窗挂在进程上，App 一退后台被回收，热区和面板就没了。
 *   用 startForeground 把进程钉住，任何应用在前台都能唤出侧边栏。
 *
 * ★ 面板用原生 View：
 *   悬浮窗没有 Activity，Compose 需要自己补齐 LifecycleOwner /
 *   SavedStateRegistryOwner / ViewModelStoreOwner 三个 owner 才能挂
 *   WindowRecomposer。本机是 Android 8.1，为一层应用面板引入这三个 owner
 *   属于纯增量故障面，所以这里用原生 View，观感与 App 主界面的
 *   GlassSurface（液态玻璃）对齐：半透明白 + 白色高光描边 + 大圆角。
 *
 * ★ 稳定性（第一版在真机上「一滑就闪退」，这里是系统性防住）：
 *   ① 面板窗口**不再放到屏幕外**（之前 x = screenWidth，窗口整个在屏外，
 *      部分 ROM 对这种窗口会直接抛异常）。改为窗口就位在屏幕内，
 *      收起时整窗移除，滑入/滑出用 View.translationX 做。
 *      注意：窗口的触摸区域只认 LayoutParams.x，translationX 不改触摸区域，
 *      所以面板收起时干脆把窗口整个移除，不会留下「看不见却还在吃触摸」的窗口。
 *   ② 所有触摸回调、窗口增删、动画帧全部包在 runCatching 里，
 *      任何一步失败都不会把整个进程带崩。
 *   ③ addStrip() 幂等（之前 onCreate / onStartCommand 各调一次，窗口加了两个）。
 *   ④ 手写补间不用 postDelayed 组合链（之前滑入滑出两条链一断，
 *      窗口就留在屏幕上）。
 */
class SidebarService : Service() {

    /** 原生 View 侧的风格凭证；切风格后新起的面板/热区立即生效。 */
    private fun tokens() = viewTokens(StylePref.read(this))

    private fun easeOut() = PathInterpolator(
        MotionSpec.EASE_OUT_X1, MotionSpec.EASE_OUT_Y1,
        MotionSpec.EASE_OUT_X2, MotionSpec.EASE_OUT_Y2
    )

    companion object {
        const val ACTION_SHOW = "com.mimu.ui.pro.SIDEBAR_SHOW"
        const val ACTION_HIDE = "com.mimu.ui.pro.SIDEBAR_HIDE"

        private const val CH_ID = "sidebar"
        private const val NOTI_ID = 0x4D56

        // 颜色不再写死：由 ViewTokens 按当前界面风格提供（见类内 tokens()）

        /**
         * 右缘热区高度。
         *
         * ★ 原来热区是 MATCH_PARENT（整条右边框全吃掉），在手表这块小屏上是灾难：
         *   手指从屏幕右缘往里滑、或者点靠右的按钮，全被这层 14dp 的透明窗口吞掉，
         *   使用者描述就是「屏幕右边点不动 / 系统卡住了」。
         *   现在只在屏幕垂直居中的一小段留热区（84dp），其余右缘完全还给系统。
         */
        private const val STRIP_HEIGHT_DP = 84

        /** 主文字色（深底上用白）。 */

        /** 进程内运行标记（界面用它反映真实状态）。 */
        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private var wm: WindowManager? = null
    private var strip: View? = null
    private var panel: View? = null
    private val main = Handler(Looper.getMainLooper())
    private var animating = false

    private var screenWidth = 0
    private var screenHeight = 0
    private var stripWidthPx = 0
    private var panelWidthPx = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true

        // ★ 2026-11-21 新增：灵动岛（悬浮窗版）。
        //   挂在常驻服务上 —— 服务活着它就活着，服务被杀它会跟着停，不用单独保活。
        //   数据走 root 读 dumpsys，窗口走悬浮窗权限，完全不碰 SystemUI 内部结构。
        try {
            IslandOverlay.start(this)
        } catch (t: Throwable) {
            android.util.Log.w("MIMUPro/Sidebar", "IslandOverlay start failed: $t")
        }

        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching {
            val size = android.graphics.Point()
            @Suppress("DEPRECATION")
            wm!!.defaultDisplay.getRealSize(size)
            screenWidth = size.x
            screenHeight = size.y
        }
        stripWidthPx = dp(14)
        // ★ v3.6（需求）：面板占**屏幕宽度的一半**，两列图标因此更舒展。
        //   原来按 dp 写死（96 → 112dp），在不同屏幕上占的比例不一致；
        //   直接取屏幕宽的一半，观感在所有设备上统一。
        panelWidthPx = if (screenWidth > 0) screenWidth / 2 else dp(160)

        startAsForeground()
        ensureOverlay()
        addStrip()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removePanel()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // 系统重启服务时没有 action，按偏好决定
                if (Sidebar.isOn(this)) {
                    startAsForeground()
                    ensureOverlay()
                    addStrip()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        // 悬浮窗挂在服务上，服务停它必须一起停 —— 否则窗口还在、轮询还在跑
        runCatching { IslandOverlay.stop() }
        removePanel()
        removeStrip()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------------- 前台通知 ----------------

    private fun startAsForeground() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (nm.getNotificationChannel(CH_ID) == null) {
                    nm.createNotificationChannel(
                        // ★ 2026-11-29：降到 MIN —— 常驻通知只是为了不被杀，不该弹横幅/发声
                        NotificationChannel(CH_ID, "侧边栏", NotificationManager.IMPORTANCE_MIN)
                            .apply { setShowBadge(false) }
                    )
                }
            }

            val open = PendingIntent.getActivity(
                this, 0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                pendingFlags()
            )

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CH_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
            val n = builder
                // ★ 2026-11-28：这条通知的职责变了 —— 它现在是"侧边栏还活着"的凭证。
                //   前台服务 + setOngoing(true) 让 App 退出后通知仍然留着，
                //   系统也就不敢随手把进程回收掉（这就是使用者要的"常驻一条通知防杀后台"）。
                .setContentTitle("侧边栏常驻中")
                .setContentText("在屏幕右缘向左滑打开应用 · 点此进入设置")
                .setSmallIcon(android.R.drawable.ic_menu_sort_by_size)
                .setContentIntent(open)
                .setOngoing(true)
                .build()
            startForeground(NOTI_ID, n)
        }
    }

    private fun pendingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

    // ---------------- 边缘热区 ----------------

    private fun removeStrip() {
        runCatching { strip?.let { wm?.removeView(it) } }
        strip = null
    }

    @SuppressLint("ClickableViewAccessibility")
    /**
     * 确保拿到「悬浮窗」权限（2026-11-29）。
     *
     * ★ 症状：开关打开后"跟没开一样"，屏右缘既没有把手、也唤不出面板。
     *   原因：addStrip() 用 runCatching 包着，wm.addView 抛 SecurityException
     *   被静默吞掉 —— 没权限时表现就是"什么都没发生"。
     *   现在在加窗口之前先补授权（root 的 appops），并把失败原因打到日志里。
     */
    private fun ensureOverlay() {
        try {
            if (android.provider.Settings.canDrawOverlays(this)) return
            // 两种写法在不同 ROM 上生效情况不同，都试一遍（失败不影响）。
            // 异步投递：不在服务主线程同步等待 su（execAndWait 最长会阻塞到超时，存在 ANR 风险）。
            Root.exec(
                "appops set $packageName SYSTEM_ALERT_WINDOW allow 2>/dev/null; " +
                    "appops set $packageName android:system_alert_window allow 2>/dev/null",
                dedupKey = "sidebar:appops"
            )
            android.util.Log.i(
                "MIMUPro/Sidebar",
                "overlay granted? " + android.provider.Settings.canDrawOverlays(this)
            )
        } catch (t: Throwable) {
            android.util.Log.w("MIMUPro/Sidebar", "ensureOverlay: ${t.message}")
        }
    }

    private fun addStrip() {
        // 幂等：已经在屏上就不重复加（之前 onCreate/onStartCommand 各调一次，窗口加了两个）
        if (strip != null) return

        runCatching {
            if (!android.provider.Settings.canDrawOverlays(this)) {
                android.util.Log.w("MIMUPro/Sidebar", "addStrip: 没有悬浮窗权限，跳过")
                return
            }
            // ★ v3.9：把手改成**白色**（需求），并且加粗 3dp → 6dp、拉长 48dp → 64dp。
            //   原来用主色 + alpha 150，在深色应用上几乎看不见，使用者根本不知道右边能滑。
            //   四个角都做成半圆 → 胶囊形，贴屏幕右缘时观感更完整。
            val handle = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadii = floatArrayOf(
                        dpF(3f), dpF(3f), dpF(3f), dpF(3f),
                        dpF(3f), dpF(3f), dpF(3f), dpF(3f)
                    )
                    setColor(Color.WHITE)
                    alpha = 235
                }
            }

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    handle,
                    LinearLayout.LayoutParams(dp(6), dp(64)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                )
            }

            val params = overlayParams(
                stripWidthPx,
                dp(STRIP_HEIGHT_DP),
                screenWidth - stripWidthPx,
                ((screenHeight - dp(STRIP_HEIGHT_DP)) / 2).coerceAtLeast(0)
            )

            var downX = 0f
            var handled = false
            box.setOnTouchListener { _, ev ->
                runCatching {
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downX = ev.rawX
                            handled = false
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (!handled && kotlin.math.abs(downX - ev.rawX) > dp(16)) {
                                handled = true
                                if (ev.rawX < downX) openPanel() else closePanel()
                            }
                        }
                    }
                }
                true
            }

            wm?.addView(box, params)
            strip = box
        }
    }

    // ---------------- 面板（应用快捷方式） ----------------

    private fun removePanel() {
        runCatching { panel?.let { wm?.removeView(it) } }
        panel = null
        animating = false
    }

    private fun openPanel() {
        if (animating) return
        val cur = panel ?: run {
            if (!buildPanel()) return
            panel!!
        }
        slideIn(cur)
    }

    private fun closePanel() {
        val v = panel ?: return
        if (animating) return
        animating = true
        slideOut(v)
    }

    /** 组装面板内容并加到窗口；成功返回 true。
     *
     *  ★ v3.9 面板整体重构（需求「侧边栏的界面要直接重构」）：
     *    旧版是「一个孤零零的 ✕ + 一排裸图标」，信息层级全靠图标自己撑，
     *    看起来像调试面板。现在改成三段式：
     *      ① 顶部标题条 —— 标题「应用」+ 副标题（N 个 · 点一下打开）+ 圆形关闭按钮
     *      ② 应用网格   —— 两列，每格是**带圆角底的卡片**，图标坐在浅色圆角块里
     *      ③ 底部提示条 —— 告诉使用者怎么收起
     *    面板左缘两个大圆角 22 → 28dp，底色与白色高光描边沿用原来的玻璃质感。
     */
    private fun buildPanel(): Boolean = runCatching {
        val t = tokens()
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            // 面板贴着右缘：左侧两个角圆、右侧两个角直
            cornerRadii = floatArrayOf(dpF(28f), dpF(28f), 0f, 0f, 0f, 0f, dpF(28f), dpF(28f))
            setColor(t.surface)
            setStroke(dp(1), t.glassStroke)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
        }

        root.addView(panelHeader())
        root.addView(
            gridView(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        root.addView(panelFooter())

        val params = overlayParams(
            panelWidthPx,
            WindowManager.LayoutParams.MATCH_PARENT,
            screenWidth - panelWidthPx,   // ★ 就位在屏幕内，不再放到屏幕外
            0
        )

        wm?.addView(root, params)
        panel = root
        panel != null
    }.getOrDefault(false)

    /** 顶部标题条：标题 + 副标题 + 圆形关闭按钮。 */
    private fun panelHeader(): View {
        val t = tokens()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(9), dp(9), dp(4))
        }

        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        titles.addView(
            TextView(this).apply {
                text = "应用"
                setTextColor(t.onSurface)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
            }
        )
        titles.addView(
            TextView(this).apply {
                text = "${Sidebar.apps(this@SidebarService).size} 个 · 点一下直接打开"
                setTextColor(t.onSurfaceVariant)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            }
        )
        row.addView(
            titles,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        // 关闭按钮：半透明圆形，比原来光秃秃一个「✕」有质感，也更好按
        row.addView(
            TextView(this).apply {
                text = "✕"
                setTextColor(t.onSurface)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(t.glassStroke)
                }
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                setOnClickListener { closePanel() }
            }
        )
        return row
    }

    /** 底部提示条：一行小字，说明怎么收起。 */
    private fun panelFooter(): View {
        val t = tokens()
        return TextView(this).apply {
            text = "向右滑动或点 ✕ 收起"
            setTextColor(t.onSurfaceVariant)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(8))
        }
    }

    /**
     * 一组两列：每行两个应用格，行与行等宽，整体可纵向滚动。
     *
     * ★ 为什么用「行 LinearLayout + weight」而不是 GridLayout：
     *   GridLayout 的列宽要显式给 dp 才齐，两列之和一旦和面板宽度差几个像素，
     *   就会出现「一边宽一边窄」；用行 + weight(1f) 天然等宽，也和三套界面里
     *   已有的布局习惯一致。
     */
    private fun gridView(): View {
        val apps = Sidebar.apps(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }

        if (apps.isEmpty()) {
            column.addView(
                TextView(this).apply {
                    text = "还没有应用\n\n去 MIMU Pro → 侧边栏\n挑几个常用应用放进来"
                    setTextColor(tokens().onSurfaceVariant)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(14), dp(8), dp(14))
                    setLineSpacing(dp(3).toFloat(), 1f)
                }
            )
        } else {
            var i = 0
            while (i < apps.size) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                for (c in 0 until Sidebar.COLS) {
                    val pkg = apps.getOrNull(i + c)
                    val intent = pkg?.let { Sidebar.launchIntent(this, it) }
                    if (pkg != null && intent != null) {
                        row.addView(
                            appItem(pkg, intent),
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        )
                    } else {
                        // 占位：最后一行只有 1 个应用时，左列宽度不能因此变宽
                        row.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
                    }
                }
                column.addView(
                    row,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
                i += Sidebar.COLS
            }
        }

        return ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(
                column,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
    }

    /**
     * 一个应用格：**圆角卡片**（浅色底）+ 圆角图标块 + 应用名。
     *
     * ★ 和旧版的区别：旧版是裸图标直接排在面板上，图标之间没有边界，
     *   在深色玻璃上糊成一片。现在每格有 7% 白底 + 16dp 圆角，
     *   图标再套一层 12% 白的 14dp 圆角块 —— 两层轻白叠出「层次」，
     *   这是玻璃面板上做卡片感最省事、也最不出错的做法。
     */
    private fun appItem(pkg: String, intent: Intent): View {
        val t = tokens()
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(5), dp(6), dp(5), dp(7))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(16f)
                setColor(0x14FFFFFF)
            }
        }

        // 图标坐进一个圆角方块里，比裸图标更有分量
        val iconBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(14f)
                setColor(0x1FFFFFFF)
            }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        iconBox.addView(
            ImageView(this).apply {
                setImageDrawable(Sidebar.icon(this@SidebarService, pkg))
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
            }
        )
        cell.addView(iconBox)

        cell.addView(
            TextView(this).apply {
                text = Sidebar.label(this@SidebarService, pkg)
                setTextColor(t.onSurface)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                maxLines = 1
                // 两列比原来一列窄，长名字（如「Re:从零开始的异世界生活」）会硬裁掉半个字，
                // 加省略号至少能看出「名字没显示完」
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            }
        )

        cell.isClickable = true
        // 按下去的高亮，松手恢复
        cell.setOnTouchListener { v, ev ->
            runCatching {
                val reduced = StylePref.reducedMotionSystem()
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.animate()
                        .scaleX(if (reduced) 1f else MotionSpec.PRESS_SCALE)
                        .scaleY(if (reduced) 1f else MotionSpec.PRESS_SCALE)
                        .alpha(0.72f)
                        .setDuration(MotionSpec.PRESS_MS)
                        .setInterpolator(easeOut())
                        .start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate()
                        .scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(MotionSpec.HINT_MS)
                        .setInterpolator(easeOut())
                        .start()
                }
            }
            false
        }
        cell.setOnClickListener {
            runCatching {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            closePanel()
        }
        return cell
    }

    // ---------------- 滑入 / 滑出 ----------------

    /** 滑入：从屏幕右缘外平移进来（窗口本体始终在屏幕内）。 */
    private fun slideIn(v: View) {
        animating = true
        v.translationX = panelWidthPx.toFloat()
        v.alpha = 0f
        animate(v, panelWidthPx.toFloat(), 0f, 0f, 1f, then = null)
    }

    /** 滑出：平移回屏幕右缘，结束后把窗口整个移除。 */
    private fun slideOut(v: View) {
        val from = v.translationX
        animate(v, from, panelWidthPx.toFloat(), 1f, 0f) { removePanel() }
    }

    /**
     * 手写补间：不引动画库，也不用 postDelayed 组合链
     * （第一版滑入/滑出两条链一断，窗口就留在屏幕上）。
     */
    private var runningAnimator: ValueAnimator? = null
    private var animCancelled = false

    /**
     * Apple 风面板动画：从当前呈现值起步、强 ease-out、只动 translationX / alpha；
     * 新的手势会 cancel 上一条动画并无缝接管（可中断，不会跳变）。
     * 减少动态效果时退化为短交叉淡入，不做位移。
     */
    private fun animate(
        v: View,
        @Suppress("UNUSED_PARAMETER") txFrom: Float, txTo: Float,
        @Suppress("UNUSED_PARAMETER") aFrom: Float, aTo: Float,
        then: (() -> Unit)?
    ) {
        animCancelled = true
        runningAnimator?.cancel()
        animCancelled = false
        animating = true
        val reduced = StylePref.reducedMotionSystem()
        val fromTx = v.translationX
        val fromA = v.alpha
        val va = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (reduced) MotionSpec.REDUCED_MS else MotionSpec.SHEET_MS
            interpolator = easeOut()
            addUpdateListener { a ->
                val p = a.animatedValue as Float
                v.translationX = if (reduced) 0f else fromTx + (txTo - fromTx) * p
                v.alpha = fromA + (aTo - fromA) * p
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    animCancelled = true
                }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (animCancelled) return   // 被新手势接管，不要误移除窗口
                    animating = false
                    then?.invoke()
                }
            })
        }
        runningAnimator = va
        va.start()
    }

    // ---------------- 工具 ----------------

    private fun overlayParams(width: Int, height: Int, x: Int, y: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            width, height, type,
            // 不抢焦点（不打断输入法）、面板外点击仍落到下层应用
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt().coerceAtLeast(1)
    private fun dpF(v: Float): Float = v * resources.displayMetrics.density
}
