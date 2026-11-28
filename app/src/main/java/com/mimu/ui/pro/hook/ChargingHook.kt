package com.mimu.ui.pro.hook

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * ChargingHook —— 给系统自带的充电动画补一行「实时充电功率」。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  先确认它到底在哪儿（2026-11-14 实测，不是猜的）
 * ══════════════════════════════════════════════════════════════════════
 *  插电瞬间抓 `dumpsys activity`：栈顶是
 *      com.android.systemui/.CharingVideoActivity
 *  （厂商类名把 Charging 拼成了 **Charing**，所以按 "charging" 搜类名是搜不到的）。
 *  它画的是全屏黑底 + 发光圆环 + 百分比（42%），属于「整屏动画」，不是状态栏图标。
 *
 *  同一个 Activity 里厂商自己就在读充电电流（logcat 里那一行
 *  `wwyy : 33333333====mCharging_current=` 就是它打的），说明 **SystemUI 这个进程
 *  本身有权限读 /sys/class/power_supply**，所以这里直接读节点，不去 fork su
 *  （从 system_app 里起 su 既慢又容易被 SELinux 拦）。
 *
 *  ★ 为什么不改它的布局：
 *    这是充电时全屏展示的动画，改它内部的 View 树一旦出错就是「插电黑屏」。
 *    所以只往 decorView 上盖一个 TextView（FrameLayout 子视图），
 *    出错就 catch 掉不显示 —— 最坏情况是「没有功率」，绝不可能是「没有充电动画」。
 * ══════════════════════════════════════════════════════════════════════
 */
object ChargingHook {

    /** 厂商的充电动画 Activity（注意拼写：Charing，不是 Charging）。 */
    private const val CLS = "com.android.systemui.CharingVideoActivity"

    private const val TAG = "MIMUPro/Charging"

    /** 功率刷新间隔：充电电流本身就在跳，2 秒足够，也不至于让 watchdog 忙。 */
    private const val TICK_MS = 2000L

    private const val BASE = "/sys/class/power_supply/battery"

    private var installed = false

    fun installAll() {
        if (installed) return
        installed = true

        // 只挂 Activity 的两个生命周期方法，再按类名过滤 —— 比直接找 SystemUI 的类更稳：
        // 万一这版 ROM 改了类名 / 换了包，最坏只是不显示，不会把宿主拖崩。
        try {
            val actCls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(actCls, "onResume", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val a = param.thisObject as? Activity ?: return
                        if (a.javaClass.name != CLS) return
                        Overlay.attach(a)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.hookAllMethods(actCls, "onPause", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val a = param.thisObject as? Activity ?: return
                        if (a.javaClass.name != CLS) return
                        Overlay.detach()
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG: hooked Activity.onResume/onPause (filter=$CLS)")
        } catch (t: Throwable) {
            Hook.log("$TAG: install failed: $t")
        }
    }

    /**
     * 盖在动画上的那一行字。
     *
     * 只用一个 TextView、只挂在 decorView 上，所有操作都 try/catch：
     * 这是「锦上添花」的功能，绝不能因为它让充电界面出事。
     */
    private object Overlay {

        private var host: Activity? = null
        private var view: TextView? = null
        private val main = Handler(Looper.getMainLooper())

        private val ticker = object : Runnable {
            override fun run() {
                update()
                if (host != null) {
                    try {
                        main.postDelayed(this, TICK_MS)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        fun attach(a: Activity) {
            if (host === a && view != null) return
            detach()
            host = a
            try {
                val tv = TextView(a).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    // 动画是黑底 + 亮环，纯白字要带一层阴影才在亮环上也看得清
                    setShadowLayer(6f, 0f, 1f, Color.argb(200, 0, 0, 0))
                    text = "充电功率读取中…"
                }
                val decor = a.window?.decorView as? FrameLayout ?: return
                val lp = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    // 底部留出安全距离：动画下方一般还有提示文字
                    bottomMargin = (a.resources.displayMetrics.density * 54).toInt()
                }
                decor.addView(tv, lp)
                view = tv
                update()
                main.postDelayed(ticker, TICK_MS)
                Hook.log("$TAG: overlay attached")
            } catch (t: Throwable) {
                Hook.log("$TAG: attach failed: $t")
                host = null
                view = null
            }
        }

        fun detach() {
            try {
                main.removeCallbacks(ticker)
            } catch (_: Throwable) {
            }
            try {
                view?.let { v ->
                    (v.parent as? FrameLayout)?.removeView(v)
                }
            } catch (_: Throwable) {
            }
            view = null
            host = null
        }

        private fun update() {
            val tv = view ?: return
            val line = readLine()
            tv.text = line ?: "功率不可读"
        }
    }

    /** 读一个节点，坑一律吃掉（节点缺失 / 权限不足都返回 null）。 */
    private fun readLong(path: String): Long? = try {
        val f = File(path)
        if (!f.exists()) null else f.readText().trim().toLongOrNull()
    } catch (_: Throwable) {
        null
    }

    /**
     * 组装一行功率文案：`⚡ 1.2 W · 300 mA · 42%`。
     *
     * current_now 单位 µA、voltage_now 单位 µV；功率按「电压 × 电流」算，
     * 放电时电流是负数，这里统一取绝对值（插电场景基本只会看到充电）。
     */
    private fun readLine(): String? {
        val ua = readLong("$BASE/current_now") ?: return null
        val uv = readLong("$BASE/voltage_now") ?: return null
        if (uv <= 0L) return null
        val cap = readLong("$BASE/capacity") ?: 0L
        val ma = ua / 1000L
        val watts = (uv / 1_000_000f) * ma / 1000f
        return String.format(
            Locale.US, "\u26A1 %.1f W · %d mA · %d%%", abs(watts), abs(ma), cap
        )
    }
}
