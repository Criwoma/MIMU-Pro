package com.mimu.ui.pro.hook

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.widget.Button
import android.widget.TextView
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook

/**
 * SystemUiBeautify —— 给系统自带的「提示框」换一身皮（HyperOS / iOS 那种圆角卡片）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么改的是 AlertController，而不是 Dialog / Toast
 * ══════════════════════════════════════════════════════════════════════
 *  · 安卓里所有「默认提示框」（确定/取消、权限询问、USB 调试提示、卸载确认…）
 *    最终都由 `com.android.internal.app.AlertController` 装配。
 *    改它的窗口背景 + 标题/按钮配色，等于一次改掉全部这类弹窗。
 *  · Toast 不能在这里改：8.1 的 Toast 是**每个 App 自己**用 WindowManager 画的
 *    （不是 SystemUI 统一绘制），只有把模块注入到所有 App 才改得到 ——
 *    那会把崩溃风险摊到每个应用上，不做。
 *  · 只在已经注入的进程里生效（system_server / SystemUI / 设置 / 电话 / 桌面）。
 *    第三方 App 的弹窗**不会**变 —— 这是刻意的取舍，见上一行。
 *
 *  ★ 风格与整体一致：圆角 26dp、纯白底、标题 #111111、按钮用主题主色。
 *    动画交给系统自己的 dialog_enter/exit（我们已经用 RRO 换成 iOS 观感）。
 *
 *  ★ 全部字段用反射按名字取，取不到就跳过 —— 不同 ROM 的 AlertController
 *    字段名有差异，抛异常的代价是「弹窗打不开」，所以每一步都 try/catch。
 */
object SystemUiBeautifyHook {

    private const val TAG = "MIMUPro/Beautify"

    /** 只在「系统自己的界面」里改，第三个 App 的弹窗不动。 */
    private val TARGETS = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.hsc.launcher3",
        "com.hsc.launchers",
        "com.mimu.ui.pro"
    )

    fun installAll() {
        try {
            val cls = Hook.findClass("com.android.internal.app.AlertController", null)
            Hook.hookAllMethods(cls, "installContent", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        restyle(param.thisObject ?: return)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG: AlertController.installContent hooked")
        } catch (t: Throwable) {
            Hook.log("$TAG: hook 失败 ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** 取私有字段（找不到返回 null，不抛）。 */
    private fun field(obj: Any, name: String): Any? = try {
        val f = obj.javaClass.getDeclaredField(name)
        f.isAccessible = true
        f.get(obj)
    } catch (_: Throwable) {
        null
    }

    private fun restyle(controller: Any) {
        val dialog = field(controller, "mDialog") as? Dialog ?: return
        val ctx: Context = dialog.context ?: return
        if (ctx.packageName !in TARGETS) return
        val win = dialog.window ?: return

        val density = ctx.resources.displayMetrics.density
        val radius = 26f * density

        // ① 窗口背景：圆角白底（原来是一张 9-patch，四角是方的）
        try {
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(Color.WHITE)
            }
            win.setBackgroundDrawable(bg)
        } catch (_: Throwable) {
        }

        // ② 标题：颜色压深、字重加粗（默认是灰黑色 Medium，在纯白底上偏淡）
        try {
            (field(controller, "mTitleView") as? TextView)?.let { tv ->
                tv.setTextColor(Color.parseColor("#111111"))
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            }
        } catch (_: Throwable) {
        }

        // ③ 按钮：用主色，去掉全大写（中文不受影响，但英文按钮会好看些）
        for (n in arrayOf("mButtonPositive", "mButtonNegative", "mButtonNeutral")) {
            try {
                (field(controller, n) as? Button)?.let { b ->
                    b.setTextColor(Color.parseColor("#3482FF"))
                    b.isAllCaps = false
                }
            } catch (_: Throwable) {
            }
        }
    }
}
