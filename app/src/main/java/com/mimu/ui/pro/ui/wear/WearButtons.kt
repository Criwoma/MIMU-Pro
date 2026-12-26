package com.mimu.ui.pro.ui.wear

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.mimu.ui.pro.ui.watch.LocalWatchDark

/**
 * WearButtons —— 手表版的**胶囊按钮**（2026-12-06 新增）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么再做一个按钮（既然 WearM3.kt 里已经有 MD3 的 Button）
 * ══════════════════════════════════════════════════════════════════════
 *  使用者明确不要 MD3 那套按钮：它的高度（官方 32~40dp 的最小按钮配上
 *  labelLarge 的行高）在这块屏上显得"胖"，而且它自带 ripple —— 深色卡片
 *  上一按就是一片白光，和这套 watchOS 式的深灰行完全不搭。
 *
 *  所以这里手搓一枚更小、更安静的胶囊：
 *
 *    · 高度 34dp / 圆角 17dp（正圆胶囊）—— 34dp 是"手指点得准"和
 *      "两列按钮放得下"之间的平衡点；再矮就点不中，再高就一屏放不下两行。
 *    · 按下缩放 0.97、140ms —— 只有形变、没有涟漪：
 *      缩法比涟漪更"物理"（像真的按下去一块塑料），而且不会在深色底上闪光。
 *    · 只有两种底：主（蓝底白字）和次（深灰/浅灰底）。
 *      两种就够表达"主要动作 / 次要动作"，三种以上在这块屏上没有意义。
 *
 *  ★ 为什么不用 `androidx.wear.compose.material.Button`（M2）：它固定 48dp 高、
 *    自带 MaterialTheme 的形状令牌，改高度只能靠改局部密度，反而更绕。
 */

// ── 色板：和 WM3 / 首页同源，跟随 LocalWatchDark 明暗 ──────────────────

/** 主按钮底：深色稍亮一档的蓝（OLED 黑底上太饱和的蓝会发暗）。 */
private val CapsulePrimary: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFF3F8CFF) else Color(0xFF0A84FF)

/**
 * 次按钮底。
 *
 * ★ 2026-12-06：浅色取值从 #E8EEF7 压深到 #DCE6F5。
 *   原来那个色和浅色背景（#F2F4F8）只差一档明度，截图里"提交到市场 / 我的投稿"
 *   看着像两行没有按钮的纯文字 —— 次要按钮可以不抢眼，但不能看不出是个按钮。
 */
private val CapsuleSecondary: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFF272D3A) else Color(0xFFDCE6F5)

/** 次按钮字色。 */
private val CapsuleSecondaryText: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFFDDE4EF) else Color(0xFF1A1F28)

/**
 * 手表版胶囊按钮。
 *
 * @param text     按钮文字（一屏放不下就省略号，不会把按钮撑宽）
 * @param primary  true = 主操作（蓝底白字）；false = 次要操作（灰底浅字）
 * @param enabled  false 时整体压成半透明，且不再响应点击
 * @param modifier 由调用方决定宽度（`fillMaxWidth()` 或 `weight(1f)`）
 */
@Composable
internal fun WearCapsuleButton(
    text: String,
    primary: Boolean = true,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // 按压反馈：只有形变，没有涟漪（见文件头注释）
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        // 2026-12-20 统一：与全局按钮共用 UiMotion.press()（120ms 强 ease-out）
        animationSpec = com.mimu.ui.pro.ui.UiMotion.press(),
        label = "capsulePress"
    )

    val container = when {
        !enabled -> (if (primary) CapsulePrimary else CapsuleSecondary).copy(alpha = 0.55f)
        primary -> CapsulePrimary
        else -> CapsuleSecondary
    }
    val content = when {
        !enabled -> (if (primary) Color.White else CapsuleSecondaryText).copy(alpha = 0.65f)
        primary -> Color.White
        else -> CapsuleSecondaryText
    }

    Box(
        modifier
            .height(34.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(17.dp))
            .background(container)
            .clickable(
                interactionSource = src,
                // 显式给 null：去掉 Material 的涟漪（深色底上会闪一片白光）
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption1,
            color = content,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 一组"二选一"胶囊（秒表 / 倒计时这种切换用）。
 *
 * ★ 为什么不用分段控件：Wear 没有官方分段控件，而两个胶囊并排已经能表达
 *   "当前在哪一页"（选中的那个是蓝底），而且每个都能单独点中、热区够大。
 */
@Composable
internal fun WearCapsuleTabs(
    left: String,
    right: String,
    selectedLeft: Boolean,
    onLeft: () -> Unit,
    onRight: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        WearCapsuleButton(
            text = left,
            primary = selectedLeft,
            modifier = Modifier.weight(1f),
            onClick = onLeft
        )
        WearCapsuleButton(
            text = right,
            primary = !selectedLeft,
            modifier = Modifier.weight(1f),
            onClick = onRight
        )
    }
}

