package com.mimu.ui.pro.ui.wear

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Text
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.ui.GUIDE_V2_STEPS
import com.mimu.ui.pro.ui.GuideV2EnsurePermissions

/**
 * 手表适配版设置向导（2026-12-31 彻底重写）。
 * 与 MIMUX / AI 完全不同：圆形进度环 + Wear M3 官方 Card / 按钮 + 纵向紧凑布局。
 */
@Composable
fun GuideV2WatchScreen(a: MainActivity, onDone: () -> Unit) {
    var step by remember { mutableStateOf(0) }
    val last = step == GUIDE_V2_STEPS.lastIndex
    val cur = GUIDE_V2_STEPS[step]

    LaunchedEffect(step) { GuideV2EnsurePermissions(a, step) }
    val accentColor = WM3.accent
    val trackColor = WM3.cardHigh
    val progress by animateFloatAsState(
        targetValue = (step + 1f) / GUIDE_V2_STEPS.size,
        animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
        label = "watchGuideProgress"
    )
    val ringSweep = 360f * progress

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1f))
            Text(
                text = "跳过",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = WM3.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onDone)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(44.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 3.5.dp.toPx()
                    val inset = sw / 2f
                    drawArc(
                        color = trackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = sw, cap = StrokeCap.Round),
                        topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                        size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw)
                    )
                    drawArc(
                        color = accentColor,
                        startAngle = -90f,
                        sweepAngle = ringSweep,
                        useCenter = false,
                        style = Stroke(width = sw, cap = StrokeCap.Round),
                        topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                        size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw)
                    )
                }
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        fadeIn(tween(220)) togetherWith fadeOut(tween(130))
                    },
                    label = "watchGuideCount"
                ) { s ->
                    Text(
                        text = "${s + 1}/${GUIDE_V2_STEPS.size}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = WM3.title
                    )
                }
            }
            Spacer(Modifier.width(11.dp))
            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val forward = targetState > initialState
                    (
                        slideInHorizontally(tween(240)) { w -> if (forward) w / 4 else -w / 4 } +
                            fadeIn(tween(220))
                    ) togetherWith (
                        slideOutHorizontally(tween(150)) { w -> if (forward) -w / 4 else w / 4 } +
                            fadeOut(tween(130))
                    )
                },
                label = "watchGuideTitle"
            ) { s ->
                val item = GUIDE_V2_STEPS[s]
                Column {
                    Text(
                        text = item.eyebrow,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = WM3.accent
                    )
                    Text(
                        text = item.title,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = WM3.title,
                        maxLines = 1
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp),
            colors = CardDefaults.cardColors(containerColor = WM3.card, contentColor = WM3.title)
        ) {
            AnimatedContent(
                targetState = step,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val forward = targetState > initialState
                    (
                        slideInHorizontally(tween(240)) { w -> if (forward) w / 5 else -w / 5 } +
                            fadeIn(tween(220))
                    ) togetherWith (
                        slideOutHorizontally(tween(150)) { w -> if (forward) -w / 5 else w / 5 } +
                            fadeOut(tween(130))
                    )
                },
                label = "watchGuideCard"
            ) { s ->
                val item = GUIDE_V2_STEPS[s]
                Column(Modifier.fillMaxSize()) {
                    Text(
                        text = item.desc,
                        fontSize = 12.sp,
                        lineHeight = 16.5.sp,
                        color = WM3.sub
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(WM3.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = item.target,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = WM3.accent,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (step > 0) {
                Box(Modifier.weight(0.8f)) {
                    WM3Button(text = "上一步", primary = false) { step-- }
                }
            }
            Box(Modifier.weight(1f)) {
                WM3Button(text = if (last) "完成" else "下一步") {
                    if (last) onDone() else step++
                }
            }
        }
    }
}
