package com.mimu.ui.pro.hook

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.mimu.ui.pro.core.SettingsIndex
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import com.mimu.ui.pro.hook.xp.MethodHook.MethodHookParam
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SettingsSearchHook —— 给系统设置加一个「悬浮搜索」（2026-11-28 新增）。
 *
 * ── 用户提的需求 ──
 *   ① 搜索框悬浮在系统设置最下面，不管在哪个页面都能看到；
 *   ② 要留安全区，别把系统的选项挡住；
 *   ③ 风格参考 SystemUI 那套「假液态玻璃」；
 *   ④ 搜「悬浮窗」要能跳到「辅助功能」里对应页面，不只是搜名字。
 *
 * ── 怎么做的 ──
 *   1. Hook `Activity.onCreate`，只在 `com.android.settings` 进程里生效；
 *   2. 往 DecorView 上叠一个 FrameLayout（不拦截系统本身的触摸）；
 *   3. 给根 View 加 bottom padding = 搜索框高度 + 12dp —— 这就是「安全区」，
 *      系统列表滚到底时最后一项不会被搜索框压住；
 *   4. 输入时调 [SettingsIndex.search]，结果用一个浮层列表展示，点击直接
 *      startActivity 跳到目标设置页。
 *
 * ── 关于「假液态玻璃」──
 *   SystemUI 那套靠 `RenderEffect` 做实时模糊，但那是 API 31+ 才有的。
 *   本机是 Android 8.1（API 27），没有 RenderEffect，所以这里用
 *   「半透明白 + 顶部高光线 + 外阴影」模拟玻璃质感 —— 观感接近，代价为零。
 */
object SettingsSearchHook {

    private const val TAG = "MIMUPro/SetSearch"
    private const val SETTINGS_PKG = "com.android.settings"

    /** 搜索框总高度（dp），安全区就按这个值算。 */
    private const val BAR_HEIGHT_DP = 52f

