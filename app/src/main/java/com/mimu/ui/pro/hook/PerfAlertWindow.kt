package com.mimu.ui.pro.hook

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.mimu.ui.pro.hook.xp.Hook

/**
 * PerfAlertWindow —— 激进模式安全提醒的全屏兜底窗口（2027-01-01）。
 *
 * 当「灵动岛」总开关关闭时，设备可能即将故障的警告不能再依赖灵动岛弹出，
 * 这里由 SystemUI 进程直接挂一张全屏遮罩：深色背景 + 居中警告卡片 +
 * 「立即关闭激进模式 / 知道了」两个按钮，覆盖整个屏幕并拦截触摸。
 * 不依赖 App 进程，也不依赖任何 Activity；灵动岛打开时不会创建此窗口。
 */
object PerfAlertWindow {

    private const val TYPE_SYSTEM_ERROR = 2010
    private const val TYPE_OVERLAY = 2038
    private const val TYPE_SYSTEM_ALERT = 2003

    private var wm: WindowManager? = null
    private var view: AlertView? = null

    fun show(a: android.app.Application, alert: IslandUi.Alert) {
        try {
            val existing = view
            if (existing != null) {
                existing.bind(alert)
                existing.invalidate()
                return
            }
            val manager = a.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
            val v = AlertView(a)
            v.bind(alert)
            for (t in intArrayOf(TYPE_SYSTEM_ERROR, TYPE_OVERLAY, TYPE_SYSTEM_ALERT)) {
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    t,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                        WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    title = "MIMUPro-PerfAlert"
                }
                try {
                    manager.addView(v, lp)
                    wm = manager
                    view = v
                    Hook.log("MIMUPro/PerfAlert: 全屏安全提醒已显示 (type=$t)")
                    return
                } catch (_: Throwable) {
                }
            }
            Hook.log("MIMUPro/PerfAlert: 全屏安全提醒窗口全部类型添加失败")
        } catch (t: Throwable) {
            Hook.log("MIMUPro/PerfAlert: show failed ${t.message}")
        }
    }

    fun hide() {
        val v = view ?: return
        view = null
        try {
            wm?.removeViewImmediate(v)
        } catch (_: Throwable) {
            try {
                wm?.removeView(v)
            } catch (_: Throwable) {
            }
        }
    }

    private class AlertView(c: Context) : FrameLayout(c) {
        init {
            setWillNotDraw(false)
        }
        private val d = resources.displayMetrics.density
        private val sp = resources.displayMetrics.scaledDensity
        private var alert: IslandUi.Alert? = null

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(245, 8, 10, 14) }
        private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 31, 39) }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 69, 58)
            style = Paint.Style.STROKE
        }
        private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(38, 255, 69, 58) }
        private val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(214, 45, 38) }
        private val grayBtnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(49, 54, 64) }
        private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
        }
        private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(190, 196, 208)
        }
        private val accentText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 110, 100)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        private val btnText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        private val card = RectF()
        private val closeBtn = RectF()
        private val okBtn = RectF()

        fun bind(a: IslandUi.Alert) {
            alert = a
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            // 全屏警告期间拦截返回键，必须先点「知道了」或「立即关闭激进模式」
            if (event.keyCode == KeyEvent.KEYCODE_BACK) return true
            return super.dispatchKeyEvent(event)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) return true
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val a = alert ?: return true
                when {
                    closeBtn.contains(event.x, event.y) -> {
                        PerfAlertWindow.hide()
                        try {
                            a.onCloseAggressive()
                        } catch (_: Throwable) {
                        }
                    }
                    okBtn.contains(event.x, event.y) -> {
                        PerfAlertWindow.hide()
                        try {
                            a.onDismiss()
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val a = alert ?: return
            canvas.drawRect(0f, 0f, w, h, bgPaint)

            val m = 12f * d
            val cardTop = h * 0.075f
            val cardBottom = h - 12f * d
            card.set(m, cardTop, w - m, cardBottom)
            val cr = 22f * d
            canvas.drawRoundRect(card, cr, cr, cardPaint)
            borderPaint.strokeWidth = 1.2f * d
            canvas.drawRoundRect(card, cr, cr, borderPaint)

            val pad = 14f * d
            val left = card.left + pad
            val right = card.right - pad
            var y = card.top + pad

            // 顶部红色胶囊徽标
            val badgeText = "安全警告"
            accentText.textSize = 11f * sp
            val badgeW = accentText.measureText(badgeText) + 20f * d
            val badgeH = 22f * d
            val badgeRect = RectF(left, y, left + badgeW, y + badgeH)
            canvas.drawRoundRect(badgeRect, 11f * d, 11f * d, badgePaint)
            val badgeBase = y + badgeH / 2f - (accentText.ascent() + accentText.descent()) / 2f
            canvas.drawText(badgeText, left + badgeW / 2f, badgeBase, accentText)
            y += badgeH + 9f * d

            // 标题
            titlePaint.textSize = 19f * sp
            canvas.drawText(a.title, left, y + titlePaint.textSize, titlePaint)
            y += titlePaint.textSize + 8f * d

            // 正文自动换行
            bodyPaint.textSize = 12.5f * sp
            val bodyW = (right - left).toInt().coerceAtLeast(1)
            val sl = StaticLayout.Builder
                .obtain(a.text, 0, a.text.length, bodyPaint, bodyW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(3f * d, 1.0f)
                .build()
            canvas.save()
            canvas.translate(left, y)
            sl.draw(canvas)
            canvas.restore()
            y += sl.height + 10f * d

            // 按钮：底部两个整宽按钮
            val btnH = 40f * d
            val gap = 8f * d
            val bottom = card.bottom - pad
            okBtn.set(left, bottom - btnH, right, bottom)
            closeBtn.set(left, okBtn.top - gap - btnH, right, okBtn.top - gap)

            btnText.textSize = 13.5f * sp
            val closeText = "立即关闭激进模式"
            canvas.drawRoundRect(closeBtn, 12f * d, 12f * d, redPaint)
            val cBase = closeBtn.top + btnH / 2f - (btnText.ascent() + btnText.descent()) / 2f
            canvas.drawText(closeText, closeBtn.centerX(), cBase, btnText)

            val okText = "知道了"
            canvas.drawRoundRect(okBtn, 12f * d, 12f * d, grayBtnPaint)
            val oBase = okBtn.top + btnH / 2f - (btnText.ascent() + btnText.descent()) / 2f
            canvas.drawText(okText, okBtn.centerX(), oBase, btnText)
        }
    }
}
