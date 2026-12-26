package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.hook.glass.AppGlass

/**
 * ExperimentalScreen —— 设置里的「实验性」合集页（2026-12-18）。
 *
 * ★ 为什么单独成页：
 *   使用者要求把不成熟的实验能力（当前是计步步数改写）从设置列表里收进
 *   「实验性」入口，并在设置里该选项下方标注「实验性选项通常不能正常使用，
 *   开发者正在努力排查」。单独成页的另一个好处是：以后新增实验项只往这里加，
 *   不必再往设置主列表里塞一堆「（实验）」字样。
 *
 * ★ 版式与 ScopeScreen / 权限窗 一致：取 ThemeCenter 当前主题，
 *   三套界面（手表适配版 / AI 自绘版 / MIMUX）都能直接复用这一份实现。
 */
@Composable
fun ExperimentalScreen(a: Context, onOpen: (String) -> Unit) {
    val themeId = ThemeCenter.currentId(a)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(a) }

    Box(
        Modifier
            .fillMaxSize()
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(12.dp))

            // 顶部提示：与设置页里「实验性」下方那行小字保持同一句
            BasicText(
                text = "实验性功能尚未完善，可能出现不稳定的情况。",
                style = TextStyle(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = theme.primary
                )
            )

            Spacer(Modifier.height(12.dp))

            ExpItem(
                title = "SystemUI 增强",
                summary = "从零实现的液态镜面 · 下拉面板 · 音量 · 亮度",
                theme = theme,
                onClick = { onOpen(ROUTE_SYSTEMUI_ENHANCE) }
            )

            // ★ 2026-12-20：液态玻璃 2.0（应用内真实 GLSL 模糊 + 折射）
            //   与上面的 1.0（SystemUI 系统保留）成对放在实验性页，开关立即生效。
            // 液态玻璃 2.0 入口已紧急隐藏（开启后底栏位置异常）
            if (false) {
            var appGlassOn by remember {
                mutableStateOf(
                    a.getSharedPreferences("mimu_settings", 0)
                        .getBoolean(AppGlass.KEY_LIQUID, false)
                )
            }
            ExpToggleItem(
                title = "液态玻璃 2.0",
                summary = if (appGlassOn) {
                    "已开启 · 应用内页面、卡片与弹层使用真实模糊与折射玻璃（2.0 · 实验性）"
                } else {
                    "已关闭 · 应用内保持原有磨砂 / 实色样式"
                },
                checked = appGlassOn,
                theme = theme
            ) {
                val next = !appGlassOn
                appGlassOn = next
                AppGlass.setLiquidOn(a, next)
                GlassState.version++
            }
            }

            // ★ 2026-12-20：主题中心、动态壁纸从外观页收进「实验性」。
            ExpItem(
                title = "主题中心",
                summary = "选一套皮 · 全局换色与背景",
                theme = theme,
                onClick = { onOpen("theme-center") }
            )
            ExpItem(
                title = "动态壁纸",
                summary = "内置渐变 · 动态流动 · 自定义图片",
                theme = theme,
                onClick = { onOpen("wallpaper") }
            )
            // 计步步数改写
            ExpItem(
                title = "步数改写",
                summary = "改写计步应用最近七天的记录",
                theme = theme,
                onClick = { onOpen("walk-steps") }
            )
            // ★ 2026-12-19 需求：无障碍保活从「系统增强」挪进实验性功能。
            ExpItem(
                title = "无障碍保活",
                summary = "系统关闭无障碍服务时自动恢复",
                theme = theme,
                onClick = { onOpen("a11y") }
            )

            Spacer(Modifier.height(12.dp))
            BasicText(
                text = "实验性功能可能因系统版本或设备差异失效，请先确认是否保留原始记录。",
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = theme.onSurface.copy(alpha = 0.6f)
                )
            )

            Spacer(Modifier.height(72.dp))
        }
    }
}

/** 一枚带开关的实验项（整行可点，跟随主题）。 */
@Composable
private fun ExpToggleItem(
    title: String,
    summary: String,
    checked: Boolean,
    theme: ThemeCenter.Theme,
    onToggle: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "experimentalItemPress"
    )
    val track by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt()),
        label = "experimentalSwitchTrack"
    )
    val knobX by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt()),
        label = "experimentalSwitchKnob"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clip(RoundedCornerShape(14.dp))
            .background(theme.surface)
            .clickable(
                interactionSource = source,
                indication = null,
                onClick = onToggle
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = title,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = summary,
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = theme.onSurface.copy(alpha = 0.62f)
                    )
                )
            }
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier
                    .width(42.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        androidx.compose.ui.graphics.lerp(
                            theme.onSurface.copy(alpha = 0.18f), theme.primary, track
                        )
                    )
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .offset(x = knobX)
                        .size(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(theme.surface)
                )
            }
        }
    }
}

/** 一枚实验项卡片（与 ScopeScreen 的卡片样式一致，跟随主题）。 */
@Composable
private fun ExpItem(
    title: String,
    summary: String,
    theme: ThemeCenter.Theme,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "experimentalRowPress"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(theme.surface)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = title,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = summary,
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = theme.onSurface.copy(alpha = 0.62f)
                    )
                )
            }
            BasicText(
                text = "›",
                style = TextStyle(fontSize = 16.sp, color = theme.onSurface.copy(alpha = 0.5f))
            )
        }
    }
}
