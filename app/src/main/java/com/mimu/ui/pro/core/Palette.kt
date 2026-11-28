package com.mimu.ui.pro.core

/**
 * Palette —— MIMUX 色值 token（唯一来源）。
 *
 * ★ 所有色值都取自 miuix 官方 `lightColorScheme()`（Apache-2.0），
 *   改一处即可全局生效；页面里禁止再写死 0xFFxxxxxx。
 *
 *   对应关系：
 *     PRIMARY                       primary
 *     PRIMARY_CONTAINER             primaryContainer
 *     TERTIARY_CONTAINER            tertiaryContainer
 *     BACKGROUND                    background        (#F7F7F7 页面底)
 *     SURFACE                       surfaceContainer  (#FFFFFF 卡片)
 *     ON_SURFACE                    onSurface
 *     ON_SURFACE_VARIANT            onSurfaceVariantSummary (60% 黑，副标题)
 *     ON_SURFACE_SECONDARY          onSurfaceSecondary     (80% 黑)
 *     OUTLINE                       outline
 *     DIVIDER                       dividerLine
 *     SECONDARY                     secondary         (#E6E6E6 开关关闭态)
 *     ERROR                         error
 */
object Palette {

    // ---- 强调色 ----
    const val PRIMARY = 0xFF3482FF.toInt()
    const val PRIMARY_CONTAINER = 0xFF5D9BFF.toInt()
    const val TERTIARY_CONTAINER = 0xFFEAF2FF.toInt()

    // ---- 背景与表面 ----
    const val BACKGROUND = 0xFFF7F7F7.toInt()
    const val SURFACE = 0xFFFFFFFF.toInt()
    const val SURFACE_HIGH = 0xFFE8E8E8.toInt()

    // ---- 文字 ----
    const val ON_SURFACE = 0xFF000000.toInt()
    const val ON_SURFACE_SECONDARY = 0xCC000000.toInt()
    const val ON_SURFACE_VARIANT = 0x99000000.toInt()
    const val ON_SURFACE_ACTIONS = 0x66000000.toInt()
    const val ON_SURFACE_CONTAINER_VARIANT = 0xFF959595.toInt()

    // ---- 线与分隔 ----
    const val OUTLINE = 0xFFD9D9D9.toInt()
    const val DIVIDER = 0xFFE0E0E0.toInt()

    // ---- 控件 ----
    const val SECONDARY = 0xFFE6E6E6.toInt()
    const val ERROR = 0xFFE94634.toInt()

    // ---- 尺寸（dp） ----
    const val RADIUS_CARD = 16f
    const val RADIUS_BUTTON = 16f
    const val HEIGHT_BUTTON = 40f

    /** 页面左右留白。 */
    const val PAGE_PADDING = 16f

    /** 分组之间的间距。 */
    const val SECTION_GAP = 14f
}
