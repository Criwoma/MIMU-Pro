package com.mimu.ui.pro.ui.watch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * WatchTheme —— 「手表适配版」风格（默认启用）。
 *
 * 依据（不是拍脑袋）：
 *   · Wear OS 列表规范：侧边距 5.2%、组内元素 4dp、组间 8dp、区块 16dp、
 *     标题与内容 12dp；列表项最小 32dp（TalkBack），触控目标推荐 48dp，
 *     手表场景允许 40dp；正文最小 14sp；对比度 ≥4.5:1；暗色优先。
 *   · watchOS HIG：纯黑背景（OLED 省电）、行高 44pt、单列仅垂直滚动、
 *     每屏 2–3 条信息、边缘到边缘并由系统安全区避开圆角、
 *     布局 token XS 2 / S 4 / M 8 / L 16、正文最小 12pt、动效克制。
 *
 * 本机屏幕 368×448 px @192dpi ≈ 184×224 dp —— 比 41mm Apple Watch 还窄，
 * 所以侧边距取 8dp（≈5.2% 的 9.5dp 再收紧一点），行高 44dp，一屏只放 3–4 行。
 *
 * 与 MIMUX 的关系：这是同一套 miuix 组件 + 深色配色 + 手表尺寸 token，
 * 不是另立一套 UI 库；动效仍走全项目统一的 MotionSpec / UiMotion / UiTransitions。
 */
data class WatchTokens(
    val enabled: Boolean,
    val pageInset: Dp,
    val cardRadius: Dp,
    val itemGap: Dp,
    val sectionGap: Dp,
    val headerHeight: Dp,
    val dockReserve: Dp,
    val edgeFade: Dp,
    val titleSize: TextUnit,
    val bodySize: TextUnit,
    val captionSize: TextUnit
)

private val WatchValues = WatchTokens(
    enabled = true,
    pageInset = 8.dp,        // Wear 5.2% ≈ 9.5dp，圆角屏再收一点
    cardRadius = 16.dp,      // 贴合圆角屏，比 MIMUX 的 30dp 胶囊更克制
    itemGap = 6.dp,
    sectionGap = 12.dp,
    headerHeight = 36.dp,    // watchOS 导航栏 ~36pt
    dockReserve = 64.dp,
    edgeFade = 14.dp,        // 顶部/底部渐隐，替代硬分隔线
    titleSize = 17.sp,
    bodySize = 15.sp,        // ≥14sp（Wear）
    captionSize = 12.sp      // ≥12sp（watchOS）
)

private val MiuixValues = WatchTokens(
    enabled = false,
    pageInset = 16.dp,
    cardRadius = 18.dp,      // HyperOS 卡片的克制圆角（184dp 宽屏上 30dp 太胖）
    itemGap = 8.dp,
    sectionGap = 14.dp,
    headerHeight = 56.dp,
    // ★ 2026-12-04：92 → 118。
    //   实测首页最后一张卡（Root 控制台）的副标题被底栏压掉了近 30dp ——
    //   底栏本体约 58dp，可它的玻璃容器上下还各留了 6dp，再加上
    //   系统手势条区域，92 刚好差一截。留 118 是"最后一行完整可见 + 一点呼吸"。
    dockReserve = 118.dp,
    edgeFade = 0.dp,
    titleSize = 20.sp,
    bodySize = 14.sp,
    captionSize = 13.sp
)

val LocalWatch = staticCompositionLocalOf { MiuixValues }

@Composable
fun ProvideWatchStyle(enabled: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalWatch provides if (enabled) WatchValues else MiuixValues,
        content = content
    )
}

/**
 * MIMUX 风格配色：澎湃 OS（HyperOS）浅色。
 *
 * ★ 为什么不再直接用 miuix 的 `lightColorScheme()`：
 *   官方默认里 `background` 和 `surface` 都是纯白 #FFFFFF，于是**卡片完全看不见** ——
 *   整个界面退化成一堆文字浮在白底上，再用虚线分隔，看起来像调试工具而不是成品。
 *   实测截图取色确认：页底 (255,255,255) 与卡片 (255,255,255) 完全相同。
 *
 * 这里按 HyperOS 设置页的分层来配：
 *   页面底  #F2F3F5（很浅的冷灰，衬托卡片）
 *   卡片     #FFFFFF（纯白，靠底色反差立起来）
 *   分隔线   10% 黑（1px 实线，见 HxDivider）
 *   主色     #3482FF（沿用 miuix 蓝，和系统一致）
 */
