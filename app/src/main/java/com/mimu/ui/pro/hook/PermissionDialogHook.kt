package com.mimu.ui.pro.hook

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook

/**
 * PermissionDialogHook —— Hook 系统权限确认页，换成自己的全屏自绘界面。
 *
 * ★ 为什么回到 Hook 方案：
 *   1) 无障碍服务要用户手动去系统设置勾选，还被「无障碍保活」/电池优化各种杀；
 *   2) 这台 ROM 的权限页一个 resource-id 都没有，所以旧版按 id 找按钮的写法失效了。
 *   现在改为：在 com.android.packageinstaller 进程里 hook Activity.onResume，
 *   遍历视图树**按文字**找到系统原本的「允许 / 拒绝」控件，再往 android.R.id.content
 *   最上面盖一层自己 Canvas 画的全屏界面；点按钮时把点击转发给原控件，
 *   授权状态、回调、收尾仍然完全由系统自己处理。
 *
 * ★ 三条底线：
 *   ① 找不到「允许」「拒绝」任何一个 → 什么都不做，保持系统原样；
 *   ② 点击转发失败也先撤掉自绘层 → 用户不会被困在点不动的界面上；
 *   ③ 不抢返回键：自绘层只是普通子 View，返回键仍交给 Activity（等同于拒绝）。
 *
 * ★ 开关：persist.mimupro.perm_sheet，默认 1（开），置 0 即恢复系统原窗口。
 */
object PermissionDialogHook {

    private const val P_ON = "persist.mimupro.perm_sheet"
    private const val TAG = "MIMUPro/PermSheet"
    private const val MARK = "mimu_perm_sheet_drawn"

    private val ACT_SUFFIX = "permission.ui.GrantPermissionsActivity"

    private val ALLOW_WORDS = listOf("允许", "ALLOW", "Allow", "允许一次", "仅在使用中允许")
    private val DENY_WORDS = listOf("拒绝", "DENY", "Deny", "不允许", "拒绝一次")
    private val BUTTON_WORDS = (ALLOW_WORDS + DENY_WORDS).toSet()

    fun installAll() {
        if (!enabled()) return
        try {
            val cls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(cls, "onResume", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (!act.javaClass.name.endsWith(ACT_SUFFIX)) return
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
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.findViewWithTag<View>(MARK) != null) return
        val root = act.window?.decorView ?: return

        val views = ArrayList<View>(48)
        collect(root, views, 0)

        val texts = ArrayList<TextView>()
        for (v in views) if (v is TextView) {
            val s = v.text?.toString()?.trim().orEmpty()
            if (s.isNotEmpty()) texts.add(v)
        }
        val allow = findButton(texts, views, ALLOW_WORDS, "allow_button")
        val deny = findButton(texts, views, DENY_WORDS, "deny_button")
        if (allow == null || deny == null) {
            Hook.log("$TAG skip: buttons missing allow=${allow != null} deny=${deny != null}")
            return
        }
        val msgView = texts
            .filter { it !== allow && it !== deny }
            .filter { t ->
                val s = t.text?.toString()?.trim().orEmpty()
                s.length >= 6 && s !in BUTTON_WORDS
            }
            .maxByOrNull { it.text?.length ?: 0 }
        val message = msgView?.text?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "这个应用需要你确认一项权限。允许之后它才能使用对应功能。"

        val sheet = PermSheetView(
            act, message,
            onAllow = { closeThenClick(content, sheetRef, allow) },
            onDeny = { closeThenClick(content, sheetRef, deny) }
        )
        sheetRef = sheet
        content.addView(sheet, FrameLayout.LayoutParams(-1, -1))
        sheet.tag = MARK
        Hook.log("$TAG decorated: ${message.take(12)}…")
    }

    private var sheetRef: View? = null

    private fun closeThenClick(content: ViewGroup, sheet: View?, orig: View) {
        try {
            if (sheet != null && sheet.parent === content) content.removeView(sheet)
        } catch (_: Throwable) {
        }
        try {
            var v: View? = orig
            var depth = 0
            while (v != null && depth < 5) {
                if (v.isEnabled && v.performClick()) return
                v = v.parent as? View
                depth++
            }
            orig.callOnClick()
        } catch (_: Throwable) {
        }
    }

    private fun collect(v: View, out: MutableList<View>, depth: Int) {
        if (depth > 24) return
        out.add(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = runCatching { v.getChildAt(i) }.getOrNull() ?: continue
                collect(c, out, depth + 1)
            }
        }
    }

