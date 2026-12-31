package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.CloudAnnouncement

/**
 * CloudAnnouncementHost —— 云端实时公告浮层（2026-12-31 美化重做）。
 *
 * 公告来自 update.json，MainActivity 在前台每 20 秒刷新一次；
 * 云端正文变化会产生新身份并立即重新弹出。点「知道了」只静音当前这一条。
 *
 * 美化要点：
 * - 使用全屏遮罩 + 完全不透明的卡片底色（主题 surface 带透明度，直接铺会透出底下的设置向导文字，
 *   造成“公告和页面内容重叠”的观感）；
 * - 顶部图标徽章 + 标题 + 可滚动正文 + 更新时间层次清晰；
 * - 限制在 184×224dp 表盘内完整显示，正文过长时仅在正文区域滚动。
 */
@Composable
fun CloudAnnouncementHost(ctx: Context) {
    val notice = CloudAnnouncement.current.value ?: return
    val seen = CloudAnnouncement.dismissedId.value
    if (notice.text.isBlank() || notice.id == seen) return
    val themeId = ThemeCenter.currentId(ctx)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(ctx) }
    val cardBg = theme.surface.copy(alpha = 1f)
    val cardShape = RoundedCornerShape(22.dp)

    Dialog(
        onDismissRequest = { CloudAnnouncement.dismiss(ctx, notice) },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        // 全屏遮罩：彻底压住底下的设置向导/页面，不再出现文字重叠或透底
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(cardBg)
                    .border(1.dp, theme.primary.copy(alpha = 0.22f), cardShape)
                    .padding(horizontal = 12.dp, vertical = 11.dp)
            ) {
                // 顶部：渐变徽章 + 云端公告 / 标题
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(theme.primary, theme.primary.copy(alpha = 0.66f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(Modifier.size(18.dp)) {
                            val w = size.width
                            val h = size.height
                            // 简洁的公告喇叭图形
                            val body = androidx.compose.ui.graphics.Path().apply {
                                moveTo(w * 0.08f, h * 0.38f)
                                lineTo(w * 0.36f, h * 0.38f)
                                lineTo(w * 0.82f, h * 0.14f)
                                lineTo(w * 0.82f, h * 0.86f)
                                lineTo(w * 0.36f, h * 0.62f)
                                lineTo(w * 0.08f, h * 0.62f)
                                close()
                            }
                            drawPath(body, Color.White.copy(alpha = 0.95f))
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.95f),
                                topLeft = Offset(w * 0.20f, h * 0.62f),
                                size = Size(w * 0.16f, h * 0.26f),
                                cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                            )
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            text = "云端公告",
                            style = TextStyle(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.primary
                            ),
                            maxLines = 1
                        )
                        Spacer(Modifier.height(1.dp))
                        BasicText(
                            text = notice.title,
                            style = TextStyle(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = theme.onSurface
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(theme.onSurface.copy(alpha = 0.08f))
                )
                Spacer(Modifier.height(8.dp))

                // 正文：仅在正文区域滚动，避免撑出表盘
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 84.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    BasicText(
                        text = notice.text,
                        modifier = Modifier.fillMaxWidth(),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            lineHeight = 16.5.sp,
                            color = theme.onSurface.copy(alpha = 0.82f),
                            textAlign = TextAlign.Start
                        )
                    )
                }

                if (notice.updatedAt.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        text = "更新于 ${notice.updatedAt}",
                        style = TextStyle(
                            fontSize = 9.sp,
                            color = theme.onSurface.copy(alpha = 0.42f)
                        ),
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(9.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(33.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(theme.primary, theme.primary.copy(alpha = 0.82f))
                            )
                        )
                        .clickable { CloudAnnouncement.dismiss(ctx, notice) },
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "知道了",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
