package com.mimu.ui.pro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Apple Watch「活动」三环风格的加载指示器 —— **确定进度版**。
 *
 * ★ 为什么改成确定进度（上一版的坑）：
 *   上一版是 `rememberInfiniteTransition` + `RepeatMode.Restart`，每 900ms 从 1 硬跳回 0。
 *   而加载层只存在 1.1 秒 —— 使用者看到的永远是「转了一小半 → 突然消失」，
 *   读起来像"卡住了然后被掐掉"，这正是"加载态不可用"的直接原因。
 *
 *   现在整段加载只有**一次** 0 → 1 的填充：三环依次追上、同时填满，然后交给外层淡出。
 *   「填满」是一个有终点的动作，使用者能预期它在什么时候结束 —— 这比永动机诚实。
 *
 * 画法不变：Canvas 直接画，不依赖图片资源，任意分辨率都不糊。
 * 每环有独立相位（错开 12% 行程），所以是「一环接一环地追」，不是三环并排一起长。
 */
@Composable
fun WatchRings(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Int = 96,
    ringWidth: Int = 9,
    gap: Int = 4
) {
    val ringColors = listOf(
        Color(0xFFFA114F),   // 红 —— 活动
        Color(0xFFA6FF00),   // 绿 —— 锻炼
        Color(0xFF00E5FF)    // 青 —— 站立
    )

    Canvas(modifier.size(size.dp)) {
        val stroke = ringWidth.dp.toPx()
        val gapPx = gap.dp.toPx()
        val p = progress.coerceIn(0f, 1f)

        ringColors.forEachIndexed { i, color ->
            // 第 i 环向内缩 (stroke + gap) * i，保证环之间留出干净的缝隙
            val inset = (stroke + gapPx) * i + stroke / 2f
            val diameter = this.size.minDimension - inset * 2f
            if (diameter <= 0f) return@forEachIndexed

            val topLeft = Offset(
                (this.size.width - diameter) / 2f,
                (this.size.height - diameter) / 2f
            )
            val arcSize = Size(diameter, diameter)

            // 轨道：同色 18% 透明度，交代「这一圈能填满到哪」
            drawArc(
                color = color.copy(alpha = 0.18f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )

            // 每环错开 12% 行程：外环先动，内环最后追上。
            // 0.76 = 1 - 2*0.12，保证三环在 progress=1 时同时填满。
            val lead = i * 0.12f
            val local = ((p - lead) / 0.76f).coerceIn(0f, 1f)
            val sweep = 360f * local
            if (sweep > 0.5f) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
    }
}
