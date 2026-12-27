package com.mimu.ui.pro.core

/**
 * GlassCfg —— 液态玻璃（SystemUI 侧 LiquidGlassHook）的跨进程配置契约。
 *
 * 与 [IslandCfg] 同一套规矩：
 *   · App 进程用 Root.setProp 写 persist.mimupro.*（setprop + resetprop -n）；
 *   · SystemUI 进程通过隐藏 API SystemProperties.get 读，每次刷新重读，改了立即生效；
 *   · 本类只能有字符串/数字常量和纯 Kotlin 数据类，绝不允许碰 Compose / Activity / Root，
 *     否则 zygote fork 阶段静态初始化会直接把 SystemUI 带崩。
 *
 * 默认 [P_ON] = 1、[P_LIQUID] = 0：保留毛玻璃作为默认表面；液态折射是独立显式模式。
 * 背景抓取和双向模糊在 SystemUI 的工作线程执行，shader 在 GLES 线程绘制。
 */
object GlassCfg {

    /** 总开关：1 开 / 0 关。 */
    const val P_ON = "persist.mimupro.glass_on"
    /** 两遍滑动盒式模糊半径（下采样后的像素；桌面列表参考值 3）。 */
    const val P_BLUR = "persist.mimupro.glass_blur"
    /** 折射强度，像素（桌面参考值 14px）。 */
    const val P_REFRACT = "persist.mimupro.glass_refract"
    /** 折射强度百分比，0..100（桌面参考值 60%）。 */
    const val P_REFRACT_PCT = "persist.mimupro.glass_refract_pct"
    /** 采样下采样百分比，25..100（桌面列表参考值 40%）。 */
    const val P_DOWNSCALE = "persist.mimupro.glass_downscale"
    /** 玻璃底色不透明度百分比，0..100（0 = 使用 P_COLOR 自带 alpha）。 */
    const val P_TINT = "persist.mimupro.glass_tint"
    /** 玻璃底色，#AARRGGBB（桌面参考值 #14E8EEFF）。 */
    const val P_COLOR = "persist.mimupro.glass_color"
    /** 采样捕获延迟 ms（桌面参考值 48ms）。 */
    const val P_CAPTURE_DELAY = "persist.mimupro.glass_capture_delay"
    /** 最小刷新间隔 ms（桌面参考值 33ms，约 30fps）。 */
    const val P_FRAME_MS = "persist.mimupro.glass_frame_ms"
    /** Switch the SystemUI surface shader from frosted blur to liquid refraction. */
    const val P_LIQUID = "persist.mimupro.glass_liquid"
    const val P_NOTIFICATIONS = "persist.mimupro.glass_notifs"
    const val P_QS = "persist.mimupro.glass_qs"
    const val P_VOLUME = "persist.mimupro.glass_vol"
    const val P_BRIGHTNESS = "persist.mimupro.glass_bright"
    /** 激进液态玻璃（仅控制中心按钮）：高通透、粗亮边、更强高光与边缘折光；通知栏始终为视频同款。 */
    const val P_BTN_AGGRESSIVE = "persist.mimupro.glass_btn_aggressive"

    const val DEF_ON = 1
    const val DEF_BLUR = 3
    const val DEF_REFRACT = 14
    const val DEF_REFRACT_PCT = 60
    const val DEF_DOWNSCALE = 40
    const val DEF_TINT = 0
    const val DEF_COLOR = "#14E8EEFF"
    const val DEF_CAPTURE_DELAY = 48
    const val DEF_FRAME_MS = 33

    /** SystemUI 侧每次刷新读到的运行时配置（原始单位，渲染时再转 px）。 */
    data class Style(
        val on: Boolean,
        val blur: Int,
        val refractPx: Int,
        val refractPct: Int,
        val downscalePct: Int,
        val tintPct: Int,
        val color: String,
        val captureDelayMs: Int,
        val frameMs: Int,
        val liquid: Boolean,
        val notifications: Boolean,
        val qs: Boolean,
        val volume: Boolean,
        val brightness: Boolean,
        val aggressiveButtons: Boolean = false
    )

    /** 反射拿隐藏 API；任何失败回落默认值，绝不抛给宿主进程。 */
    fun getProp(key: String, def: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, def) as? String)?.takeIf { it.isNotEmpty() } ?: def
    } catch (_: Throwable) {
        def
    }

    private fun intProp(key: String, def: Int, lo: Int, hi: Int): Int =
        getProp(key, def.toString()).toIntOrNull()?.coerceIn(lo, hi) ?: def

    // 每次 readStyle() 会反射读取 16 个系统属性，而 draw / hook 回调每帧都会调用。
    // 这里做 300ms 短缓存：同一帧内的所有查询零开销，属性改动仍能在一个心跳内生效。
    @Volatile
    private var cachedStyle: Style? = null
    @Volatile
    private var cachedAtNanos: Long = 0L

    fun invalidateCache() {
        cachedAtNanos = 0L
    }

    fun readStyle(): Style {
        val now = System.nanoTime()
        val c = cachedStyle
        if (c != null && now - cachedAtNanos in 0..300_000_000L) return c
        val s = Style(
            on = intProp(P_ON, DEF_ON, 0, 1) == 1,
            blur = intProp(P_BLUR, DEF_BLUR, 0, 25),
            refractPx = intProp(P_REFRACT, DEF_REFRACT, 0, 40),
            refractPct = intProp(P_REFRACT_PCT, DEF_REFRACT_PCT, 0, 100),
            downscalePct = intProp(P_DOWNSCALE, DEF_DOWNSCALE, 25, 100),
            tintPct = intProp(P_TINT, DEF_TINT, 0, 100),
            color = getProp(P_COLOR, DEF_COLOR),
            captureDelayMs = intProp(P_CAPTURE_DELAY, DEF_CAPTURE_DELAY, 0, 200),
            frameMs = intProp(P_FRAME_MS, DEF_FRAME_MS, 16, 200),
            liquid = intProp(P_LIQUID, 0, 0, 1) == 1,
            notifications = intProp(P_NOTIFICATIONS, 1, 0, 1) == 1,
            qs = intProp(P_QS, 1, 0, 1) == 1,
            volume = intProp(P_VOLUME, 1, 0, 1) == 1,
            brightness = intProp(P_BRIGHTNESS, 1, 0, 1) == 1,
            aggressiveButtons = intProp(P_BTN_AGGRESSIVE, 0, 0, 1) == 1
        )
        cachedStyle = s
        cachedAtNanos = now
        return s
    }
}
