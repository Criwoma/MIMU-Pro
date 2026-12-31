package com.mimu.ui.pro.ui

import com.mimu.ui.pro.MainActivity

/**
 * 设置向导v2 —— 公共数据（2026-12-31 再次彻底重写为三套风格独立 UI）。
 *
 * 代码内名称：设置向导v2；对外显示名称仍为「设置向导」，不暴露 v2 字样。
 * 完成状态由 OnboardingV2 的 guide_v2_done 单独记录。
 * 三套界面各自实现完全不同的向导版式：
 *   · MIMUX   → ui/GuideV2Mimux.kt（官方 Miuix 组件 + 卡片列表）
 *   · 手表版  → ui/wear/GuideV2Watch.kt（Wear 风格圆环进度 + Wear M3 卡片/按钮）
 *   · AI 风格 → ui/wear/GuideV2Ai.kt（手绘扁平卡片 + 胶囊按钮）
 */
internal object GuideV2Info {
    const val INTERNAL_NAME = "设置向导v2"
    const val DISPLAY_NAME = "设置向导"
}

internal data class GuideV2Step(
    val eyebrow: String,
    val title: String,
    val desc: String,
    val target: String
)

internal val GUIDE_V2_STEPS = listOf(
    GuideV2Step(
        eyebrow = "欢迎",
        title = "三套界面",
        desc = "MIMUX、手表版与 AI 风格随时切换；悬浮底栏与 MIMUX 官方控件只在 MIMUX 外观页提供。",
        target = "外观与动效"
    ),
    GuideV2Step(
        eyebrow = "初始化",
        title = "权限与模块",
        desc = "进入本步会自动检测并申请必要权限；模块作用域可在「设置 → 生效范围」前往框架管理器勾选。",
        target = "系统权限"
    ),
    GuideV2Step(
        eyebrow = "系统增强",
        title = "灵动岛与增强",
        desc = "灵动岛、通知栏液态玻璃、系统设置搜索与设置捷径统一在「系统增强」。",
        target = "系统增强"
    ),
    GuideV2Step(
        eyebrow = "完成",
        title = "开始使用",
        desc = "可在「设置 → 设置向导」重新打开；外观页可切换风格与应用图标，MIMUX 外观页还提供悬浮底栏与官方控件。",
        target = "设置向导"
    )
)

/** 第二步自动检测/拉起权限（三套向导共用）。 */
internal fun GuideV2EnsurePermissions(a: MainActivity, step: Int) {
    if (step == 1) {
        try {
            a.ensurePermissions()
        } catch (_: Throwable) {
        }
    }
}
