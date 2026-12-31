package com.mimu.ui.pro.core

import android.content.Context
import android.provider.Settings

/**
 * 三套外观，彼此独立：
 *   · WATCH —— 官方 Wear Compose（ScalingLazyColumn 弧形滚动 + Chip），默认
 *   · AI    —— 纯 Compose Foundation 手绘（52dp 行 / 3 列网格 / 自绘开关滑块）
 *   · MIUIX —— 原有 miuix 界面，功能最全
 *
 * ★ 2026-11-28：加了 [blurb]（界面上的一句话说明）。
 *   之前三套界面各自在设置页里写自己的描述，措辞不一样，
 *   而且其中两处写的是实现细节（"Wear Compose"、"Foundation 手绘"、"miuix 官方组件"）——
 *   这些是源码里的事，不该出现在使用者看到的文字里（见铁律：界面不得出现框架名）。
 *   现在描述只有这一份，三套界面共用。
 */
enum class UiStyle(val key: String, val label: String, val short: String, val blurb: String) {
    WATCH(
        "watch", "手表适配版", "WATCH",
        "为这块圆屏单独排的版 · 弧形滚动 · 大圆角行"
    ),
    AI(
        "ai", "AI 自绘版", "AI",
        "手绘风格 · 三列网格 · 深色大胆配色"
    ),
    MIUIX(
        "miuix", "MIMUX · 经典版", "MIMUX",
        "设置式列表 · 功能最全 · 浅色"
    );

    companion object {
        /** 默认手表版；历史值 "ios" 等无效值一律落回默认，不会把使用者卡在失效值上。 */
        fun of(k: String?): UiStyle = when (k) {
            MIUIX.key -> MIUIX
            AI.key -> AI
            else -> WATCH
        }
    }
}

/**
 * StylePref —— 风格选择的持久化与跨进程读取。
 *
 * · App 进程：SharedPreferences（切换即时重组）。
 * · 被注入进程（SystemUI / 其它 App 的启动窗口 / 侧边栏 Service）：
 *   通过 persist.mimupro.ui_style 读 SystemProperties，
 *   与 IslandCfg 用同一套机制，不依赖对方的私有数据目录。
 */
object StylePref {

    private const val PREF = "mimu_settings"
    private const val KEY = "ui_style"
    private const val PROP = "persist.mimupro.ui_style"

    fun read(c: Context): UiStyle = UiStyle.of(
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
    )

    fun write(c: Context, s: UiStyle) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY, s.key).apply()
        try {
            Root.setProp(PROP, s.key)
        } catch (_: Throwable) {
            // 没 root 时只影响"系统侧"换肤，App 本身仍然切换成功
        }
    }

    /** 在任何进程都能调用（反射隐藏 API，不碰 Context）。 */
    fun system(): UiStyle = try {
        val cl = Class.forName("android.os.SystemProperties")
        val m = cl.getMethod("get", String::class.java, String::class.java)
        UiStyle.of(m.invoke(null, PROP, UiStyle.WATCH.key) as? String)
    } catch (_: Throwable) {
        UiStyle.WATCH
    }

    /** 系统「减少动态效果」：应用内开关或系统动画时长缩放归零都视为开启。 */
    fun reducedMotion(c: Context): Boolean = try {
        if (c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getBoolean("reduced_motion", false)) return true
        Settings.Global.getFloat(
            c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        ) <= 0.01f
    } catch (_: Throwable) {
        false
    }

    /** 被注入进程用：TRANSITION_ANIMATION_SCALE / ANIMATOR_DURATION_SCALE 都读不到就按关闭处理。 */
    fun reducedMotionSystem(): Boolean = try {
        val cl = Class.forName("android.os.SystemProperties")
        val m = cl.getMethod("get", String::class.java, String::class.java)
        val v = m.invoke(null, "persist.mimupro.reduced_motion", "0") as? String
        v == "1"
    } catch (_: Throwable) {
        false
    }
}

/**
 * ViewTokens —— 原生 View / Drawable 侧的设计凭证。
 *
 * Compose 侧另有一套（MimuTokens + miuix Colors），两边数值同源：
 * 都从「MIMUX 现状」与「watchOS 深色系统色」两套定义推导。
 */
data class ViewTokens(
    val primary: Int,
    val background: Int,
    val surface: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val glassStroke: Int,
    val cardBg: Int,
    val error: Int,
    val cardRadiusDp: Float,
    val controlRadiusDp: Float,
    val glassAlpha: Float,
    val pressScale: Float
)

fun viewTokens(s: UiStyle): ViewTokens = when (s) {

    // ── 手表适配版（默认）：OLED 真黑 + 16dp 圆角 + 44dp 行高 ──
    UiStyle.WATCH, UiStyle.AI -> ViewTokens(
        primary = 0xFF0A84FF.toInt(),      // systemBlue (dark)
        background = 0xFF000000.toInt(),   // 纯黑，OLED 省电
        surface = 0xFF1C1C1E.toInt(),      // 深色容器
        onSurface = 0xFFFFFFFF.toInt(),
        onSurfaceVariant = 0xFF98989F.toInt(),
        glassStroke = 0x33FFFFFF.toInt(),
        cardBg = 0xEE1C1C1E.toInt(),
        error = 0xFFFF453A.toInt(),
        cardRadiusDp = 16f,                // 贴合圆角屏
        controlRadiusDp = 12f,
        glassAlpha = 0.94f,
        pressScale = 0.97f
    )

    // ── 原有风格：完全沿用现有色值 / 胶囊圆角，一个像素都不改 ──
    UiStyle.MIUIX -> ViewTokens(
        primary = Palette.PRIMARY,
        background = Palette.BACKGROUND,
        surface = 0xF01B1B1B.toInt(),
        onSurface = 0xFFFFFFFF.toInt(),
        onSurfaceVariant = 0x8CFFFFFF.toInt(),
        glassStroke = 0x2EFFFFFF.toInt(),
        cardBg = 0xEA28282A.toInt(),
        error = Palette.ERROR,
        cardRadiusDp = 30f,
        controlRadiusDp = 20f,
        glassAlpha = 0.90f,
        pressScale = 0.97f
    )
}
