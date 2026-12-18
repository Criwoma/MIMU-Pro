package com.mimu.ui.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mimu.ui.pro.center.ThemeCenter

/**
 * RootDeniedDialog —— 没有 Root / 未授予 Root 时的启动拦截弹窗。
 *
 * ★ 为什么做成不可取消：
 *   本应用（性能选择、灵动通知、侧边栏、系统设置注入…）的核心能力都要写系统节点
 *   或注入系统进程，没有 root 就只是个空壳。以前「没有 root 也能浏览、功能静默失败」
 *   的体验很糟 —— 界面看起来能用，点下去什么都不发生。
 *   现在启动即检测，没 root 直接弹窗说清「无法使用」，只留「重新检测」和「退出应用」。
 *
 * ★ 不依赖 miuix / material 主题：弹窗可能出现在任何一套界面风格之上，
 *   配色统一取 [ThemeCenter] 当前主题，三套界面看到的都是同一张弹窗。
 */
@Composable
fun RootDeniedDialog(
    reason: String,
    onRetry: () -> Unit,
    onExit: () -> Unit
) {
    val ctx = LocalContext.current
    val theme = remember { ThemeCenter.current(ctx) }

    Dialog(
        onDismissRequest = { /* 不可取消：必须授权或退出 */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(theme.surface)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 警示圆标：主色浅底 + 感叹号
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(theme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = "!",
                    style = TextStyle(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.primary
                    )
                )
            }
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = "未进行 Root · 无法使用",
                style = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.onSurface,
                    // ★ textAlign 必须写在 style 里：BasicText 没有这个参数
                    textAlign = TextAlign.Center
                )
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = "检测到本机没有 Root 权限，或尚未允许 MIMU Pro 使用 Root。\n" +
                        "请先在 Root 管理器中为 MIMU Pro 授权，再点「重新检测」。",
                style = TextStyle(
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = theme.onSurface.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center
                )
            )
            if (reason.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = reason,
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp,
                        color = theme.onSurface.copy(alpha = 0.5f),
                        textAlign = TextAlign.Center
                    )
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 退出应用
                Box(
                    Modifier
                        .weight(0.8f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(theme.onSurface.copy(alpha = 0.08f))
                        .clickable(onClick = onExit),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "退出应用",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = theme.onSurface.copy(alpha = 0.78f)
                        ),
                        maxLines = 1
                    )
                }
                // 重新检测一次 root
                Box(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(theme.primary)
                        .clickable(onClick = onRetry),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "重新检测",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
