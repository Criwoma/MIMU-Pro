package com.mimu.ui.pro.core.perm

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * PermOverlay —— 权限询问窗的全屏界面。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么是纯代码画的，没有布局文件
 * ══════════════════════════════════════════════════════════════════════
 *   只有两种元素（文字、胶囊）。写成 XML 反而要多带一份资源、多一次解析，
 *   而这里的尺寸全部按这块屏的物理比例算，本来就该跟着代码走。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  版式
 * ══════════════════════════════════════════════════════════════════════
 *   全屏纯黑（0xFF0B0B0D，比纯黑柔一点，圆角屏上不留硬边）。
 *   内容分三段：
 *     · 顶部小标签「权限请求」—— 告诉用户这是什么，不抢视线；
 *     · 中间权限说明，系统给什么就显示什么，一个字都不改写；
 *     · 底部两个整宽胶囊：允许在上（蓝），拒绝在下（深红）。
 *   上下叠而不是左右排：这块屏只有 368 宽，横着放两个按钮每个只剩三十多 dp，
 *   指尖按下去必定误触 —— 系统的原版正是这样。
 *
 *   四周留白按弧面屏算：左右 24dp、上 36dp、下 30dp，
 *   这几项定死，任何一项改动都会让文字进到圆角切掉的区域里。
 */
object PermOverlay {

    private const val BG = 0xFF0B0B0D.toInt()
    private const val INK = 0xFFFFFFFF.toInt()
    private const val INK_DIM = 0xFF8A8A93.toInt()

    private const val ALLOW_BG = 0xFF0A84FF.toInt()
    private const val ALLOW_BG_DOWN = 0xFF0A6FD8.toInt()
    private const val DENY_BG = 0x2EFF453A
    private const val DENY_BG_DOWN = 0x4DFF453A
    private const val DENY_INK = 0xFFFF6B60.toInt()

    fun create(
        ctx: Context,
        message: String,
        onAllow: () -> Unit,
        onDeny: () -> Unit,
        onDismiss: () -> Unit
    ): View {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d + 0.5f).toInt()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(24), dp(36), dp(24), dp(30))
            // 全屏期间不接受"点击空白处关闭"：权限必须明确选一个，误触关掉等于没回答。
            isClickable = true
        }

        root.addView(
            text(ctx, "权限请求", 11f, INK_DIM, bold = true),
            LinearLayout.LayoutParams(-1, -2)
        )

        root.addView(
            text(ctx, message, 17f, INK, bold = false).apply {
                setLineSpacing(dp(6).toFloat(), 1f)
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        )

        // 弹性空间：把两个按钮压到底部，中间留白随屏幕高度变化。
        root.addView(View(ctx), LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(
            capsule(ctx, "允许", INK, ALLOW_BG, ALLOW_BG_DOWN) { onAllow() },
            LinearLayout.LayoutParams(-1, dp(48))
        )
        root.addView(
            capsule(ctx, "拒绝", DENY_INK, DENY_BG, DENY_BG_DOWN) { onDeny() },
            LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) }
        )
        root.addView(
            text(ctx, "按返回键等同于拒绝", 11f, INK_DIM, bold = false).apply {
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        )

        // 淡入：从系统窗切到这一层时不要"啪"地跳一下。
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(140L).start()

        // onDismiss 目前只作为兜底入口保留：系统窗被别的方式关掉时，
        // 覆盖层由服务侧的 dismiss 撤掉，这里不重复做。
        @Suppress("UNUSED_EXPRESSION") onDismiss

        return root
    }

    private fun text(ctx: Context, s: String, sp: Float, color: Int, bold: Boolean) =
        TextView(ctx).apply {
            text = s
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun capsule(
        ctx: Context,
        label: String,
        ink: Int,
        bg: Int,
        bgDown: Int,
        onClick: () -> Unit
    ) = TextView(ctx).apply {
        val d = resources.displayMetrics.density
        val r = (24 * d + 0.5f)
        text = label
        setTextColor(ink)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        background = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                GradientDrawable().apply { setColor(bgDown); cornerRadius = r }
            )
            addState(
                intArrayOf(),
                GradientDrawable().apply { setColor(bg); cornerRadius = r }
            )
        }
        isClickable = true
        setOnClickListener { onClick() }
    }
}
