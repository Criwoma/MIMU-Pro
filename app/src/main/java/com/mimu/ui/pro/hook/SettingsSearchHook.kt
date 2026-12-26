package com.mimu.ui.pro.hook

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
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
 * ── 使用者提的需求 ──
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

    /** 搜索索引构建 / 包查询放在后台线程，避免首键入时在主线程枚举 PackageManager 造成卡顿。 */
    private val searchPool = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "mimu-settings-search").apply { isDaemon = true }
    }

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
                        // ★ 2026-11-28 使用者明确要求：**只在「设置」主页注入**。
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
        val cn = try { act.componentName?.className ?: act.javaClass.name } catch (_: Throwable) {
            act.javaClass.name
        }
        val pkg = try { act.packageName } catch (_: Throwable) { "" }

        // ① 包名必须就是系统设置
        if (pkg != "com.android.settings") return false
        // ② 子页面一律排除（SubSettings 及其派生）
        if (cn.contains("SubSettings")) return false

        try {
            val i = act.intent
            if (i != null) {
                // 带 show_fragment = 直接打开某个子页 → 不是首页
                if (!i.getStringExtra(":settings:show_fragment").isNullOrEmpty()) return false
                // data 指向具体设置页 → 不是首页
                if (i.dataString.orEmpty().contains("android.settings.")) return false
            }
        } catch (_: Throwable) {
        }

        // ③ 只认「系统里 ACTION_SETTINGS 实际解析到的那个组件」。
        //    ★ 2026-11-29 收紧：上一版还有类名 contains 兜底，结果子页面也被判成首页，
        //      搜索框又到处出现。现在解析不到就直接返回 false —— 宁可不显示，也不乱显示。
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

    /* ────────────────────────────────────────────────────────────── */

    /** 圆角底 + 可选 1px 描边（全部代码画，不引 drawable 资源）。 */
    /**
     * 圆角底（2026-11-29 v2）：支持**竖向渐变**。
     *
     * ★ 为什么不用纯色：系统设置里的搜索条要看起来像"玻璃"，
     *   而 API 27 没有真模糊，能用只有渐变 + 描边 + 阴影。
     *   上沿亮、下沿略沉，视觉上就有厚度；纯色永远是一张贴纸。
     *
     * @param bottomAlpha 底部比顶部暗多少（0 = 不用渐变）
     */
    private fun roundRect(
        color: Int,
        radius: Int,
        stroke: Int = 0,
        bottomAlpha: Int = 0
    ): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = radius.toFloat()
            if (stroke != 0) setStroke(1, stroke)
            if (bottomAlpha == 0) {
                setColor(color)
            } else {
                // 顶部原色 → 底部稍微压暗，模拟玻璃下沿的沉降
                val base = android.graphics.Color.argb(
                    android.graphics.Color.alpha(color),
                    android.graphics.Color.red(color),
                    android.graphics.Color.green(color),
                    android.graphics.Color.blue(color)
                )
                val dark = android.graphics.Color.argb(
                    (android.graphics.Color.alpha(base) * (100 - bottomAlpha) / 100),
                    android.graphics.Color.red(base),
                    android.graphics.Color.green(base),
                    android.graphics.Color.blue(base)
                )
                colors = intArrayOf(base, dark)
                gradientType = android.graphics.drawable.GradientDrawable.LINEAR_GRADIENT
                orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
            }
        }

    private fun dp(ctx: Context, v: Float): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    @SuppressLint("SetTextI18n")
    private fun attach(act: Activity) {
        val root = act.window?.decorView as? ViewGroup ?: return
        if (!touched.add(root)) return

        // ★ 2026-12-04：新增总开关（MIMU Pro → 设置 → 系统设置搜索）。
        //   为什么用属性而不是 SharedPreferences：
        //     这段代码跑在 **com.android.settings 进程**里，
        //     读 MIMU Pro 自己的 shared_prefs 是跨应用的，SELinux 大概率拒绝；
        //     而 SystemProperties 是全局可读的，写一次两个进程都能看到。
        //   默认开启：老用户升级上来行为不变，想去掉的人在 App 里关。
        val enabled = runCatching {
            val cl = Class.forName("android.os.SystemProperties")
            val get = cl.getMethod("get", String::class.java)
            (get.invoke(null, "persist.mimupro.settings_search") as? String) != "0"
        }.getOrDefault(true)
        if (!enabled) return

        val ctx = act
        val dens = ctx.resources.displayMetrics.density
        val barH = (BAR_HEIGHT_DP * dens + 0.5f).toInt()
        val gap = (10 * dens).toInt()

        // ── ① 安全区：给内容区加底部留白，最后一项不会被压住 ──
        applySafeArea(root, barH + gap)

        // ── ② 悬浮搜索条（2026-11-29 第二次重做）──
        //
        //  需求：「搜索也要毛玻璃，而且搜索不用那么宽，
        //            差不多要在两边留下两个圆形小控件的位置」。
        //
        //  结构改成三段，全部半透明白 + 1px 描边 + 阴影（和 App 内的玻璃层同一种语言）：
        //      [◯ 关闭]   [──── 搜索胶囊 ────]   [◯ 清空]
        //  左右两个圆形按钮和胶囊等高，间距 8dp —— 视觉上是一组节奏一致的控件，
        //  而不是"一条通栏搜索框"。胶囊宽度由 weight=1 自动吃掉中间剩余空间。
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
            // 结果也用玻璃底：和图下的胶囊是一套材质
            background = roundRect(0xF2FFFFFF.toInt(), (18 * dens).toInt(), 0x14000000, bottomAlpha = 10)
            elevation = 10 * dens
            addView(results, ViewGroup.LayoutParams(-1, -2))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, (210 * dens).toInt()).apply {
            bottomMargin = (8 * dens).toInt()
        })

        // 胶囊本体（先建，稍后插到中间）
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundRect(0xEFFFFFFF.toInt(), (23 * dens).toInt(), 0x1F000000, bottomAlpha = 12)
            elevation = 8 * dens
            setPadding((12 * dens).toInt(), 0, (6 * dens).toInt(), 0)
        }

        val icon = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            setColorFilter(0xFF6B7280.toInt())
        }
        pill.addView(icon, LinearLayout.LayoutParams((16 * dens).toInt(), (16 * dens).toInt()))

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

        fun closeResults() {
            results.removeAllViews()
            scroll.visibility = View.GONE
        }

        fun renderHits(hits: List<SettingsIndex.Entry>) {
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
                item.addView(TextView(ctx).apply {
                    text = e.title
                    textSize = 14f
                    setTextColor(0xFF111827.toInt())
                }, LinearLayout.LayoutParams(-1, -2))
                results.addView(item, LinearLayout.LayoutParams(-1, -2))
            }
            scroll.visibility = View.VISIBLE
        }

        fun render(query: String) {
            closeResults()
            val q = query.trim()
            if (q.isBlank()) return
            searchPool.execute {
                val hits = runCatching { SettingsIndex.search(ctx, q) }.getOrDefault(emptyList())
                main.post {
                    // 输入已经变了：丢弃这次过期的查询结果，避免覆盖新输入
                    if (input.text.toString().trim() != q) return@post
                    renderHits(hits)
                }
            }
        }

        // 左右两个圆形小控件（和胶囊等高）
        val circleSize = barH

        fun circle(glyph: String, desc: String, onClick: () -> Unit): TextView =
            TextView(ctx).apply {
                text = glyph
                contentDescription = desc
                textSize = 15f
                setTextColor(0xFF6B7280.toInt())
                gravity = Gravity.CENTER
                background = roundRect(0xEFFFFFFF.toInt(), circleSize / 2, 0x1F000000, bottomAlpha = 12)
                elevation = 6 * dens
                isClickable = true
                setOnClickListener { onClick() }
            }

        val closeBtn = circle("✕", "关闭搜索") {
            input.setText("")
            closeResults()
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE)
                    as? android.view.inputmethod.InputMethodManager
            imm?.hideSoftInputFromWindow(input.windowToken, 0)
            input.clearFocus()
        }

        val clearBtn = circle("⌫", "清空") {
            input.setText("")
            closeResults()
            input.requestFocus()
        }

        // ★ 修一处首帧 bug：清空按钮初始应该是「隐形但占位」（INVISIBLE 不是 GONE，
        //   否则中间的胶囊会因为右侧宽度变化而跳动）。
        clearBtn.visibility = View.INVISIBLE

        // 组装：左圆 → 胶囊 → 右圆（顺序决定左右，必须按这个顺序 add）
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        panel.addView(bar, LinearLayout.LayoutParams(-1, barH))
        bar.addView(closeBtn, LinearLayout.LayoutParams(circleSize, circleSize))
        bar.addView(pill, LinearLayout.LayoutParams(0, barH, 1f).apply {
            leftMargin = (8 * dens).toInt()
            rightMargin = (8 * dens).toInt()
        })
        bar.addView(clearBtn, LinearLayout.LayoutParams(circleSize, circleSize))

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                clearBtn.visibility = if (s.isNullOrBlank()) View.INVISIBLE else View.VISIBLE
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
}
