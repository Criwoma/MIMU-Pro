package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.WalkSteps

/**
 * WalkStepsScreen —— 计步步数改写（实验）。
 *
 * ★ 为什么做成独立页而不是塞进设置列表：
 *   这是一个"有副作用的开关"，需要把代价写在明面上（会覆盖计步应用自己的记录），
 *   塞在列表里只剩一行摘要，容易误触。
 *
 * ★ 改完不会立刻生效：真正写入发生在计步应用下次启动时（注入代码在它的
 *   onCreate 里写）。所以这里的提示必须说清"打开计步应用后生效"，不能写成"已生效"。
 */
@Composable
fun WalkStepsScreen(a: Context) {
    val theme = remember { ThemeCenter.current(a) }
    var cur by remember { mutableStateOf(WalkSteps.current()) }
    // 自定义输入：初始填当前设定，方便在原来的数上微调
    var custom by remember { mutableStateOf(if (WalkSteps.current() > 0) WalkSteps.current().toString() else "") }

    val presets = listOf(5000, 8888, 12000)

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
            Spacer(Modifier.height(14.dp))
            BasicText(
                text = if (cur > 0) "当前设定：$cur 步" else "当前：未启用",
                style = TextStyle(
                    fontSize = 13.sp,
                    color = theme.onSurface.copy(alpha = 0.62f)
                )
            )
            Spacer(Modifier.height(10.dp))

            // 说明卡：把副作用讲清楚
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(theme.surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicText(
                    text = "会把计步应用（步数）里最近七天的记录整体改写成设定值，" +
                        "目标步数保持不变，所以圆环的完成度会跟着变。\n" +
                        "写入发生在计步应用启动的那一刻：设好后打开它才会看到新数字。\n" +
                        "原始记录不会被备份，请自行确认是否要这样改。",
                    style = TextStyle(
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = theme.onSurface.copy(alpha = 0.82f)
                    )
                )
            }

            Spacer(Modifier.height(14.dp))
            // ── 自定义 ──
            // 手表上打字本来就费劲，所以这里只收"纯数字"：
            // 数字键盘、单行、最多 6 位，其余字符直接丢掉，
            // 不会出现负数或空值这种要到提交时才报错的情况。
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(theme.surface)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = custom,
                        onValueChange = { t ->
                            custom = t.filter { it.isDigit() }.take(6)
                        },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 15.sp, color = theme.onSurface),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        cursorBrush = SolidColor(theme.primary),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (custom.isEmpty()) {
                                BasicText(
                                    text = "输入步数",
                                    style = TextStyle(
                                        fontSize = 15.sp,
                                        color = theme.onSurface.copy(alpha = 0.35f)
                                    )
                                )
                            }
                            inner()
                        }
                    )
                }
                Btn(
                    text = "应用",
                    bg = theme.primary,
                    fg = Color.White,
                    modifier = Modifier.width(78.dp)
                ) {
                    val v = custom.toIntOrNull() ?: 0
                    if (v > 0) {
                        WalkSteps.set(v)
                        cur = v
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            presets.forEach { v ->
                Btn(
                    text = "$v 步",
                    bg = if (cur == v) theme.primary else theme.surface,
                    fg = if (cur == v) Color.White else theme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    WalkSteps.set(v)
                    cur = v
                }
                Spacer(Modifier.height(8.dp))
            }

            Btn(
                text = "关闭改写",
                bg = theme.surface,
                fg = theme.onSurface.copy(alpha = 0.75f),
                modifier = Modifier.fillMaxWidth()
            ) {
                WalkSteps.set(0)
                cur = 0
            }

            Spacer(Modifier.height(10.dp))
            BasicText(
                text = "需要把「步数」应用纳入模块生效范围后才会生效。",
                style = TextStyle(
                    fontSize = 11.5.sp,
                    color = theme.onSurface.copy(alpha = 0.5f)
                )
            )
            // ★ 底部留 64dp：手表版的返回圆钮固定在底部居中，
            //   不留这段会被它压住最后一行（截图确认过）。
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun Btn(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "walkBtn"
    )
    Box(
        modifier
            .height(38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(19.dp))
            .background(bg)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg),
            maxLines = 1
        )
    }
}