// ⚠⚠ 严禁其他 AI / 自动化工具擅自修改本文件的配色值！⚠⚠
// 这里的 onXxx 一律是「压在 Xxx 底色上的前景色」，不是第二种底色；
// 改错一个 on* 不会报错也不会崩，只会让控件变成怪样子（2026-12-18 开关灰底黑点事故：
// onSecondary 被改成近黑，而 miuix 的 Switch 关闭态滑块正是取 onSecondary 当拇指色）。
// 动任何一个色值之前，先查 miuix 源码里该角色被谁消费；不确定就不要动。
fun mimuxColors(): Colors {
    val base = lightColorScheme()
    return base.copy(
        // 主色（沿用 miuix 官方蓝，和系统设置页一致）
        primary = Color(0xFF3482FF),
        primaryVariant = Color(0xFF4E93FF),
        primaryContainer = Color(0xFFE3EEFF),
        onPrimary = Color.White,
        onPrimaryContainer = Color(0xFF1A4C99),
        onPrimaryVariant = Color.White,
        disabledPrimary = Color(0xFFB9D3FF),
        disabledOnPrimary = Color(0x99FFFFFF),
        disabledPrimaryButton = Color(0xFFB9D3FF),
        disabledOnPrimaryButton = Color(0x99FFFFFF),
        disabledPrimarySlider = Color(0xFFB9D3FF),

        // 次要
        // ★ 2026-11-21 反馈「MIMUX 里的按钮都是深色」。
        //   当时误以为 miuix 的 Button 取 secondary 当底色（实际取的是 secondaryVariant），
        //   只改了 secondary、secondaryVariant 仍是 #C8D0DA —— 次要按钮依旧发灰。
        //   2026-12-18 一并修正：secondary 是开关关闭态轨道，secondaryVariant 才是默认按钮底色。
        //
        // ★ 2026-12-18 修复（开关「很怪」的根因）：
        //   miuix 的 Switch 配色默认是：轨道 checked=primary / unchecked=secondary，
        //   滑块 checked=onPrimary / unchecked=onSecondary。
        //   之前把 onSecondary 配成 #0F0F10（近黑），于是所有「关着」的开关都成了
        //   灰轨道上一点黑圆点 —— 像坏掉一样；官方默认 onSecondary 是纯白。
        //   同时把 secondaryVariant 调亮：它才是默认 Button 的底色（不是 secondary），
        //   原来的 #C8D0DA 让次要按钮是一块发灰的石头。
        secondary = Color(0xFFDCE2EA),
        secondaryVariant = Color(0xFFE3E9F2),
        onSecondary = Color.White,
        onSecondaryVariant = Color(0xFF3C3C43),
        // ★ 2026-11-29 第三次调：miuix 的卡片实际取的是这几个容器色，
        //   它们之前还是纯色（#F0F1F3），所以卡片看起来依旧不透明 ——
        //   光靠 surface/surfaceContainer 降 alpha 是白降的。
        secondaryContainer = Color(0x99F0F1F3),
        // onSecondaryContainer 保持深色文字 —— 库里的 TextField 等组件拿它做
        // secondaryContainer 上的前景色；与 Switch 滑块取用的 onSecondary 是两个角色，别混用。
        onSecondaryContainer = Color(0xFF0F0F10),
        secondaryContainerVariant = Color(0x99E8E9EB),
        onSecondaryContainerVariant = Color(0xFF3C3C43),
        disabledSecondary = Color(0xFFE4E8EE),
        disabledOnSecondary = Color(0xFFF5F7FA),
        disabledSecondaryVariant = Color(0xFFE8E9EB),
        disabledOnSecondaryVariant = Color(0x66000000),

        // ★ 分层：页底灰、卡片白 —— 这是「看起来像 HyperOS」的关键
        background = Color(0xFFF2F3F5),
        onBackground = Color(0xFF0F0F10),
        onBackgroundVariant = Color(0xFF8A8A8E),
        // ★ 2026-11-28 全局毛玻璃：卡片从纯白改成 96% 白。
        //   配合下面背景的渐变，卡片会"透"出一点点底色，层次就出来了；
        //   再低就会影响正文对比度（这块屏在户外阳光下本来就吃力）。
        // ★ 2026-11-29 全局毛玻璃复查：
        //   之前只有 surface 是 96% 白，而卡片实际取的是 surfaceContainer（纯白）——
        //   于是"玻璃"只体现在顶栏/底栏，卡片全是不透明的白块，整页看起来是拼的。
        //   现在把所有容器色一起做成半透明，页面渐变能从卡片后面透出来，
        //   透明度和顶栏/底栏同一档（~94%），既成体系又不影响正文对比度。
        // ★ 2026-11-29 第二次调：上一版 0xE8~0xF2（91%~95% 白）等于不透明，
        //   原话"跟没有一样"。参考业界玻璃拟态的取值区间
        //   （Light 模式 alpha 0.2~0.4、Dark 0.5~0.7，模糊 10–20px），
        //   这里取 0.62~0.70：底色能透出来，正文仍是深色压在浅底上，可读性不塌。
        surface = Color(0xB8FFFFFF),
        surfaceVariant = Color(0xA8FFFFFF),
        surfaceContainer = Color(0xB3FFFFFF),
        surfaceContainerHigh = Color(0xB3FFFFFF),
        surfaceContainerHighest = Color(0x99F0F1F3),
        onSurface = Color(0xFF0F0F10),
        onSurfaceSecondary = Color(0xFF3C3C43),
        onSurfaceVariantSummary = Color(0xFF8A8A8E),
        onSurfaceVariantActions = Color(0xFF7C7C80),
        onSurfaceContainer = Color(0xFF0F0F10),
        onSurfaceContainerHigh = Color(0xFF0F0F10),
        onSurfaceContainerHighest = Color(0xFF0F0F10),
        onSurfaceContainerVariant = Color(0xFF8A8A8E),
        disabledOnSurface = Color(0xFFC4C4C8),

        // 线：10% 黑，配合 HxDivider 的 1px 实线
        outline = Color(0xFFD8D8DC),
        dividerLine = Color(0x1A000000),
        sliderBackground = Color(0xFFE8E9EB),
        sliderKeyPoint = Color(0xFFC4C4C8),
        sliderKeyPointForeground = Color.White,

        // 语义色
        error = Color(0xFFFF3B30),
        onError = Color.White,
        errorContainer = Color(0xFFFFE5E3),
        onErrorContainer = Color(0xFF8C1D18),
        tertiaryContainer = Color(0xFFE3EEFF),
        onTertiaryContainer = Color(0xFF1A4C99),
        tertiaryContainerVariant = Color(0xFFEFF4FF),
        windowDimming = Color(0x66000000)
    )
}

