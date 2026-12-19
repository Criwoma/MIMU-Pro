package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.center.ThemeCenter
import androidx.compose.runtime.LaunchedEffect

/**
 * GuideScreen —— 应用使用向导（2026-12-19 重做：纯 Compose 自适应布局）。
 *
 * ★ 为什么重做：
 *   旧版用 Canvas 按固定 dp 坐标手画浮空盘、助手和气泡，是按「1dp≈1px」的
 *   448dp 高度估的；真机表盘只有约 184×224dp（还要被顶栏吃掉 46dp），
 *   cardTop 50dp + cardBottom 108dp 几乎把卡片高度压成 0，三行条目全部
 *   溢出压到顶部标签 / 底部按钮上，看起来就是「一片混乱」。
 *   现在全部交给 Compose 的 Column/Row + weight 排版，任何高度都不会叠字。
 *
 * ★ 结构：顶部步骤标题 + 跳过 → 中间功能盘（三行定位高亮）→ 底部上一步/下一步。
 *   仍然保留「功能盘 + 定位高亮」的讲解形式，但去掉固定像素和重叠的装饰动画。
 */
private data class GuideStep(
    val title: String,
    val page: String,
    val rows: List<String>,
    val targetRow: Int,
    val hint: String
)

private val GUIDE_STEPS = listOf(
    GuideStep(
        title = "三套界面",
        page = "设置",
        rows = listOf("应用更新", "外观与动效", "使用向导"),
        targetRow = 1,
        hint = "在这里切换 MIMUX / 手表版 / AI 版，功能完全一致"
    ),
    GuideStep(
        title = "权限更简单",
        page = "权限",
        rows = listOf("Root 授权", "悬浮窗", "无需无障碍"),
        targetRow = 1,
        hint = "只需 Root 与悬浮窗，权限窗由模块自动接管"
    ),
    GuideStep(
        title = "侧边栏",
        page = "侧边栏",
        rows = listOf("启用侧边栏", "把手位置", "应用白名单"),
        targetRow = 0,
        hint = "先打开侧边栏，白名单里挑要挂的应用"
    ),
    GuideStep(
        title = "市场与投稿",
        page = "主题市场",
        rows = listOf("搜索 · 分类", "列表 · 安装", "投稿 · 我的"),
        targetRow = 1,
        hint = "只投 APK 安装包，下载后直接安装"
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

    Column(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // 顶部：步骤标题 + 进度 + 跳过
        Row(
            Modifier.fillMaxWidth().height(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = cur.title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.onSurface
                )
            )
            BasicText(
                text = "${step + 1}/${GUIDE_STEPS.size}",
                style = TextStyle(fontSize = 10.sp, color = theme.primary)
            )
            Spacer(Modifier.width(6.dp))
            GuidePill(
                text = "跳过",
                background = theme.surface,
                textColor = theme.onSurface.copy(alpha = 0.72f),
                fontSize = 10.sp,
                modifier = Modifier.width(40.dp).fillMaxHeight(),
                onClick = { onDone() }
            )
        }

        // 中间功能盘：weight(1f) 吃满剩余高度，任何屏幕高度都不会把内容挤出卡片
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(theme.surface)
                .border(1.dp, theme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                repeat(3) { i ->
                    if (i > 0) Spacer(Modifier.width(3.dp))
                    Box(
                        Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(theme.onSurface.copy(alpha = 0.18f + i * 0.04f))
                    )
                }
                Spacer(Modifier.width(6.dp))
                BasicText(
                    text = cur.page,
                    maxLines = 1,
                    style = TextStyle(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.onSurface.copy(alpha = 0.66f)
                    )
                )
            }

            Spacer(Modifier.height(3.dp))

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                cur.rows.forEachIndexed { i, label ->
                    val focused = i == cur.targetRow
                    val rowShape = RoundedCornerShape(8.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(18.dp)
                            .clip(rowShape)
                            .background(
                                if (focused) theme.primary.copy(alpha = 0.14f)
                                else theme.onSurface.copy(alpha = 0.045f)
                            )
                            .then(
                                if (focused) Modifier.border(1.dp, theme.primary, rowShape)
                                else Modifier
                            )
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(
                                    if (focused) theme.primary
                                    else theme.onSurface.copy(alpha = 0.25f)
                                )
                        )
                        Spacer(Modifier.width(5.dp))
                        BasicText(
                            text = label,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontSize = 10.5.sp,
                                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (focused) theme.primary
                                else theme.onSurface.copy(alpha = 0.75f)
                            )
                        )
                        if (focused) {
                            BasicText(
                                text = "在这里",
                                maxLines = 1,
                                style = TextStyle(fontSize = 8.sp, color = theme.primary)
                            )
                        } else {
                            BasicText(
                                text = "›",
                                maxLines = 1,
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    color = theme.onSurface.copy(alpha = 0.30f)
                                )
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            BasicText(
                text = cur.hint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontSize = 8.5.sp,
                    lineHeight = 10.5.sp,
                    color = theme.onSurface.copy(alpha = 0.62f)
                )
            )
        }

        // 底部：上一步 / 下一步（或开始使用）
        Row(
            Modifier.fillMaxWidth().height(28.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (step > 0) {
                GuidePill(
                    text = "上一步",
                    background = theme.surface,
                    textColor = theme.onSurface.copy(alpha = 0.72f),
                    fontSize = 11.5.sp,
                    modifier = Modifier.weight(0.8f).fillMaxHeight(),
                    onClick = { step-- }
                )
            }
            GuidePill(
                text = if (last) "开始使用" else "下一步",
                background = theme.primary,
                textColor = Color.White,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { if (last) onDone() else step++ }
            )
        }
    }
}

/** 紧凑胶囊按钮：28dp 高也保持完整圆角与按压缩放反馈。 */
@Composable
private fun GuidePill(
    text: String,
    background: Color,
    textColor: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = if (pressed) 0.96f else 1f
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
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