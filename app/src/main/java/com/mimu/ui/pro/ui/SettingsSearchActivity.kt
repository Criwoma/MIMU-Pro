package com.mimu.ui.pro.ui

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.mimu.ui.pro.core.SettingsIndex
import com.mimu.ui.pro.core.SettingsSearch
import com.mimu.ui.pro.hook.QyinGlassDrawable
import com.qyin.liquidglass.GlassLens
import java.util.concurrent.Executors

/**
 * SettingsSearchActivity —— 系统设置搜索的独立结果页（2026-12-27 新增）。
 *
 * 以前设置主页底部的搜索条会把结果塞进一个悬浮 ScrollView，在 368×448 的小表盘上
 * 直接盖住系统设置列表。现在搜索条只作为入口：点一下进入本页面，顶部输入框 +
 * 整页结果列表，选中结果直接跳转对应系统设置子页。
 */
class SettingsSearchActivity : Activity() {

    private lateinit var input: EditText
    private lateinit var clearBtn: TextView
    private lateinit var summary: TextView
    private lateinit var results: LinearLayout
    private lateinit var scroll: ScrollView

    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mimu-search-page").apply { isDaemon = true }
    }
    private var hits: List<SettingsIndex.Entry> = emptyList()
    private var dens = 1f
    private var glassEnabled = false
    private lateinit var scene: SearchSceneDrawable

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dens = resources.displayMetrics.density
        glassEnabled = SettingsSearch.isGlassOn(this)
        scene = SearchSceneDrawable(dens)
        try {
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            )
            window.statusBarColor = Color.TRANSPARENT
        } catch (_: Throwable) {}

        setContentView(buildUi())
        val initial = intent?.getStringExtra(EXTRA_QUERY).orEmpty()
        if (initial.isNotEmpty()) {
            input.setText(initial)
            input.postDelayed({ hideIme() }, 80L)
        } else {
            render("")
            input.postDelayed({ showIme() }, 220L)
        }
    }

    override fun onDestroy() {
        try { pool.shutdownNow() } catch (_: Throwable) {}
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Float): Int = (v * dens + 0.5f).toInt()

    /**
     * 给普通 View 生成背景：
     * - 开启液态玻璃时使用 QyinGlassDrawable，并传入按窗口坐标实时重绘的页面背景（真正的 GlassLens 路径）；
     * - 关闭时使用普通实色圆角底，默认就是这一种。
     */
    private fun viewBg(view: View, radiusDp: Float, baseColor: Int): Drawable {
        if (!glassEnabled) return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * dens
            setColor(baseColor)
        }
        val d = QyinGlassDrawable(dens, radiusDp, baseColor)
        val rootView = window?.decorView ?: view
        d.setBackdrop(GlassLens.Backdrop { local ->
            val loc = IntArray(2)
            view.getLocationInWindow(loc)
            val rootLoc = IntArray(2)
            rootView.getLocationInWindow(rootLoc)
            val save = local.save()
            try {
                // local 坐标原点对应当前 View 在窗口里的位置；平移到窗口坐标后绘制整页背景
                local.translate(-loc[0].toFloat(), -loc[1].toFloat())
                val w = resources.displayMetrics.widthPixels
                val h = resources.displayMetrics.heightPixels
                scene.setBounds(0, 0, w, h)
                scene.draw(local)
            } finally {
                local.restoreToCount(save)
            }
        })
        return d
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = scene
            setPadding(dp(10f), dp(9f), dp(10f), dp(6f))
        }

        // 顶栏：返回圆钮 + 搜索胶囊
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = TextView(this).apply {
            text = "‹"
            contentDescription = "返回"
            textSize = 24f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            clipToOutline = false
            isClickable = true
            setOnClickListener { finish() }
        }
        back.background = viewBg(back, 20f, 0xE6161C26.toInt())
        top.addView(back, LinearLayout.LayoutParams(dp(40f), dp(40f)))

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipToOutline = false
            setPadding(dp(10f), 0, dp(5f), 0)
        }
        pill.background = viewBg(pill, 20f, 0xE6161C26.toInt())
        val icon = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            setColorFilter(0xD9FFFFFF.toInt())
        }
        pill.addView(icon, LinearLayout.LayoutParams(dp(16f), dp(16f)))

        input = EditText(this).apply {
            hint = "搜索设置项"
            textSize = 14.5f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0x8CFFFFFF.toInt())
            background = null
            setPadding(dp(7f), 0, dp(4f), 0)
            setSingleLine(true)
            maxLines = 1
            isVerticalScrollBarEnabled = false
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    actionId == EditorInfo.IME_ACTION_DONE ||
                    actionId == EditorInfo.IME_ACTION_GO
                ) {
                    val q = input.text.toString().trim()
                    hideIme()
                    if (q.isNotEmpty()) render(q)
                    true
                } else false
            }
        }
        pill.addView(input, LinearLayout.LayoutParams(0, -1, 1f))

        clearBtn = TextView(this).apply {
            text = "✕"
            contentDescription = "清空"
            textSize = 10f
            setTextColor(0xE6FFFFFF.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x26FFFFFF)
            }
            isClickable = true
            setOnClickListener {
                input.setText("")
                showIme()
            }
        }
        clearBtn.visibility = View.INVISIBLE
        pill.addView(clearBtn, LinearLayout.LayoutParams(dp(26f), dp(26f)))

        top.addView(pill, LinearLayout.LayoutParams(0, dp(42f), 1f).apply {
            leftMargin = dp(7f)
        })
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        summary = TextView(this).apply {
            textSize = 11.5f
            setTextColor(0x99FFFFFF.toInt())
            setPadding(dp(4f), dp(8f), dp(4f), dp(4f))
        }
        root.addView(summary, LinearLayout.LayoutParams(-1, -2))

        results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(1f), 0, dp(6f))
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
            addView(results, ViewGroup.LayoutParams(-1, -2))
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearBtn.visibility = if (s.isNullOrBlank()) View.INVISIBLE else View.VISIBLE
                render(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        return root
    }

    private fun render(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            hits = emptyList()
            summary.text = "输入关键词搜索系统设置"
            showSuggestions()
            return
        }
        summary.text = "正在搜索“$q”…"
        pool.execute {
            val found = runCatching { SettingsIndex.search(this, q) }.getOrDefault(emptyList())
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (input.text.toString().trim() != q) return@post
                hits = found
                renderHits(q, found)
            }
        }
    }

    private fun showSuggestions() {
        results.removeAllViews()
        scroll.scrollTo(0, 0)
        val groups = listOf("悬浮窗", "WLAN", "蓝牙", "亮度", "电池", "声音").chunked(2)
        for (pair in groups) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (i in 0 until 2) {
                val label = pair.getOrNull(i)
                if (label == null) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                    continue
                }
                val chip = TextView(this).apply {
                    text = label
                    textSize = 13.5f
                    setTextColor(0xF2FFFFFF.toInt())
                    gravity = Gravity.CENTER
                    clipToOutline = false
                    isClickable = true
                    setOnClickListener {
                        input.setText(label)
                        input.setSelection(input.text.length)
                        hideIme()
                    }
                }
                chip.background = viewBg(chip, 17f, 0xCC1A2230.toInt())
                row.addView(chip, LinearLayout.LayoutParams(0, dp(38f), 1f).apply {
                    if (i == 0) rightMargin = dp(4f) else leftMargin = dp(4f)
                })
            }
            results.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7f) })
        }
    }

    private fun renderHits(q: String, found: List<SettingsIndex.Entry>) {
        results.removeAllViews()
        scroll.scrollTo(0, 0)
        if (found.isEmpty()) {
            summary.text = "没有找到与“$q”相关的设置"
            val empty = TextView(this).apply {
                text = "换个关键词试试\n例如：悬浮窗、蓝牙、显示、电池"
                textSize = 13f
                setTextColor(0x99FFFFFF.toInt())
                gravity = Gravity.CENTER
                setLineSpacing(dp(3f).toFloat(), 1f)
                setPadding(dp(14f), dp(36f), dp(14f), dp(20f))
            }
            results.addView(empty, LinearLayout.LayoutParams(-1, -2))
            return
        }
        summary.text = "找到 ${found.size} 个设置项" + if (found.size > 4) " · 上下滑动查看" else ""
        found.forEach { e ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(13f), dp(9f), dp(10f), dp(9f))
                clipToOutline = false
                isClickable = true
                setOnClickListener { openEntry(e) }
            }
            card.background = viewBg(card, 20f, 0xE0161C26.toInt())
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = e.title
                textSize = 14.5f
                setTextColor(0xFFFFFFFF.toInt())
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2))
            texts.addView(TextView(this).apply {
                text = "系统设置"
                textSize = 10.5f
                setTextColor(0x80FFFFFF.toInt())
                maxLines = 1
            }, LinearLayout.LayoutParams(-1, -2))
            card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(TextView(this).apply {
                text = "›"
                textSize = 20f
                setTextColor(0x8CFFFFFF.toInt())
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(20f), -2).apply { leftMargin = dp(5f) })
            results.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7f) })
        }
    }

    private fun openEntry(e: SettingsIndex.Entry) {
        try {
            hideIme()
            startActivity(e.toIntent())
            finish()
        } catch (_: Throwable) {
            hideIme()
        }
    }

    private fun showIme() {
        input.requestFocus()
        input.postDelayed({
            try {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            } catch (_: Throwable) {}
        }, 80L)
    }

    private fun hideIme() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val token = window.decorView.windowToken ?: input.windowToken
            if (token != null) imm?.hideSoftInputFromWindow(token, 0)
        } catch (_: Throwable) {}
    }

    companion object {
        const val EXTRA_QUERY = "query"
    }
}

/**
 * 搜索结果页的整页背景（渐变 + 两枚柔光色团）。
 * 它既作为根 View 背景，也作为所有青音玻璃控件 backdrop 的真实取样源；
 * 滚动/重绘时玻璃折射的就是这层真实页面背景，而不是固定假底。
 */
private class SearchSceneDrawable(private val density: Float) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat().coerceAtLeast(1f)
        val h = bounds.height().toFloat().coerceAtLeast(1f)
        fill.shader = LinearGradient(
            0f, 0f, w * 0.35f, h,
            intArrayOf(0xFF1C2E4A.toInt(), 0xFF101A2A.toInt(), 0xFF080B12.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fill)
        glow.shader = RadialGradient(
            w * 0.18f, h * 0.16f, w * 0.62f,
            intArrayOf(0x553B82F6, 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.18f, h * 0.16f, w * 0.62f, glow)
        glow.shader = RadialGradient(
            w * 0.92f, h * 0.80f, w * 0.58f,
            intArrayOf(0x33C05CFF.toInt(), 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.92f, h * 0.80f, w * 0.58f, glow)
        fill.shader = null
        glow.shader = null
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}