package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter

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
    val theme = remember { ThemeCenter.current(a) }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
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
                text = "实验性选项通常不能正常使用，开发者正在努力排查。",
                style = TextStyle(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = theme.primary
                )
            )

            Spacer(Modifier.height(12.dp))

            // 计步步数改写
            ExpItem(
                title = "步数改写",
                summary = "改写计步应用最近七天的记录（实验）",
                theme = theme,
                onClick = { onOpen("walk-steps") }
            )
            // ★ 2026-12-19 需求：无障碍保活从「系统增强」挪进实验性功能。
            ExpItem(
                title = "无障碍保活",
                summary = "系统关掉无障碍服务时当场拦回 · 保活服务（实验）",
                theme = theme,
                onClick = { onOpen("a11y") }
            )

            Spacer(Modifier.height(12.dp))
            BasicText(
                text = "实验功能可能随系统版本或设备差异失效，且不保证数据安全；" +
                        "使用前请自行确认是否需要保留原始记录。",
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

/** 一枚实验项卡片（与 ScopeScreen 的卡片样式一致，跟随主题）。 */
@Composable
private fun ExpItem(
    title: String,
    summary: String,
    theme: ThemeCenter.Theme,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(theme.surface)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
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
