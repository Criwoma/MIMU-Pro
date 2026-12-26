package com.mimu.ui.pro.hook

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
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
 * ★ 开关：persist.mimupro.perm_sheet，默认 0（功能已隐藏，不再安装）。
 *
 * ★ 2026-12-20 与当前系统原生权限窗口的差异（保留代码，仅作记录）：
 *   · 旧 Hook 窗口：在 com.android.packageinstaller / permissioncontroller 进程中拦截
 *     GrantPermissionsActivity，按「允许 / 拒绝」文字找到原按钮后，在 android.R.id.content
 *     最上层盖整屏黑底 Canvas（PermSheetView），只有「允许」「拒绝」两个按钮，
 *     点击再转发给原控件；不显示系统原生的应用信息、权限分组说明及「仅在使用中允许 /
 *     始终允许」等分项授权选项，系统页面结构或文案变化时还会匹配失败而跳过。
 *   · 当前系统权限窗口：系统原生 PermissionController 窗口，保留完整权限选项与系统样式，
 *     不再需要这层自绘覆盖，因此把入口隐藏并停止安装 Hook，代码原样保留。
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
        ((m.invoke(null, P_ON, "0") as? String) ?: "0") == "1"
    } catch (_: Throwable) {
        false
    }

    /**
     * 3.1.2 重做（用户反馈旧版「很垃圾、是反面例子」）：
     * 改用和 MIMU Pro 手表端同一套的极简深色系统风 ——
     *   · 纯黑底、无渐变 / 光晕 / 盾牌插画
     *   · 顶部一个 46dp 深灰圆角方块 + 细线锁图标
     *   · 居中标题 + 一张 16dp 圆角深灰信息卡
     *   · 底部两枚等高官方胶囊按钮：主操作「允许」#0A84FF，次操作「拒绝」#1C1C1E
     *   · 底部一行 10.5sp 灰字提示
     * 动画与全局统一：入场 220ms 强 ease-out（淡入 + 8dp 上浮）、按压缩放 120ms，
     * 全部用 uptimeMillis 逐帧驱动，不依赖 ValueAnimator / 系统动画倍率。
     * 仍只用 Canvas 自绘、点击转发给系统原按钮，不改变系统授权流程。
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
        private fun sp(v: Float) = v * sd

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFF000000.toInt()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
        }
        private val iconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = 0xFFF2F2F7.toInt()
        }

        private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = sp(18f)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        private val msgPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE5E5EA.toInt()
            textSize = sp(13f)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        private val allowInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = sp(15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        private val denyInk = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2F2F7.toInt()
            textSize = sp(15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        private val footPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8E8E93.toInt()
            textSize = sp(10.5f)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }

        private val allowRect = RectF()
        private val denyRect = RectF()
        private val cardRect = RectF()
        private val iconRect = RectF()
        private var msgLayout: StaticLayout? = null
        private var titleY = 0f
        private var footY = 0f
        private var pressed = 0 // 0 none, 1 allow, 2 deny
        private var btnScale = 1f

        // 手动帧时钟（与灵动岛同一套做法）
        private var appearStartMs = 0L
        private var appear = 0f
        private var pressAnim = false
        private var pressFrom = 1f
        private var pressTo = 1f
        private var pressStartMs = 0L

        init {
            isClickable = true
            isFocusable = false
        }

        private fun easeOutCubic(t: Float): Float {
            val u = 1f - t
            return 1f - u * u * u
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val padH = dp(20f)
            val iconSize = dp(46f)
            val iconTop = (h * 0.075f).coerceAtLeast(dp(24f))
            iconRect.set((w - iconSize) / 2f, iconTop, (w + iconSize) / 2f, iconTop + iconSize)
            titleY = iconRect.bottom + dp(30f)

            val bottomPad = dp(18f)
            footY = h - bottomPad
            val btnH = dp(46f)
            val gap = dp(10f)
            val denyBottom = footY - dp(14f) - dp(14f)
            denyRect.set(padH, denyBottom - btnH, w - padH, denyBottom)
            val allowBottom = denyRect.top - gap
            allowRect.set(padH, allowBottom - btnH, w - padH, allowBottom)

            val cardTop = titleY + dp(12f)
            val cardBottom = (allowRect.top - dp(14f)).coerceAtLeast(cardTop + dp(48f))
            cardRect.set(padH, cardTop, w - padH, cardBottom)

            val cardPad = dp(14f)
            val msgW = (cardRect.width() - cardPad * 2f).toInt().coerceAtLeast(40)
            val cardInnerH = cardRect.height() - dp(20f)
            var tp = TextPaint(msgPaint)
            var lay = buildLayout(tp, msgW, dp(4f))
            // 小屏 / 超长文案兜底：缩一档字体重排，尽量完整放下
            if (lay.height > cardInnerH && cardInnerH > dp(28f)) {
                tp = TextPaint(msgPaint).apply { textSize = sp(11.5f) }
                lay = buildLayout(tp, msgW, dp(3f))
            }
            msgLayout = lay
        }

        private fun buildLayout(tp: TextPaint, width: Int, spacing: Float): StaticLayout =
            StaticLayout.Builder
                .obtain(message, 0, message.length, tp, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(spacing, 1f)
                .setIncludePad(false)
                .setMaxLines(9)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()

        override fun onDraw(canvas: Canvas) {
            val now = SystemClock.uptimeMillis()
            if (appearStartMs == 0L) appearStartMs = now
            val at = ((now - appearStartMs).toFloat() / 220f).coerceIn(0f, 1f)
            appear = easeOutCubic(at)
            advancePress(now)
            val w = width.toFloat()
            val h = height.toFloat()
            val a = appear.coerceIn(0f, 1f)

            val layer = if (a < 0.999f) canvas.saveLayerAlpha(null, (255 * a).toInt().coerceIn(0, 255)) else -1
            canvas.save()
            canvas.translate(0f, dp(8f) * (1f - a))

            canvas.drawRect(0f, 0f, w, h, bgPaint)

            // 顶部图标：深灰圆角方块 + 细线锁
            fill.color = 0xFF1C1C1E.toInt()
            canvas.drawRoundRect(iconRect, dp(14f), dp(14f), fill)
            stroke.color = 0x1FFFFFFF
            stroke.strokeWidth = dp(0.8f)
            canvas.drawRoundRect(iconRect, dp(14f), dp(14f), stroke)
            drawLock(canvas, iconRect.centerX(), iconRect.centerY())

            canvas.drawText("权限请求", w / 2f, titleY, titlePaint)

            // 信息卡：深灰圆角卡片 + 极细描边
            val cardRad = dp(16f)
            fill.color = 0xFF141416.toInt()
            canvas.drawRoundRect(cardRect, cardRad, cardRad, fill)
            stroke.color = 0x1FFFFFFF
            stroke.strokeWidth = dp(0.8f)
            canvas.drawRoundRect(cardRect, cardRad, cardRad, stroke)
            val ml = msgLayout
            if (ml != null) {
                val ty = cardRect.top + ((cardRect.height() - ml.height) / 2f).coerceAtLeast(dp(8f))
                canvas.save()
                canvas.translate(cardRect.left + dp(14f), ty)
                ml.draw(canvas)
                canvas.restore()
            }

            drawButton(canvas, allowRect, "允许", primary = true, down = pressed == 1,
                scale = if (pressed == 1) btnScale else 1f, ink = allowInk)
            drawButton(canvas, denyRect, "拒绝", primary = false, down = pressed == 2,
                scale = if (pressed == 2) btnScale else 1f, ink = denyInk)
            canvas.drawText("按返回键等同于拒绝", w / 2f, footY, footPaint)

            canvas.restore()
            if (layer >= 0) canvas.restoreToCount(layer)

            if (at < 1f || pressAnim) postInvalidateOnAnimation()
        }

        /** 极简锁图标：上面半圆弧锁梁 + 下面 11dp 圆角锁体。 */
        private fun drawLock(c: Canvas, cx: Float, cy: Float) {
            val bodyW = dp(15f)
            val bodyH = dp(11.5f)
            val bodyTop = cy - dp(1f)
            iconStroke.strokeWidth = dp(2.2f)
            c.drawArc(
                cx - dp(4.6f), cy - dp(9.5f), cx + dp(4.6f), cy + dp(0.5f),
                180f, 180f, false, iconStroke
            )
            fill.color = 0xFFF2F2F7.toInt()
            // 锁梁顶部一点点与锁体相连
            c.drawRect(cx - dp(1.1f), cy - dp(4.5f), cx + dp(1.1f), cy - dp(1f), fill)
            c.drawRoundRect(
                RectF(cx - bodyW / 2f, bodyTop, cx + bodyW / 2f, bodyTop + bodyH),
                dp(3.2f), dp(3.2f), fill
            )
            // 钥匙孔
            fill.color = 0xFF141416.toInt()
            c.drawCircle(cx, bodyTop + dp(4.8f), dp(1.5f), fill)
            c.drawRect(cx - dp(0.7f), bodyTop + dp(5f), cx + dp(0.7f), bodyTop + dp(8.4f), fill)
        }

        private fun drawButton(
            c: Canvas,
            r: RectF,
            text: String,
            primary: Boolean,
            down: Boolean,
            scale: Float,
            ink: TextPaint
        ) {
            c.save()
            if (scale != 1f) c.scale(scale, scale, r.centerX(), r.centerY())
            val rad = dp(14f)
            fill.color = when {
                primary && down -> 0xFF0A74E0.toInt()
                primary -> 0xFF0A84FF.toInt()
                down -> 0xFF2C2C2E.toInt()
                else -> 0xFF1C1C1E.toInt()
            }
            c.drawRoundRect(r, rad, rad, fill)
            if (!primary) {
                stroke.color = 0x14FFFFFF
                stroke.strokeWidth = dp(0.8f)
                c.drawRoundRect(r, rad, rad, stroke)
            }
            val fm = ink.fontMetrics
            val base = r.centerY() - (fm.ascent + fm.descent) / 2f
            c.drawText(text, r.centerX(), base, ink)
            c.restore()
        }

        private fun advancePress(now: Long) {
            if (!pressAnim) return
            if (pressStartMs == 0L) pressStartMs = now
            val raw = ((now - pressStartMs).toFloat() / 120f).coerceIn(0f, 1f)
            btnScale = pressFrom + (pressTo - pressFrom) * easeOutCubic(raw)
            if (raw >= 1f) {
                pressAnim = false
                btnScale = pressTo
            }
        }

        private fun animateBtnScale(target: Float) {
            pressFrom = btnScale
            pressTo = target
            pressStartMs = 0L
            pressAnim = true
            postInvalidateOnAnimation()
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressed = when {
                        allowRect.contains(ev.x, ev.y) -> 1
                        denyRect.contains(ev.x, ev.y) -> 2
                        else -> 0
                    }
                    if (pressed != 0) animateBtnScale(0.97f)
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
                        animateBtnScale(if (now != 0) 0.97f else 1f)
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
                    animateBtnScale(1f)
                    invalidate()
                    if (hit != 0 && hit == was) {
                        performClick()
                        if (hit == 1) onAllow() else onDeny()
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressed = 0
                    animateBtnScale(1f)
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