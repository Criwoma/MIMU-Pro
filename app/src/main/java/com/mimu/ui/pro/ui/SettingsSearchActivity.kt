package com.mimu.ui.pro.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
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
import com.mimu.ui.pro.hook.QyinGlassDrawable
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dens = resources.displayMetrics.density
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

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF182233.toInt(), 0xFF0A0E15.toInt())
            )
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
            background = QyinGlassDrawable(dens, 20f, 0xE6161C26.toInt())
            clipToOutline = false
            isClickable = true
            setOnClickListener { finish() }
        }
        top.addView(back, LinearLayout.LayoutParams(dp(40f), dp(40f)))

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = QyinGlassDrawable(dens, 20f, 0xE6161C26.toInt())
            clipToOutline = false
            setPadding(dp(10f), 0, dp(5f), 0)
        }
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
                    background = QyinGlassDrawable(dens, 17f, 0xCC1A2230.toInt())
                    clipToOutline = false
                    isClickable = true
                    setOnClickListener {
                        input.setText(label)
                        input.setSelection(input.text.length)
                        hideIme()
                    }
                }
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
                background = QyinGlassDrawable(dens, 20f, 0xE0161C26.toInt())
                clipToOutline = false
                isClickable = true
                setOnClickListener { openEntry(e) }
            }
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