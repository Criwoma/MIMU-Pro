package com.mimu.ui.pro.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import com.mimu.ui.pro.hook.xp.MethodHook.MethodHookParam
import com.qyin.liquidglass.GlassLens
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SettingsSearchHook —— 给系统设置主页加一个悬浮「搜索入口」。
 *
 * 2026-12-31 重做：
 *   · 不再给 DecorView 子容器加底部 padding —— 不占固定位置，真正悬浮在系统设置内容之上；
 *   · 悬浮胶囊使用青音 GlassLens 并传入真实背景取样（设置页面渲染内容），走真实折射/模糊路径；
 *   · 监听列表滚动：滑到接近底部（关于手表等最后一批条目进入底部区域）时胶囊自动下滑淡出并变为不可点，
 *     向上滑回来再出现，避免挡住最后一项。
 */
object SettingsSearchHook {

    private const val TAG = "MIMUPro/SetSearch"
    private const val SETTINGS_PKG = "com.android.settings"
    private const val HOST_PKG = "com.mimu.ui.pro"
    private const val SEARCH_ACTIVITY = "com.mimu.ui.pro.ui.SettingsSearchActivity"

    /** 搜索入口高度（dp）。 */
    private const val BAR_HEIGHT_DP = 52f
    private const val SNAP_SCALE = 0.5f
    private const val CAPTURE_MIN_INTERVAL_MS = 110L