/**
 * 手表版深色配色：watchOS 深色系统色 + OLED 真黑底。
 * MIMUX 风格走 [mimuxColors]（HyperOS 浅色）。
 */
// ⚠ 严禁其他 AI / 自动化工具擅自修改本函数里的色值：onXxx 是压在 Xxx 底色上的前景色，
// 改错不会报错，只会让开关/复选框变成怪样子（见 mimuxColors 上方说明）。
fun watchColors(enabled: Boolean): Colors {
    val base = lightColorScheme()
    if (!enabled) return base

    // ★ Colors 的属性 setter 是 internal，只能走 data class 的 copy(具名参数)；
    //   未列出的字段沿用 miuix 默认值，避免漏项。
    return base.copy(
        // 强调色
        primary = Color(0xFF0A84FF),
        primaryVariant = Color(0xFF409CFF),
        primaryContainer = Color(0xFF0A2540),
        onPrimary = Color.White,
        onPrimaryContainer = Color(0xFFB3D7FF),
        onPrimaryVariant = Color.White,
        disabledPrimary = Color(0xFF0A3A66),
        disabledOnPrimary = Color(0x66FFFFFF),
        disabledPrimaryButton = Color(0xFF0A3A66),
        disabledOnPrimaryButton = Color(0x66FFFFFF),
        disabledPrimarySlider = Color(0xFF0A3A66),

        // 次要 / 填充
        // ★ 2026-12-18：关闭态轨道原来用 #98989F（中灰），在纯黑 OLED 底上亮得发白、
        //   比选中态还抢眼；调成 #48484A，配合白色滑块是系统设置里那种安静的灰轨道。
        secondary = Color(0xFF48484A),
        secondaryVariant = Color(0xFF6C6C70),
        secondaryContainer = Color(0xFF2C2C2E),
        onSecondary = Color.White,
        onSecondaryContainer = Color.White,
        onSecondaryVariant = Color.White,
        secondaryContainerVariant = Color(0xFF3A3A3C),
        onSecondaryContainerVariant = Color(0xFFEBEBF5),
        disabledSecondary = Color(0xFF3A3A3C),
        disabledOnSecondary = Color(0x66FFFFFF),
        disabledSecondaryVariant = Color(0xFF2C2C2E),
        disabledOnSecondaryVariant = Color(0x66FFFFFF),

        // OLED 真黑：手表省电与对比度第一原则
        background = Color(0xFF000000),
        onBackground = Color.White,
        onBackgroundVariant = Color(0xFF98989F),
        surface = Color(0xFF1C1C1E),
        surfaceVariant = Color(0xFF2C2C2E),
        surfaceContainer = Color(0xFF1C1C1E),
        surfaceContainerHigh = Color(0xFF2C2C2E),
        surfaceContainerHighest = Color(0xFF3A3A3C),
        onSurface = Color.White,
        onSurfaceSecondary = Color(0xFFEBEBF5),
        onSurfaceVariantSummary = Color(0xFF98989F),
        onSurfaceVariantActions = Color(0xFF6C6C70),
        onSurfaceContainer = Color.White,
        onSurfaceContainerHigh = Color.White,
        onSurfaceContainerHighest = Color.White,
        onSurfaceContainerVariant = Color(0xFF98989F),
        disabledOnSurface = Color(0xFF4A4A4E),

        // 线与控件
        outline = Color(0xFF3A3A3C),
        dividerLine = Color(0xFF2C2C2E),
        sliderBackground = Color(0xFF2C2C2E),
        sliderKeyPoint = Color(0xFF636366),
        sliderKeyPointForeground = Color.White,

        // 语义色
        error = Color(0xFFFF453A),
        onError = Color.White,
        errorContainer = Color(0xFF3A0F0C),
        onErrorContainer = Color(0xFFFFB4AB),
        tertiaryContainer = Color(0xFF10243A),
        onTertiaryContainer = Color(0xFFB3D7FF),
        tertiaryContainerVariant = Color(0xFF16283C),
        windowDimming = Color(0xB3000000)
    )
}

