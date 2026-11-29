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
import android.widget.ImageView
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
                        // ★ 2026-11-28 用户明确要求：**只在「设置」主页注入**。
                        //   以前是"只要是设置进程的 Activity 就挂"，结果进任何子页
                        //   （WLAN / 蓝牙 / 显示…）底下都顶着一个搜索框，重复且很吵。
                        if (!isSettingsHome(act)) return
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

    /**
     * 是不是「设置」的**主页**（Dashboard）。
     *
     * 判定顺序（保守优先）：
     *   ① 类名带 SubSettings → 子页，不挂；
     *   ② Intent 带 `:settings:show_fragment` → 系统用这个参数直接打开某个子页，不挂；
     *   ③ Intent 的 data 指向 `android.settings.*` 某个具体页面 → 不是首页，不挂；
     *   ④ 剩下的、类名以 `.Settings` / `.SettingsActivity` 结尾的，就是首页。
     *
     * ★ 为什么不用"当前 Fragment 是不是 Dashboard"：那要读内部字段名（混淆），
     *   一次 ROM 更新就废；上面四条全是公开的 Intent 约定，稳。
     */
    private fun isSettingsHome(act: Activity): Boolean {
        val cn = try {
            act.componentName?.className ?: act.javaClass.name
        } catch (_: Throwable) {
            act.javaClass.name
        }
        if (cn.contains("SubSettings")) return false
        try {
            val i = act.intent ?: return cn.endsWith(".Settings")
            val frag = i.getStringExtra(":settings:show_fragment")
            if (!frag.isNullOrEmpty()) return false
            val data = i.dataString.orEmpty()
            if (data.contains("android.settings.") && !data.endsWith("SETTINGS")) return false
        } catch (_: Throwable) {
        }
        return cn.endsWith(".Settings") || cn.endsWith(".SettingsActivity")
    }

    /* ────────────────────────────────────────────────────────────── */

    /** 圆角底 + 可选 1px 描边（全部代码画，不引 drawable 资源）。 */
    private fun roundRect(color: Int, radius: Int, stroke: Int = 0): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            if (stroke != 0) setStroke(1, stroke)
        }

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

        // ── ② 悬浮搜索胶囊（2026-11-28 重做）──
        //
        //  用户原话：「搜索栏做的很垃圾，重做」。上一版的问题：
        //    · 一个"搜"字当图标（不是图标，是个汉字）—— 一眼廉价；
        //    · 玻璃卡片是竖着的长方块，和系统设置的圆角胶囊格格不入；
        //    · 结果列表直接把卡片撑高，输入时整条栏网上跳；
        //    · 没有清空按钮，输错了只能一个个删。
        //
        //  这一版：
        //    · 46dp 高的**胶囊**（半径 23dp），和系统设置自己的搜索框同一种形态；
        //    · 左侧用系统自带的放大镜图标（ic_menu_search），不再用文字冒充；
        //    · 结果卡片**浮在胶囊上方**，不改变胶囊尺寸，输入时不会抖；
        //    · 有内容时右侧出现「✕」清空；
        //    · 阴影 + 1px 描边，浮在列表之上但不抢内容。
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = false
            isFocusable = false
        }
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = (12 * dens).toInt()
            rightMargin = (12 * dens).toInt()
            bottomMargin = (10 * dens).toInt()
        })

        // 结果卡片（默认隐藏）
        val results = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            visibility = View.GONE
            background = roundRect(0xFAFFFFFF.toInt(), (18 * dens).toInt(), 0x14000000)
            elevation = 10 * dens
            addView(results, ViewGroup.LayoutParams(-1, -2))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, (210 * dens).toInt()).apply {
            bottomMargin = (8 * dens).toInt()
        })

        // 胶囊本体
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundRect(0xFBFFFFFF.toInt(), (23 * dens).toInt(), 0x1F000000)
            elevation = 8 * dens
            setPadding((14 * dens).toInt(), 0, (8 * dens).toInt(), 0)
        }
        panel.addView(pill, LinearLayout.LayoutParams(-1, barH))

        val icon = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            setColorFilter(0xFF6B7280.toInt())
        }
        pill.addView(icon, LinearLayout.LayoutParams((18 * dens).toInt(), (18 * dens).toInt()))

        val input = EditText(ctx).apply {
            hint = "搜索设置项"
            textSize = 15f
            setTextColor(0xFF111827.toInt())
            setHintTextColor(0xFF9CA3AF.toInt())
            background = null
            maxLines = 1
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding((10 * dens).toInt(), 0, (6 * dens).toInt(), 0)
        }
        pill.addView(input, LinearLayout.LayoutParams(0, -1, 1f))

        val clear = TextView(ctx).apply {
            text = "✕"
            textSize = 14f
            setTextColor(0xFF9CA3AF.toInt())
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding((8 * dens).toInt(), 0, (8 * dens).toInt(), 0)
            isClickable = true
            setOnClickListener { input.setText("") }
        }
        pill.addView(clear, LinearLayout.LayoutParams(-2, -1))

        fun closeResults() {
            results.removeAllViews()
            scroll.visibility = View.GONE
        }

        fun render(query: String) {
            closeResults()
            if (query.isBlank()) return
            val hits = SettingsIndex.search(ctx, query)
            if (hits.isEmpty()) {
                val empty = TextView(ctx).apply {
                    text = "没有找到相关设置"
                    textSize = 12.5f
                    setTextColor(0xFF9CA3AF.toInt())
                    setPadding((14 * dens).toInt(), (12 * dens).toInt(), 0, (12 * dens).toInt())
                }
                results.addView(empty, LinearLayout.LayoutParams(-1, -2))
                scroll.visibility = View.VISIBLE
                return
            }
            hits.forEachIndexed { i, e ->
                if (i > 0) {
                    results.addView(
                        View(ctx).apply { setBackgroundColor(0x0F000000) },
                        LinearLayout.LayoutParams(-1, 1)
                    )
                }
                val item = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(
                        (14 * dens).toInt(), (10 * dens).toInt(),
                        (14 * dens).toInt(), (10 * dens).toInt()
                    )
                    isClickable = true
                    setOnClickListener {
                        runCatching { ctx.startActivity(e.toIntent()) }
                            .onFailure { t -> Log.w(TAG, "跳转失败 ${e.activity}: ${t.message}") }
                        input.setText("")
                        closeResults()
                    }
                }
                val title = TextView(ctx).apply {
                    text = e.title
                    textSize = 14f
                    setTextColor(0xFF111827.toInt())
                }
                item.addView(title, LinearLayout.LayoutParams(-1, -2))
                results.addView(item, LinearLayout.LayoutParams(-1, -2))
            }
            scroll.visibility = View.VISIBLE
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                clear.visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE
                render(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        input.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                SettingsIndex.search(ctx, v.text.toString()).firstOrNull()?.let {
                    runCatching { ctx.startActivity(it.toIntent()) }
                }
                input.setText("")
                closeResults()
                true
            } else {
                false
            }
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
