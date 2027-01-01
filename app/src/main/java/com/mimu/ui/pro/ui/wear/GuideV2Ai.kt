package com.mimu.ui.pro.ui.wear

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.ui.GUIDE_V2_STEPS
import com.mimu.ui.pro.ui.GuideV2EnsurePermissions

/**
 * AI 自绘版设置向导（2026-12-31 彻底重写）。
 * 完全手绘：扁平无阴影卡片 + 左侧紫蓝渐变竖条 + 大号半透明步骤数字 + 扁平胶囊按钮。
 */
@Composable
fun GuideV2AiScreen(a: MainActivity, onDone: () -> Unit) {
    var step by remember { mutableStateOf(0) }
    val last = step == GUIDE_V2_STEPS.lastIndex
    val cur = GUIDE_V2_STEPS[step]

    LaunchedEffect(step) { GuideV2EnsurePermissions(a, step) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp)
            .padding(top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1f))
            BasicText(
                text = "${step + 1}/${GUIDE_V2_STEPS.size}",
                style = TextStyle(fontSize = 10.sp, color = WC.sub)
            )
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(WC.cardHi)
                    .clickable(onClick = onDone)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                BasicText(
                    text = "跳过",
                    style = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = WC.text)
                )
            }
        }

        // 细进度条：随步骤平滑换色
        Row(
            Modifier.fillMaxWidth().height(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GUIDE_V2_STEPS.indices.forEach { i ->
                val segColor by animateColorAsState(
                    targetValue = when {
                        i == step -> WC.accent
                        i < step -> WC.accent.copy(alpha = 0.50f)
                        else -> WC.cardHi
                    },
                    animationSpec = tween(240),
                    label = "aiGuideSeg$i"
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

        val shape = RoundedCornerShape(18.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(shape)
                .background(WC.card)
                .border(0.5.dp, WC.sep, shape)
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(Brush.verticalGradient(listOf(WC.purple, WC.accent)))
            )
            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f).fillMaxHeight(),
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
                label = "aiGuideCard"
            ) { s ->
                val item = GUIDE_V2_STEPS[s]
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        BasicText(
                            text = item.eyebrow,
                            style = TextStyle(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = WC.accent
                            )
                        )
                        Spacer(Modifier.weight(1f))
                        BasicText(
                            text = "0${s + 1}",
                            style = TextStyle(
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                color = WC.accent.copy(alpha = 0.22f)
                            )
                        )
                    }
                    BasicText(
                        text = item.title,
                        maxLines = 1,
                        style = TextStyle(
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WC.text
                        )
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        text = item.desc,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            fontSize = 10.5.sp,
                            lineHeight = 14.5.sp,
                            color = WC.sub
                        )
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(WC.accent.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 2.5.dp)
                    ) {
                        BasicText(
                            text = item.target,
                            style = TextStyle(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = WC.accent
                            )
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
                Box(Modifier.weight(0.78f)) {
                    AiCapsule(
                        text = "上一步",
                        primary = false,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { step-- }
                    )
                }
            }
            Box(Modifier.weight(1f)) {
                AiCapsule(
                    text = if (last) "完成" else "下一步",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { if (last) onDone() else step++ }
                )
            }
        }
    }
}