// =====================================================================
//  Wear MD3 浅色 + 深/浅切换（2026-11-20）
// =====================================================================

/**
 * 手表版**浅色**配色（Wear MD3 浅色）。
 *
 * ★ 为什么不直接 `watchColors(false)` 返回的裸 lightColorScheme：
 *   那套是"手机浅色"，页底和卡片都是纯白，在 184dp 的表盘上
 *   卡片完全没有边界，看起来像一堆文字浮在白纸上。
 *   MIMUX 那边已经踩过一模一样的坑（见 [mimuxColors] 的注释），这里照同样的思路配：
 *
 *     页底   #EEF1F6（很浅的冷灰，衬托卡片）
 *     卡片   #FFFFFF（纯白，靠底色反差立起来）
 *     正文   #111114
 *     次要   #6B7280（对比度 ≥4.5:1，阳光下也能读）
 *     主色   #0A84FF（与深色版同一个 systemBlue，切主题时品牌色不跳）
 *
 *   深色版仍是 OLED 真黑（省电优先），浅色版不追求省电、追求可读。
 */
// ⚠ 严禁其他 AI / 自动化工具擅自修改本函数里的色值：onXxx 是压在 Xxx 底色上的前景色，
// 改错不会报错，只会让开关/复选框变成怪样子（见 mimuxColors 上方说明）。
fun watchColorsLight(): Colors {
    val base = lightColorScheme()
    return base.copy(
        // 强调色：与深色版同一支蓝，避免切主题时"品牌感"断裂
        primary = Color(0xFF0A84FF),
        primaryVariant = Color(0xFF3D9BFF),
        primaryContainer = Color(0xFFDCEBFF),
        onPrimary = Color.White,
        onPrimaryContainer = Color(0xFF0A3C6B),
        onPrimaryVariant = Color.White,
        disabledPrimary = Color(0xFFAECFFF),
        disabledOnPrimary = Color(0x99FFFFFF),
        disabledPrimaryButton = Color(0xFFAECFFF),
        disabledOnPrimaryButton = Color(0x99FFFFFF),
        disabledPrimarySlider = Color(0xFFAECFFF),

        // 次要 / 填充
        // ★ 2026-12-18 修复（浅色手表版的同一处配色错位）：
        //   轨道 secondary 原来是 #6B7280，onSecondary 是 #111114 ——
        //   结果关闭态开关是「深灰轨道 + 近黑滑块」，滑块几乎看不见；
        //   默认按钮的底色 secondaryVariant 是 #4B5563 配深色字 onSecondaryVariant，
        //   深底深字同样读不出来。
        //   按角色语义重新配对：轨道浅灰、滑块纯白、按钮浅底深字。
        secondary = Color(0xFFDCE2EA),
        secondaryVariant = Color(0xFFE3E9F2),
        secondaryContainer = Color(0xFFE7EBF0),
        onSecondary = Color.White,
        onSecondaryContainer = Color(0xFF111114),
        onSecondaryVariant = Color(0xFF2C2F35),
        secondaryContainerVariant = Color(0xFFDDE3EA),
        onSecondaryContainerVariant = Color(0xFF2C2F35),
        disabledSecondary = Color(0xFFE4E8EE),
        disabledOnSecondary = Color(0xFFF5F7FA),
        disabledSecondaryVariant = Color(0xFFE7EBF0),
        disabledOnSecondaryVariant = Color(0x66000000),

        // 分层：页底浅灰、卡片纯白 —— 和 MIMUX 同一套层次语言
        background = Color(0xFFEEF1F6),
        onBackground = Color(0xFF111114),
        onBackgroundVariant = Color(0xFF6B7280),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFF4F6F9),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFFFFFFF),
        surfaceContainerHighest = Color(0xFFE9EDF2),
        onSurface = Color(0xFF111114),
        onSurfaceSecondary = Color(0xFF3A3F47),
        onSurfaceVariantSummary = Color(0xFF6B7280),
        onSurfaceVariantActions = Color(0xFF7C838D),
        onSurfaceContainer = Color(0xFF111114),
        onSurfaceContainerHigh = Color(0xFF111114),
        onSurfaceContainerHighest = Color(0xFF111114),
        onSurfaceContainerVariant = Color(0xFF6B7280),
        disabledOnSurface = Color(0xFFB6BDC7),

        // 线与控件
        outline = Color(0xFFD5DBE3),
        dividerLine = Color(0x14000000),
        sliderBackground = Color(0xFFE1E6ED),
        sliderKeyPoint = Color(0xFFB6BDC7),
        sliderKeyPointForeground = Color.White,

        // 语义色
        error = Color(0xFFE5484D),
        onError = Color.White,
        errorContainer = Color(0xFFFFE7E7),
        onErrorContainer = Color(0xFF8C1D18),
        tertiaryContainer = Color(0xFFDCEBFF),
        onTertiaryContainer = Color(0xFF0A3C6B),
        tertiaryContainerVariant = Color(0xFFEFF5FF),
        windowDimming = Color(0x66000000)
    )
}