    /** 按资源 id（若 ROM 保留）或按钮文字找原控件；找不到返回 null。 */
    private fun findButton(
        texts: List<TextView>,
        all: List<View>,
        words: List<String>,
        idName: String
    ): View? {
        // 1) 资源 id（标准 AOSP 布局有）
        for (v in all) {
            if (v.id == View.NO_ID) continue
            val n = runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull() ?: continue
            if (n.contains(idName, true)) return v
        }
        // 2) 按文字（这台 ROM 没有 resource-id，只能靠文字）
        for (w in words) {
            for (t in texts) {
                if (t.text?.toString()?.trim() == w) return t
            }
        }
        for (w in words) {
            for (t in texts) {
                val s = t.text?.toString()?.trim().orEmpty()
                if (s.contains(w, ignoreCase = true) && s.length <= 10) return t
            }
        }
        return null
    }

    private fun enabled(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        ((m.invoke(null, P_ON, "1") as? String) ?: "1") == "1"
    } catch (_: Throwable) {
        true
    }

    /**
     * 全屏权限页：纯 Canvas 自绘。
     * 上方小标题 + 系统原文权限说明；底部整宽蓝色「允许」、暗红「拒绝」；最底一行返回键提示。
     * 不用任何系统按钮控件 —— 观感完全由这里决定，点击后再把事件转给系统原按钮。
     */
    private class PermSheetView(
        ctx: Context,
        private val message: String,
        private val onAllow: () -> Unit,
        private val onDeny: () -> Unit
    ) : View(ctx) {

        private val d = ctx.resources.displayMetrics.density
        private val sd = ctx.resources.displayMetrics.scaledDensity
        private fun dp(v: Float) = v * d

        private val bgColor = 0xFF0B0B0D.toInt()
        private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8A8A93.toInt()
            textSize = 11f * sd
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        private val msgPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 17f * sd
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        private val allowInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 15f * sd
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        private val denyInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF6B60.toInt()
            textSize = 15f * sd
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        private val footPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8A8A93.toInt()
            textSize = 11f * sd
            textAlign = Paint.Align.CENTER
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private val allowRect = RectF()
        private val denyRect = RectF()
        private var msgLayout: StaticLayout? = null
        private var labelY = 0f
        private var msgTop = 0f
        private var footY = 0f
        private var pressed = 0 // 0 none, 1 allow, 2 deny

        init {
            isClickable = true
            isFocusable = false
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val padH = dp(24f)
            labelY = dp(36f) + labelPaint.textSize
            msgTop = dp(62f)
            val msgW = (w - padH * 2f).toInt().coerceAtLeast(40)
            msgLayout = StaticLayout.Builder
                .obtain(message, 0, message.length, msgPaint, msgW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(dp(6f), 1f)
                .setIncludePad(false)
                .build()
            val bottomPad = dp(30f)
            footY = h - bottomPad
            val btnH = dp(48f)
            val gap = dp(12f)
            val footTopGap = dp(14f)
            val denyBottom = footY - dp(16f) - footTopGap
            denyRect.set(padH, denyBottom - btnH, w - padH, denyBottom)
            val allowBottom = denyRect.top - gap
            allowRect.set(padH, allowBottom - btnH, w - padH, allowBottom)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(bgColor)
            val padH = dp(24f)
            canvas.drawText("权限请求", padH, labelY, labelPaint)
            val ml = msgLayout
            if (ml != null) {
                canvas.save()
                canvas.translate(padH, msgTop)
                ml.draw(canvas)
                canvas.restore()
            }
            drawCapsule(canvas, allowRect, 0xFF0A84FF.toInt(), 0xFF0A6FD8.toInt(), pressed == 1, "允许", allowInk)
            drawCapsule(canvas, denyRect, 0x2EFF453A, 0x4DFF453A, pressed == 2, "拒绝", denyInk)
            canvas.drawText("按返回键等同于拒绝", width / 2f, footY, footPaint)
        }

        private fun drawCapsule(c: Canvas, r: RectF, bg: Int, bgDown: Int, down: Boolean, label: String, ink: TextPaint) {
            fill.color = if (down) bgDown else bg
            val rad = r.height() / 2f
            c.drawRoundRect(r, rad, rad, fill)
            val fm = ink.fontMetrics
            val baseline = r.centerY() - (fm.ascent + fm.descent) / 2f
            c.drawText(label, r.centerX(), baseline, ink)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = when {
                        allowRect.contains(ev.x, ev.y) -> 1
                        denyRect.contains(ev.x, ev.y) -> 2
                        else -> 0
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val now = when {
                        allowRect.contains(ev.x, ev.y) -> 1
                        denyRect.contains(ev.x, ev.y) -> 2
                        else -> 0
                    }
                    if (now != pressed) {
                        pressed = now
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val hit = when {
                        allowRect.contains(ev.x, ev.y) -> 1
                        denyRect.contains(ev.x, ev.y) -> 2
                        else -> 0
                    }
                    val was = pressed
                    pressed = 0
                    invalidate()
                    if (hit != 0 && hit == was) {
                        performClick()
                        if (hit == 1) onAllow() else onDeny()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressed = 0
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}