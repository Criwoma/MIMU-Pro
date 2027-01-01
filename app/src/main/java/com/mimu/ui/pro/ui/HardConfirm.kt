package com.mimu.ui.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/**
 * 危险操作 10 秒硬确认弹窗（2027-01-01）。
 *
 * 用于「关闭安全提醒」、开启激进档位、开启快充加速等可能造成硬件风险的操作：
 *   · 打开后确认按钮先锁定 10 秒，每秒倒数，倒计时结束才能确认；
 *   · 弹窗期间返回键、点外部都不关闭，必须明确点「取消」或等满 10 秒后点确认；
 *   · 配色由调用方传入，适配 MIMUX / 手表适配 / AI 自绘三套风格。
 */
@Composable
fun HardConfirmDialog(
    title: String,
    message: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String = "确认关闭",
    cancelLabel: String = "取消",
    accent: Color = Color(0xFFE53935),
    background: Color = Color(0xFF1B1F27),
    onBackground: Color = Color.White,
    secondaryText: Color = Color(0xFFBEC4D0),
) {
    var remaining by remember(title, message) { mutableStateOf(10) }
    LaunchedEffect(title, message) {
        remaining = 10
        while (remaining > 0) {
            delay(1000L)
            remaining -= 1
        }
    }
    Dialog(
        onDismissRequest = { /* 硬控：返回键 / 点击外部都不关闭 */ },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(background)
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                BasicText(
                    text = "危险操作",
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = title,
                    style = TextStyle(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = onBackground
                    )
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = message,
                    style = TextStyle(
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        color = secondaryText
                    )
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(secondaryText.copy(alpha = 0.16f))
                            .clickable { onCancel() },
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = cancelLabel,
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = onBackground
                            )
                        )
                    }
                    val ready = remaining <= 0
                    Box(
                        Modifier
                            .weight(1.25f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (ready) accent else accent.copy(alpha = 0.35f))
                            .clickable(enabled = ready) { if (ready) onConfirm() },
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = if (ready) confirmLabel else "$confirmLabel（${remaining}s）",
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = if (remaining > 0) "请等待 ${remaining} 秒后再次确认，或点取消放弃操作。" else "已满 10 秒，可以确认或取消。",
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        color = secondaryText.copy(alpha = 0.75f)
                    )
                )
            }
        }
    }
}
