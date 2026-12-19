package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.center.ThemeCenter

/**
 * GuideScreen —— 应用使用向导（2026-12-19 重做第二版）。
 *
 * ★ 为什么再次重做：
 *   第一版用固定像素 Canvas，212dp 高度被算成溢出；第二版虽然不重叠了，
 *   但把三行假列表塞进卡片后下半截全是空白，看起来简陋又阴间。
 *   这一版改成：顶部进度点 + 跳过 → 中间一张带主题色渐变的圆角卡
 *   （渐变图标 + 大标题 + 两行说明 + 定位标签）→ 底部上一步/下一步。
 *   所有尺寸用 BoxWithConstraints 判断紧凑模式，184×224dp 表盘和
 *   被顶栏占掉 46dp 的界面都能完整显示、不重叠、不留大块空白。
 */
private data class GuideStep(
    val title: String,
    val desc: String,
    val target: String
)

private val GUIDE_STEPS = listOf(
    GuideStep(
        title = "三套界面",
        desc = "MIMUX、手表版、AI 版三套界面功能一致，可随时在外观与动效里切换",
        target = "设置 · 外观与动效"
    ),
    GuideStep(
        title = "权限更简单",
        desc = "只需 Root 与悬浮窗；权限确认窗已由模块直接接管，不需要无障碍服务",
        target = "设置 · 权限窗"
    ),
    GuideStep(
        title = "侧边栏",
        desc = "先在侧边栏打开总开关，再去应用白名单里挑选要挂到侧边的应用",
        target = "设置 · 侧边栏"
    ),
    GuideStep(
        title = "市场与投稿",
        desc = "市场只接收 APK 安装包，下载完成后直接安装；不再支持链接投稿",
        target = "市场 · 投稿"
    )
)

@Composable
fun GuideScreen(a: Context, onDone: () -> Unit) {
    val theme = remember { ThemeCenter.current(a) }
    var step by remember { mutableStateOf(0) }
    val last = step == GUIDE_STEPS.lastIndex
    val cur = GUIDE_STEPS[step]

    // 权限步骤：进入时自动检测一次（运行时权限 + 悬浮窗），不再检查无障碍。
    LaunchedEffect(step) {
        if (step == 1) (a as? MainActivity)?.ensurePermissions()
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        // 184×224dp 表盘去掉 12~16dp 边距后余量很小；被顶栏占掉 46dp 时更紧
        val compact = maxHeight < 200.dp
        val hPad = if (compact) 10.dp else 12.dp
        val vPad = if (compact) 5.dp else 8.dp
        val gap = if (compact) 3.dp else 5.dp

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = hPad, vertical = vPad),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            // 顶部：进度点 + 跳过
            Row(
                Modifier.fillMaxWidth().height(if (compact) 20.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GUIDE_STEPS.indices.forEach { i ->
                        val active = i == step
                        Box(
                            Modifier
                                .width(if (active) 16.dp else 6.dp)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) theme.primary
                                    else theme.onSurface.copy(alpha = 0.18f)
                                )
                        )
                    }
                }
                BasicText(
                    text = "${step + 1}/${GUIDE_STEPS.size}",
                    style = TextStyle(fontSize = 9.5.sp, color = theme.onSurface.copy(alpha = 0.45f))
                )
                Spacer(Modifier.width(6.dp))
                GuidePill(
                    text = "跳过",
                    background = theme.surface,
                    textColor = theme.onSurface.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                    modifier = Modifier.width(42.dp).fillMaxHeight(),
                    onClick = { onDone() }
                )
            }

            // 中间主卡：带主题色渐变和图标，内容居中，不再有半张卡片空白
            val cardShape = RoundedCornerShape(20.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(cardShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                theme.primary.copy(alpha = if (compact) 0.16f else 0.20f),
                                theme.surface,
                                theme.surface
                            )
                        )
                    )
                    .border(1.dp, theme.primary.copy(alpha = 0.12f), cardShape)
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val tile = if (compact) 36.dp else 46.dp
                    Box(
                        Modifier
                            .size(tile)
                            .clip(RoundedCornerShape(if (compact) 12.dp else 15.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        theme.primary,
                                        theme.primary.copy(alpha = 0.72f)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawStepGlyph(step, Color.White)
                        }
                    }
                    Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                    BasicText(
                        text = cur.title,
                        maxLines = 1,
                        style = TextStyle(
                            fontSize = if (compact) 14.5.sp else 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = theme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    )
                    Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
                    BasicText(
                        text = cur.desc,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            fontSize = if (compact) 9.sp else 10.sp,
                            lineHeight = if (compact) 12.sp else 13.5.sp,
                            color = theme.onSurface.copy(alpha = 0.64f),
                            textAlign = TextAlign.Center
                        )
                    )
                    Spacer(Modifier.height(if (compact) 5.dp else 7.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(theme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 2.5.dp)
                    ) {
                        BasicText(
                            text = cur.target,
                            maxLines = 1,
                            style = TextStyle(
                                fontSize = if (compact) 8.5.sp else 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = theme.primary
                            )
                        )
                    }
                }
            }

            // 底部：上一步 / 下一步（或开始使用）
            Row(
                Modifier.fillMaxWidth().height(if (compact) 26.dp else 30.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (step > 0) {
                    GuidePill(
                        text = "上一步",
                        background = theme.surface,
                        textColor = theme.onSurface.copy(alpha = 0.72f),
                        fontSize = if (compact) 11.sp else 12.sp,
                        modifier = Modifier.weight(0.8f).fillMaxHeight(),
                        onClick = { step-- }
                    )
                }
                GuidePill(
                    text = if (last) "开始使用" else "下一步",
                    background = theme.primary,
                    textColor = Color.White,
                    fontSize = if (compact) 11.5.sp else 12.5.sp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { if (last) onDone() else step++ }
                )
            }
        }
    }
}

