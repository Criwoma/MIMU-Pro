package com.mimu.ui.pro.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.R
import com.mimu.ui.pro.core.AppIconMode
import com.mimu.ui.pro.core.UiStyle

/**
 * 应用图标选择网格（2027-01-01）：
 * 三个风格图标 + 一个「自动」图标，共 4 项；每项图标下方都有名称和注释。
 * 三套界面共用，只通过颜色参数适配各自风格。
 */
@Composable
fun AppIconPickerGrid(
    current: AppIconMode,
    currentStyle: UiStyle,
    onPick: (AppIconMode) -> Unit,
    cardColor: Color,
    textColor: Color,
    subColor: Color,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val modes = AppIconMode.entries
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        modes.chunked(2).forEach { rowModes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowModes.forEach { mode ->
                    val selected = current == mode
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(
                                if (selected) accent.copy(alpha = 0.18f)
                                else cardColor.copy(alpha = 0.55f)
                            )
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) accent else textColor.copy(alpha = 0.10f),
                                shape = shape
                            )
                            .clickable { onPick(mode) }
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = iconPainter(mode, currentStyle),
                            contentDescription = titleOf(mode),
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        BasicText(
                            text = titleOf(mode),
                            style = TextStyle(
                                color = textColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = descOf(mode),
                            style = TextStyle(
                                color = subColor,
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                textAlign = TextAlign.Center
                            ),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (rowModes.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun titleOf(mode: AppIconMode): String = when (mode) {
    AppIconMode.FOLLOW -> "自动"
    AppIconMode.WATCH -> "手表适配版"
    AppIconMode.AI -> "AI 自绘版"
    AppIconMode.MIMUX -> "MIMUX 经典版"
}

private fun descOf(mode: AppIconMode): String = when (mode) {
    AppIconMode.FOLLOW -> "跟随当前界面风格自动切换应用图标"
    AppIconMode.WATCH -> "蓝色渐变圆角方块\n取自手表版关于页图标"
    AppIconMode.AI -> "紫粉蓝渐变圆形\n取自 AI 版关于页图标"
    AppIconMode.MIMUX -> "主色渐变圆角方块\n取自 MIMUX 关于页图标"
}

@Composable
private fun iconPainter(mode: AppIconMode, style: UiStyle): Painter {
    val res = when (mode) {
        AppIconMode.WATCH -> R.mipmap.ic_launcher_watch
        AppIconMode.AI -> R.mipmap.ic_launcher_ai
        AppIconMode.MIMUX -> R.mipmap.ic_launcher_mimux
        AppIconMode.FOLLOW -> when (style) {
            UiStyle.WATCH -> R.mipmap.ic_launcher_watch
            UiStyle.AI -> R.mipmap.ic_launcher_ai
            UiStyle.MIUIX -> R.mipmap.ic_launcher_mimux
        }
    }
    return painterResource(res)
}
