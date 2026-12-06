package com.mimu.ui.pro.hook

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook

/**
 * PermissionDialogHook —— 把系统的权限询问窗换成「整宽胶囊按钮」的形态。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  换成什么样
 * ══════════════════════════════════════════════════════════════════════
 *    · 纯黑底 + 26dp 圆角的卡片，四周留 12dp（贴边会压到这块屏的弧面）；
 *    · 白色说明文字，文案沿用系统给出的那一句，不改写；
 *    · 「允许」在上、深蓝胶囊，「拒绝」在下、深红胶囊，两个都撑满宽度。
 *      上下叠而不是左右排：这块屏横着放两个按钮，每个只剩三十多 dp 宽，
 *      指尖按下去必定误触 —— 系统原版正是这样。
 *
 * ★ 为什么不重建授权逻辑、只换外观：
 *   授权由系统完成（写权限状态、回调请求方），这部分一行都不能碰。
 *   这里的做法是**隐藏原视图 + 画一层新的**，新按钮点击时调用原按钮的
 *   performClick()，逻辑、结果、回调全部走原路，换掉的只有观感。
 *
 * ★ 为什么挂 onResume：权限页的内容是异步填进去的，onCreate 时
 *   findViewById 还拿不到按钮；onResume 时视图树已经就绪。
 *
 * ★ 生效范围：所有应用的权限窗都跑在 com.android.packageinstaller 这一个进程里，
 *   所以只要该进程在模块作用域内，所有应用就都生效。
 *   开关属性 persist.mimupro.perm_sheet（默认 1 = 开），置 0 即回到系统原样。
 */
object PermissionDialogHook {

    private const val P_ON = "persist.mimupro.perm_sheet"
    private const val TAG = "MIMUPro/PermSheet"

    /** 权限询问页（包名与类名取自真机焦点窗口的 dumpsys 输出）。 */
    private const val PKG = "com.android.packageinstaller"
    private const val ACT = "$PKG.permission.ui.GrantPermissionsActivity"

    private const val BG = 0xFF000000.toInt()
    private const val INK = 0xFFFFFFFF.toInt()
    /** 胶囊底色：主色压到 35% 叠在纯黑上，落在视觉稿那种"深蓝/深红胶囊"的区间。 */
    private const val ALLOW_BG = 0x5A0A84FF
    private const val ALLOW_BG_DOWN = 0x7A0A84FF
    private const val DENY_BG = 0x5AFF453A
    private const val DENY_BG_DOWN = 0x7AFF453A

    /** 标记"这一页已经换过"，避免 onResume 反复叠层。 */
    private const val MARK = "mimu_perm_sheet"

    fun installAll() {
        if (!enabled()) return
        try {
            val cls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(cls, "onResume", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (act.javaClass.name != ACT) return
                        if (!enabled()) return
                        decorate(act)
                    } catch (_: Throwable) {
                        // 换外观失败就保持系统原样 —— 绝不能因为美术问题挡住授权
                    }
                }
            })
            Hook.log("$TAG installed")
        } catch (t: Throwable) {
            Hook.log("$TAG install failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun decorate(act: Activity) {
        val res = act.resources
        val idAllow = res.getIdentifier("permission_allow_button", "id", PKG)
        val idDeny = res.getIdentifier("permission_deny_button", "id", PKG)
        if (idAllow == 0 || idDeny == 0) return
        val allow = act.findViewById<View>(idAllow) ?: return
        val deny = act.findViewById<View>(idDeny) ?: return

        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.getTag() == MARK) return

        val msg = act.findViewById<TextView>(
            res.getIdentifier("permission_message", "id", PKG)
        )?.text?.toString().orEmpty()

        val d = res.displayMetrics.density
        fun dp(v: Int) = (v * d + 0.5f).toInt()

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(BG)
                cornerRadius = dp(26).toFloat()
            }
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }

        card.addView(
            TextView(act).apply {
                text = msg
                setTextColor(INK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setLineSpacing(dp(4).toFloat(), 1f)
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        card.addView(
            capsule(act, d, "允许", ALLOW_BG, ALLOW_BG_DOWN, allow),
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(14) }
        )
        card.addView(
            capsule(act, d, "拒绝", DENY_BG, DENY_BG_DOWN, deny),
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) }
        )

        val overlay = FrameLayout(act).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        }
        content.addView(overlay, ViewGroup.LayoutParams(-1, -1))

        // ★ 原视图放到最后再藏：前面任何一步抛异常，用户看到的都是系统原窗，
        //   而不是一张空白页 —— 这是"只改外观"的 hook 必须守的底线。
        if (content.childCount > 1) content.getChildAt(0).visibility = View.INVISIBLE
        content.setTag(MARK)
        Hook.log("$TAG decorated: ${msg.take(10)}…")
    }

    /**
     * 一个整宽胶囊：圆角 21dp、白字居中，按下时底色加深。
     *
     * ★ 用 StateListDrawable 而不是 Ripple：系统按钮的 ripple 在纯黑底上
     *   会闪一片白光，而这里只有两种"深色胶囊"，按压加深一档更像物理按键。
     */
    private fun capsule(
        act: Activity,
        d: Float,
        label: String,
        bg: Int,
        bgDown: Int,
        original: View
    ) = TextView(act).apply {
        fun px(v: Int) = (v * d + 0.5f).toInt()
        text = label
        setTextColor(INK)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        background = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                GradientDrawable().apply { setColor(bgDown); cornerRadius = px(21).toFloat() }
            )
            addState(
                intArrayOf(),
                GradientDrawable().apply { setColor(bg); cornerRadius = px(21).toFloat() }
            )
        }
        isClickable = true
        isFocusable = true
        setOnClickListener {
            try {
                // 走原按钮：授权状态、回调与收尾都由系统自己处理
                original.performClick()
            } catch (_: Throwable) {
            }
        }
    }

    private fun enabled(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        ((m.invoke(null, P_ON, "1") as? String) ?: "1") == "1"
    } catch (_: Throwable) {
        true
    }
}