/** 每一步的白色小图标（画在主题色渐变方块里）。坐标按画布尺寸的百分比算，不依赖固定像素。 */
private fun DrawScope.drawStepGlyph(step: Int, color: Color) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h / 2f
    val sw = w * 0.075f
    val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (step) {
        0 -> {
            // 三张叠放的界面卡片
            val r = CornerRadius(w * 0.10f, w * 0.10f)
            drawRoundRect(
                color.copy(alpha = 0.42f),
                topLeft = Offset(cx - w * 0.24f, cy - h * 0.26f),
                size = Size(w * 0.42f, h * 0.30f),
                cornerRadius = r
            )
            drawRoundRect(
                color.copy(alpha = 0.68f),
                topLeft = Offset(cx - w * 0.12f, cy - h * 0.12f),
                size = Size(w * 0.38f, h * 0.28f),
                cornerRadius = r
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(cx - w * 0.26f, cy + h * 0.02f),
                size = Size(w * 0.44f, h * 0.28f),
                cornerRadius = r
            )
        }
        1 -> {
            // 盾牌 + 对勾
            val path = Path().apply {
                moveTo(cx, cy - h * 0.29f)
                lineTo(cx + w * 0.24f, cy - h * 0.17f)
                lineTo(cx + w * 0.24f, cy + h * 0.04f)
                quadraticBezierTo(cx + w * 0.22f, cy + h * 0.23f, cx, cy + h * 0.31f)
                quadraticBezierTo(cx - w * 0.22f, cy + h * 0.23f, cx - w * 0.24f, cy + h * 0.04f)
                lineTo(cx - w * 0.24f, cy - h * 0.17f)
                close()
            }
            drawPath(path, color.copy(alpha = 0.22f))
            drawPath(path, color, style = stroke)
            drawLine(color, Offset(cx - w * 0.11f, cy), Offset(cx - w * 0.02f, cy + h * 0.09f), sw, StrokeCap.Round)
            drawLine(color, Offset(cx - w * 0.02f, cy + h * 0.09f), Offset(cx + w * 0.12f, cy - h * 0.08f), sw, StrokeCap.Round)
        }
        2 -> {
            // 屏幕 + 右侧边栏把手
            val r = CornerRadius(w * 0.10f, w * 0.10f)
            drawRoundRect(
                color.copy(alpha = 0.20f),
                topLeft = Offset(cx - w * 0.28f, cy - h * 0.25f),
                size = Size(w * 0.56f, h * 0.50f),
                cornerRadius = r
            )
            drawRoundRect(
                color,
                topLeft = Offset(cx - w * 0.28f, cy - h * 0.25f),
                size = Size(w * 0.56f, h * 0.50f),
                cornerRadius = r,
                style = Stroke(width = sw)
            )
            drawLine(color, Offset(cx + w * 0.10f, cy - h * 0.20f), Offset(cx + w * 0.10f, cy + h * 0.20f), sw, StrokeCap.Round)
            drawRoundRect(
                color,
                topLeft = Offset(cx + w * 0.15f, cy - h * 0.045f),
                size = Size(w * 0.065f, h * 0.09f),
                cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
            )
        }
        else -> {
            // 安装包：底部盒子 + 向下箭头
            val r = CornerRadius(w * 0.10f, w * 0.10f)
            drawRoundRect(
                color.copy(alpha = 0.22f),
                topLeft = Offset(cx - w * 0.26f, cy - h * 0.06f),
                size = Size(w * 0.52f, h * 0.32f),
                cornerRadius = r
            )
            drawRoundRect(
                color,
                topLeft = Offset(cx - w * 0.26f, cy - h * 0.06f),
                size = Size(w * 0.52f, h * 0.32f),
                cornerRadius = r,
                style = stroke
            )
            drawLine(color, Offset(cx, cy - h * 0.27f), Offset(cx, cy + h * 0.10f), sw, StrokeCap.Round)
            drawLine(color, Offset(cx - w * 0.10f, cy + h * 0.00f), Offset(cx, cy + h * 0.10f), sw, StrokeCap.Round)
            drawLine(color, Offset(cx + w * 0.10f, cy + h * 0.00f), Offset(cx, cy + h * 0.10f), sw, StrokeCap.Round)
        }
    }
}

/** 紧凑胶囊按钮：带按压缩放反馈。 */
@Composable
private fun GuidePill(
    text: String,
    background: Color,
    textColor: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = if (pressed) 0.96f else 1f
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(15.dp))
            .background(background)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(
                fontSize = fontSize,
                fontWeight = FontWeight.Medium,
                color = textColor
            )
        )
    }
}