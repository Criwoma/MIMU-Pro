package com.mimu.ui.pro.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter

/**
 * ExperimentalScreen —— 设置里的「实验性」合集页（2026-12-18）。
 *
 * 2027-01-01 调整：
 *   · 市场 / 提交到市场 / 我的投稿 收进「待完善」折叠卡片，默认收起、点击卡片展开/关闭；
 *   · 卡片内三个入口保持灰色禁用外观，单击即提示「该功能暂不可用，待完善」；
 *   · 不再使用长按触发提示，也不提供任何可进入的页面跳转；
 *   · 版式取 ThemeCenter 当前主题，三套界面共用同一份实现。
 */
@Composable
fun ExperimentalScreen(a: Context, onOpen: (String) -> Unit) {
    val themeId = ThemeCenter.currentId(a)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(a) }
    var pendingExpanded by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(12.dp))

        ExpItem(
            title = "SystemUI 增强",
            summary = "从零实现的液态镜面 · 下拉面板 · 音量 · 亮度",
            theme = theme,
            onClick = { onOpen(ROUTE_SYSTEMUI_ENHANCE) }
        )

        ExpItem(
            title = "主题中心",
            summary = "选一套皮 · 全局换色与背景",
            theme = theme,
            onClick = { onOpen("theme-center") }
        )

        ExpItem(
            title = "步数改写",
            summary = "改写计步应用最近七天的记录",
            theme = theme,
            onClick = { onOpen("walk-steps") }
        )

        // ── 待完善：市场相关功能收进一张可展开/关闭的折叠卡片 ──
        Box(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(theme.surface.copy(alpha = 0.58f))
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { pendingExpanded = !pendingExpanded }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            text = "待完善",
                            style = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = theme.onSurface.copy(alpha = 0.72f)
                            )
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = if (pendingExpanded) "点击收起" else "点击展开",
                            style = TextStyle(
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = theme.onSurface.copy(alpha = 0.45f)
                            )
                        )
                    }
                    BasicText(
                        text = if (pendingExpanded) "⌃" else "⌄",
                        style = TextStyle(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = theme.onSurface.copy(alpha = 0.50f)
                        )
                    )
                }
                AnimatedVisibility(
                    visible = pendingExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                    ) {
                        PendingItem(
                            title = "市场",
                            summary = "应用 · 主题 · 用户上传",
                            theme = theme,
                            context = a
                        )
                        PendingItem(
                            title = "提交到市场",
                            summary = "把你的作品提交审核",
                            theme = theme,
                            context = a
                        )
                        PendingItem(
                            title = "我的投稿",
                            summary = "查看投稿审核进度",
                            theme = theme,
                            context = a
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(72.dp))
    }
}

/**
 * 待完善功能项：灰色禁用外观，单击提示「该功能暂不可用，待完善」。
 */
@Composable
private fun PendingItem(
    title: String,
    summary: String,
    theme: ThemeCenter.Theme,
    context: Context
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(theme.surface.copy(alpha = 0.42f))
            .clickable(
                interactionSource = interaction,
                indication = null
            ) {
                Toast.makeText(context, "该功能暂不可用，待完善", Toast.LENGTH_SHORT).show()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            BasicText(
                text = title,
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = theme.onSurface.copy(alpha = 0.35f)
                )
            )
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = summary,
                style = TextStyle(
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = theme.onSurface.copy(alpha = 0.28f)
                )
            )
        }
    }
}

/** 一枚实验项卡片（跟随主题）。 */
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
