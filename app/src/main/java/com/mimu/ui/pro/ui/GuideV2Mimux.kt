package com.mimu.ui.pro.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.ui.design.LiquidCard
import com.mimu.ui.pro.ui.design.MxChoice
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * MIMUX 风格设置向导（2026-12-31 彻底重写）。
 * 使用 MIMUX 官方卡片、文本与按钮组件；顶栏 + 分段进度 + 单张主卡 + 双按钮。
 */
@Composable
fun GuideV2MimuxScreen(a: MainActivity, onDone: () -> Unit) {
    val c = MiuixTheme.colorScheme
    var step by remember { mutableStateOf(0) }
    val last = step == GUIDE_V2_STEPS.lastIndex
    val cur = GUIDE_V2_STEPS[step]

    LaunchedEffect(step) { GuideV2EnsurePermissions(a, step) }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = GuideV2Info.DISPLAY_NAME,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = c.onSurface
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.primary.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${step + 1} / ${GUIDE_V2_STEPS.size}",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.primary
                )
            }
            Spacer(Modifier.width(6.dp))
            MxChoice(
                text = "跳过",
                selected = false,
                modifier = Modifier.width(46.dp),
                onClick = onDone
            )
        }

        // 分段进度：官方主色填充当前段，已过段半透明
        Row(
            Modifier.fillMaxWidth().height(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GUIDE_V2_STEPS.indices.forEach { i ->
                val segColor by animateColorAsState(
                    targetValue = when {
                        i == step -> c.primary
                        i < step -> c.primary.copy(alpha = 0.55f)
                        else -> c.onSurface.copy(alpha = 0.12f)
                    },
                    animationSpec = tween(240),
                    label = "mimuxSegColor$i"
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(segColor)
                )
            }
        }

        LiquidCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
            AnimatedContent(
                targetState = step,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val forward = targetState > initialState
                    (
                        slideInHorizontally(tween(240)) { w -> if (forward) w / 5 else -w / 5 } +
                            fadeIn(tween(220))
                    ) togetherWith (
                        slideOutHorizontally(tween(160)) { w -> if (forward) -w / 5 else w / 5 } +
                            fadeOut(tween(140))
                    )
                },
                label = "mimuxGuideStep"
            ) { s ->
                val item = GUIDE_V2_STEPS[s]
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = item.eyebrow,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.primary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.desc,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = c.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = item.target,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.primary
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
                MxChoice(
                    text = "上一步",
                    selected = false,
                    modifier = Modifier.weight(0.8f),
                    onClick = { step-- }
                )
            }
            MxChoice(
                text = if (last) "完成" else "下一步",
                selected = true,
                modifier = Modifier.weight(1f),
                onClick = { if (last) onDone() else step++ }
            )
        }
    }
}