/** 按「是否深色」取色板。所有手表版界面统一走这个，不要再直接调 [watchColors]。 */
fun watchColorsOf(dark: Boolean): Colors = if (dark) watchColors(true) else watchColorsLight()

/**
 * 当前手表版是否为深色。
 *
 * 用 CompositionLocal 往下传，而不是让每个子页面自己去读 Context：
 *   · 子页面（WAbout / WDiag / WMarket …）不需要再关心主题来源；
 *   · 切换主题时只要顶层改变这个值，整棵树一起重组，不会出现"一半深一半浅"。
 */
val LocalWatchDark = staticCompositionLocalOf { true }

/**
 * 手表版的主题模式：跟随系统 / 强制浅色 / 强制深色。
 *
 * 为什么不放 StylePref 里：那是"用哪套界面"（WATCH/AI/MIUIX），
 * 这里是"手表那套界面用哪种明暗"。两件事的维度不同，混在一起以后会互相干扰。
 */
enum class WatchThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun of(k: String?): WatchThemeMode =
            values().firstOrNull { it.key == k } ?: SYSTEM
    }
}

object WatchThemePref {
    private const val PREF = "mimu_settings"
    private const val KEY = "watch_theme"

    fun read(c: android.content.Context): WatchThemeMode = WatchThemeMode.of(
        c.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE)
            .getString(KEY, null)
    )

    fun write(c: android.content.Context, m: WatchThemeMode) {
        c.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE)
            .edit().putString(KEY, m.key).apply()
    }

    /**
     * 最终是否深色。
     *
     * 「跟随系统」读 `uiMode`：Android 8.1 就有 UI_MODE_NIGHT_MASK，
     * 只是系统设置里要开"深色主题"才会有 DAY→NIGHT 的变化；
     * 读不到（异常）时回落到**深色** —— 手表默认深色更省电，这是安全的一侧。
     */
    fun isDark(c: android.content.Context): Boolean {
        val mode = read(c)
        return when (mode) {
            WatchThemeMode.LIGHT -> false
            WatchThemeMode.DARK -> true
            WatchThemeMode.SYSTEM -> try {
                val cfg = c.resources.configuration
                val night = cfg.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
                night == android.content.res.Configuration.UI_MODE_NIGHT_YES
            } catch (_: Throwable) {
                true
            }
        }
    }
}