    private val installed = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())

    /** 每个 Activity 只挂一次浮层。 */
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
                        // 稍等一拍再挂：让系统自己的 setContentView 先完成
                        main.postDelayed({ runCatching { attach(act) } }, 220)
                    }
                }
            )
            Log.i(TAG, "SettingsSearchHook 已安装")
        } catch (t: Throwable) {
            Log.w(TAG, "install fail: ${t.message}")
        }
    }

    /* ────────────────────────────────────────────────────────────── */

    private fun dp(ctx: Context, v: Float): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    @SuppressLint("SetTextI18n")
    private fun attach(act: Activity) {
        val root = act.window?.decorView as? ViewGroup ?: return
        if (!touched.add(root)) return

        val ctx = act
        val dens = ctx.resources.displayMetrics.density
        val barH = (BAR_HEIGHT_DP * dens + 0.5f).toInt()
        val gap = (10 * dens).toInt()

        // ── ① 安全区：给内容区加底部留白，最后一项不会被压住 ──
        applySafeArea(root, barH + gap)

        // ── ② 玻璃质感的外壳（浮在最上层，不挡内容触摸）──
        val overlay = FrameLayout(ctx).apply {
            isClickable = false
            isFocusable = false
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            leftMargin = (12 * dens).toInt()
            rightMargin = (12 * dens).toInt()
            bottomMargin = (8 * dens).toInt()
        }
        root.addView(overlay, lp)

        // 玻璃卡片
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBackground(ctx, (22 * dens).toInt())
            elevation = 8 * dens
            setPadding((14 * dens).toInt(), (10 * dens).toInt(), (14 * dens).toInt(), (10 * dens).toInt())
        }
        overlay.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // 输入行：放大镜 + 输入框
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        card.addView(row, LinearLayout.LayoutParams(-1, barH - (20 * dens).toInt()))

        val icon = TextView(ctx).apply {
            text = "搜"
            setTextColor(0xFF6B7280.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, (8 * dens).toInt(), 0)
        }
        row.addView(icon, LinearLayout.LayoutParams(-2, -1))

        val input = EditText(ctx).apply {
            hint = "搜索设置"
            textSize = 14f
            setTextColor(0xFF111827.toInt())
            setHintTextColor(0xFF9CA3AF.toInt())
            background = null
            maxLines = 1
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        row.addView(input, LinearLayout.LayoutParams(0, -1, 1f))

        // 结果列表（默认隐藏）
        val results = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(results, ViewGroup.LayoutParams(-1, -2))
        }
        card.addView(scroll, LinearLayout.LayoutParams(-1, (200 * dens).toInt()).apply {
            topMargin = (8 * dens).toInt()
        })
        scroll.visibility = View.GONE

        fun render(query: String) {
            results.removeAllViews()
            if (query.isBlank()) {
                scroll.visibility = View.GONE
                return
            }
            val hits = SettingsIndex.search(ctx, query)
            scroll.visibility = if (hits.isEmpty()) View.GONE else View.VISIBLE
            if (hits.isEmpty()) {
                val empty = TextView(ctx).apply {
                    text = "没找到「$query」相关的设置"
                    textSize = 12.5f
                    setTextColor(0xFF9CA3AF.toInt())
                    setPadding(0, (6 * dens).toInt(), 0, (6 * dens).toInt())
                }
                results.addView(empty)
                scroll.visibility = View.VISIBLE
                return
            }
            hits.forEach { e ->
                val item = TextView(ctx).apply {
                    text = e.title
                    textSize = 14f
                    setTextColor(0xFF111827.toInt())
                    setPadding(0, (9 * dens).toInt(), 0, (9 * dens).toInt())
                    isClickable = true
                    setOnClickListener {
                        runCatching {
                            ctx.startActivity(e.toIntent())
                        }.onFailure { t ->
                            Log.w(TAG, "跳转失败 ${e.activity}: ${t.message}")
                        }
                        input.setText("")
                        scroll.visibility = View.GONE
                    }
                }
                val divider = View(ctx).apply {
                    setBackgroundColor(0x14000000)
                }
                results.addView(divider, LinearLayout.LayoutParams(-1, 1))
                results.addView(item, LinearLayout.LayoutParams(-1, -2))
            }
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                render(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        input.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val first = SettingsIndex.search(ctx, v.text.toString()).firstOrNull()
                if (first != null) {
                    runCatching { ctx.startActivity(first.toIntent()) }
                    input.setText("")
                    scroll.visibility = View.GONE
                }
                true
            } else false
        }

        Log.i(TAG, "已挂载搜索框：${act.javaClass.simpleName}")
    }

    /**
     * 安全区：给 DecorView 里最外层的内容容器加底部 padding。
     *
     * 不能直接给 decorView 加 —— 会把状态栏区域也算进去。
     * 策略：找 decorView 的第一个子 View（通常是 content 容器），给它加 padding。
     */
    private fun applySafeArea(root: ViewGroup, extraBottom: Int) {
        try {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                if (child is ViewGroup && child.id != android.R.id.content) {
                    // 常见结构：decorView -> LinearLayout(含状态栏占位 + content)
                    // 给这个容器加 padding 即可，不用递归太深
                    child.setPadding(
                        child.paddingLeft,
                        child.paddingTop,
                        child.paddingRight,
                        child.paddingBottom + extraBottom
                    )
                    return
                }
            }
            // 退路：直接给 content 加
            val content = root.findViewById<ViewGroup>(android.R.id.content)
            content?.setPadding(
                content.paddingLeft,
                content.paddingTop,
                content.paddingRight,
                content.paddingBottom + extraBottom
            )
        } catch (t: Throwable) {
            Log.w(TAG, "safeArea fail: ${t.message}")
        }
    }

    /** 假液态玻璃：半透明白 + 顶部高光内阴影 + 圆角。 */
    private fun glassBackground(ctx: Context, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            colors = intArrayOf(
                0xF2FFFFFF.toInt(),   // 顶部：更亮
                0xE6F7F8FA.toInt()    // 底部：略灰，形成玻璃的厚度感
            )
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setStroke(1, 0x33FFFFFF)
        }
    }
}