    private val installed = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())

    /** 每个 Activity 只挂一次入口。 */
    private val touched = java.util.Collections.newSetFromMap(
        java.util.WeakHashMap<View, Boolean>()
    )

    fun installAll() {
        if (!installed.compareAndSet(false, true)) return
        try {
            Hook.hookAllMethods(
                Activity::class.java,
                "onCreate",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val act = param.thisObject as? Activity ?: return
                        if (act.packageName != SETTINGS_PKG) return
                        // 只在「设置」主页注入；子页不挂。
                        if (!isSettingsHome(act)) return
                        main.postDelayed({ runCatching { attach(act) } }, 220)
                    }
                }
            )
            Log.i(TAG, "SettingsSearchHook 已安装")
        } catch (t: Throwable) {
            Log.w(TAG, "install fail: ${t.message}")
        }
    }

    /** 是不是「设置」的主页（Dashboard）。 */
    private fun isSettingsHome(act: Activity): Boolean {
        val cn = try { act.componentName?.className ?: act.javaClass.name } catch (_: Throwable) {
            act.javaClass.name
        }
        val pkg = try { act.packageName } catch (_: Throwable) { "" }
        if (pkg != SETTINGS_PKG) return false
        if (cn.contains("SubSettings")) return false
        try {
            val i = act.intent
            if (i != null) {
                if (!i.getStringExtra(":settings:show_fragment").isNullOrEmpty()) return false
                if (i.dataString.orEmpty().contains("android.settings.")) return false
            }
        } catch (_: Throwable) {}
        return try {
            val probe = Intent(android.provider.Settings.ACTION_SETTINGS)
            probe.addCategory(Intent.CATEGORY_DEFAULT)
            probe.setPackage(pkg)
            val home = act.packageManager.resolveActivity(probe, 0)?.activityInfo?.name
            !home.isNullOrEmpty() && cn == home
        } catch (_: Throwable) {
            false
        }
    }

    private fun dp(ctx: Context, v: Float): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    private fun findScrollable(v: View, exclude: View): View? {
        if (v !== exclude) {
            try {
                if (v.canScrollVertically(1) || v.canScrollVertically(-1)) return v
            } catch (_: Throwable) {
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = v.getChildAt(i)
                if (c === exclude) continue
                val hit = findScrollable(c, exclude)
                if (hit != null) return hit
            }
        }
        return null
    }

    /** View 的滚动范围方法都是 protected，用反射转发到实际滚动容器（RecyclerView/ScrollView 会重写）。 */
    private fun scrollMetric(v: View?, method: String): Int = try {
        if (v == null) 0 else {
            val m = View::class.java.getDeclaredMethod(method)
            m.isAccessible = true
            (m.invoke(v) as? Int) ?: 0
        }
    } catch (_: Throwable) {
        0
    }

    private fun attach(act: Activity) {
        val root = act.window?.decorView as? ViewGroup ?: return
        if (!touched.add(root)) return

        // 总开关（MIMU Pro → 系统增强 → 系统设置搜索）：走全局 SystemProperties 属性，跨进程可读。
        val enabled = runCatching {
            val cl = Class.forName("android.os.SystemProperties")
            val get = cl.getMethod("get", String::class.java)
            (get.invoke(null, "persist.mimupro.settings_search") as? String) != "0"
        }.getOrDefault(true)
        if (!enabled) return

        val ctx = act
        val dens = ctx.resources.displayMetrics.density
        val barH = (BAR_HEIGHT_DP * dens + 0.5f).toInt()
        val gap = dp(ctx, 10f)
        // 2026-12-31：系统设置搜索的青音液态玻璃默认关闭；开启后才接入真实背景取样玻璃。
        val glassOn = runCatching {
            val cl = Class.forName("android.os.SystemProperties")
            val get = cl.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, "persist.mimupro.settings_search_glass", "0") as? String) == "1"
        }.getOrDefault(false)

        fun openSearchPage() {
            try {
                val i = Intent().apply {
                    setClassName(HOST_PKG, SEARCH_ACTIVITY)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(i)
            } catch (t: Throwable) {
                Log.w(TAG, "打开搜索页失败: ${t.message}")
            }
        }

        // 搜索入口胶囊：只有图标 + 提示文案 + 右箭头，点一下进入独立搜索页。
        val glass: QyinGlassDrawable? = if (glassOn) {
            QyinGlassDrawable(dens, 23f, 0xE6161C26.toInt())
        } else {
            null
        }
        val plainBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 23f * dens
            setColor(0xE6161C26.toInt())
        }
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glass ?: plainBg
            elevation = 8 * dens
            clipToOutline = false
            setPadding((13 * dens).toInt(), 0, (12 * dens).toInt(), 0)
            isClickable = true
            isFocusable = false
            contentDescription = "搜索设置"
            setOnClickListener { openSearchPage() }
        }
        val icon = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            setColorFilter(0xD9FFFFFF.toInt())
        }
        pill.addView(icon, LinearLayout.LayoutParams((17 * dens).toInt(), (17 * dens).toInt()))
        pill.addView(TextView(ctx).apply {
            text = "搜索设置项"
            textSize = 14.5f
            setTextColor(0x8CFFFFFF.toInt())
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            setPadding((9 * dens).toInt(), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -1, 1f))
        pill.addView(TextView(ctx).apply {
            text = "›"
            textSize = 20f
            setTextColor(0x8CFFFFFF.toInt())
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams((20 * dens).toInt(), -1))

        // 不再调用 applySafeArea：系统设置内容保持全屏高度，胶囊只是悬浮叠层。
        root.addView(pill, FrameLayout.LayoutParams(-1, barH, Gravity.BOTTOM).apply {
            leftMargin = dp(ctx, 12f)
            rightMargin = dp(ctx, 12f)
            bottomMargin = gap
        })

        // ── 真实背景取样：把设置页面内容（不含悬浮胶囊）按其当前位置画进低分辨率底图 ──
        var contentRoot: View? = null
        var snapshot: Bitmap? = null
        val snapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val tv = TypedValue()
        val windowBg = if (ctx.theme.resolveAttribute(android.R.attr.colorBackground, tv, true)) tv.data
        else 0xFF000000.toInt()

        val backdrop = GlassLens.Backdrop { local ->
            val b = snapshot
            val cr = contentRoot
            if (b == null || b.isRecycled || cr == null || pill.width <= 0 || pill.height <= 0) {
                return@Backdrop
            }
            if (cr.width <= 0 || cr.height <= 0) return@Backdrop
            val pLoc = IntArray(2)
            val cLoc = IntArray(2)
            pill.getLocationInWindow(pLoc)
            cr.getLocationInWindow(cLoc)
            val scale = b.width.toFloat() / cr.width.toFloat()
            if (scale <= 0f) return@Backdrop
            val left = (cLoc[0] - pLoc[0]).toFloat()
            val top = (cLoc[1] - pLoc[1]).toFloat()
            local.drawBitmap(
                b, null,
                RectF(left, top, left + b.width / scale, top + b.height / scale),
                snapPaint
            )
        }

        var lastCaptureAt = 0L
        var captureQueued = false
        var pillShown = true

        fun resolveContentRoot(): View? {
            for (i in 0 until root.childCount) {
                val c = root.getChildAt(i)
                if (c !== pill) return c
            }
            return null
        }

        fun captureSnapshot() {
            captureQueued = false
            if (glass == null || !pillShown) return
            val cr = contentRoot ?: resolveContentRoot()?.also { contentRoot = it } ?: return
            val w = cr.width
            val h = cr.height
            if (w <= 0 || h <= 0) return
            try {
                val bw = (w * SNAP_SCALE).toInt().coerceAtLeast(1)
                val bh = (h * SNAP_SCALE).toInt().coerceAtLeast(1)
                var bmp = snapshot
                if (bmp == null || bmp.isRecycled || bmp.width != bw || bmp.height != bh) {
                    try { bmp?.recycle() } catch (_: Throwable) {}
                    bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                    snapshot = bmp
                }
                val canvas = Canvas(bmp)
                canvas.scale(bw.toFloat() / w.toFloat(), bh.toFloat() / h.toFloat())
                canvas.drawColor(windowBg)
                cr.draw(canvas)
                // 首次成功拿到真实画面后再交给 GlassLens；此前保持分层光影兜底。
                glass?.setBackdrop(backdrop)
                glass?.invalidateSelf()
                lastCaptureAt = android.os.SystemClock.uptimeMillis()
            } catch (t: Throwable) {
                Log.w(TAG, "背景取样失败: ${t.message}")
            }
        }

        val captureRunnable = Runnable { captureSnapshot() }
        fun requestCapture() {
            if (glass == null || !pillShown) return
            val now = android.os.SystemClock.uptimeMillis()
            val wait = if (snapshot == null) 0L
            else (CAPTURE_MIN_INTERVAL_MS - (now - lastCaptureAt)).coerceAtLeast(0L)
            if (wait == 0L) {
                main.removeCallbacks(captureRunnable)
                captureQueued = false
                captureSnapshot()
            } else if (!captureQueued) {
                captureQueued = true
                main.postDelayed(captureRunnable, wait)
            }
        }

        // ── 悬浮与滚动让位 ──
        // 1) 用户在滚动/移动时胶囊隐藏，避免盖住「存储」等列表项；
        // 2) 停止移动超过 3 秒后自动显现；
        // 3) 接近底部时不自动显现，保证「关于手表」等最后一批条目完整可见。
        var scroller: View? = null
        var lastScrollOffset = -1
        var hiddenByScroll = false
        var nearBottom = false
        val hiddenY = (barH + gap).toFloat()
        val hideThreshold = barH + gap + dp(ctx, 8f)
        val IDLE_SHOW_MS = 3000L

        fun computeNearBottom(): Boolean {
            val s = scroller ?: findScrollable(root, pill)?.also { scroller = it } ?: return false
            val range = scrollMetric(s, "computeVerticalScrollRange")
            if (range <= 0) return false
            val extent = scrollMetric(s, "computeVerticalScrollExtent")
            val offset = scrollMetric(s, "computeVerticalScrollOffset")
            val remaining = (range - extent - offset).coerceAtLeast(0)
            return remaining <= hideThreshold
        }

        fun updatePillVisibility(animate: Boolean, reveal: Boolean = false) {
            nearBottom = computeNearBottom()
            val show = !nearBottom && (reveal || !hiddenByScroll)
            if (show == pillShown) {
                if (show && pill.visibility != View.VISIBLE) pill.visibility = View.VISIBLE
                return
            }
            pillShown = show
            pill.animate().cancel()
            if (show) {
                pill.isClickable = true
                if (!animate) {
                    pill.visibility = View.VISIBLE
                    pill.alpha = 1f
                    pill.translationY = 0f
                    requestCapture()
                } else {
                    pill.visibility = View.VISIBLE
                    pill.alpha = 0f
                    pill.translationY = hiddenY
                    pill.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(180L)
                        .withEndAction {
                            if (pillShown) requestCapture()
                        }
                        .start()
                }
            } else {
                pill.isClickable = false
                if (!animate) {
                    pill.alpha = 0f
                    pill.translationY = hiddenY
                    pill.visibility = View.INVISIBLE
                } else {
                    pill.animate()
                        .alpha(0f)
                        .translationY(hiddenY)
                        .setDuration(160L)
                        .withEndAction {
                            if (!pillShown) pill.visibility = View.INVISIBLE
                        }
                        .start()
                }
            }
        }

        val idleShowRunnable = Runnable {
            hiddenByScroll = false
            updatePillVisibility(true, reveal = true)
        }

        fun scheduleIdleShow() {
            main.removeCallbacks(idleShowRunnable)
            main.postDelayed(idleShowRunnable, IDLE_SHOW_MS)
        }

        val scrollObs = ViewTreeObserver.OnScrollChangedListener {
            val s = scroller ?: findScrollable(root, pill)
            if (s != null) {
                scroller = s
                val off = scrollMetric(s, "computeVerticalScrollOffset")
                if (off >= 0) {
                    if (lastScrollOffset >= 0 && off != lastScrollOffset) {
                        // 用户正在移动列表：先藏起来，停止移动 3 秒后再自动显现
                        hiddenByScroll = true
                    }
                    lastScrollOffset = off
                }
            }
            updatePillVisibility(true)
            scheduleIdleShow()
            requestCapture()
        }
        val layoutObs = ViewTreeObserver.OnGlobalLayoutListener {
            contentRoot = resolveContentRoot()
            scroller = null
            lastScrollOffset = -1
            updatePillVisibility(false)
            scheduleIdleShow()
            requestCapture()
        }
        val vto = root.viewTreeObserver
        vto.addOnScrollChangedListener(scrollObs)
        vto.addOnGlobalLayoutListener(layoutObs)

        pill.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                try {
                    val o = root.viewTreeObserver
                    if (o.isAlive) {
                        o.removeOnScrollChangedListener(scrollObs)
                        o.removeOnGlobalLayoutListener(layoutObs)
                    }
                } catch (_: Throwable) {}
                main.removeCallbacks(captureRunnable)
                main.removeCallbacks(idleShowRunnable)
                try { snapshot?.recycle() } catch (_: Throwable) {}
                snapshot = null
                glass?.setBackdrop(null)
            }
        })

        // 首帧：等布局完成后再取内容根与滚动容器。
        root.post {
            contentRoot = resolveContentRoot()
            scroller = findScrollable(root, pill)
            updatePillVisibility(false)
            scheduleIdleShow()
            requestCapture()
        }

        Log.i(TAG, "已挂载悬浮搜索入口（真实玻璃取样）：${act.javaClass.simpleName}")
    }
}
