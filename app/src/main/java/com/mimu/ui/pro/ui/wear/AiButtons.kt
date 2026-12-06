package com.mimu.ui.pro.ui.wear

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * AiButtons —— AI 自绘版的按钮 + 页脚小注（2026-12-06 重做）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么单独开一个文件，而不是继续用 WearUi.kt 里的 WButton
 * ══════════════════════════════════════════════════════════════════════
 *  WButton 是 44dp / 14dp 圆角 / 通栏的大按钮 —— 那是"表单式"的尺寸：
 *  一屏里放两个就开始挤，放三个就变成一面按钮墙。
 *  这块屏只有 368×448，一次要放"开始 / 暂停 / 复位 + 四个预设"，
 *  大按钮根本排不下。
 *
 *  所以 AI 版换成胶囊：**34dp 高 / 17dp 圆角（正好半径=半高）/ 按压 0.97·140ms**。
 *  胶囊比矩形"轻"，同样的面积看起来更像一个动作而不是一块区域；
 *  而 34dp 又保住了手指点得中（比 Material 的 32dp 小按钮好按）。
 *
 *  ★ 为什么不引 Material3 那套三样式（filled / tonal / outlined）：
 *    使用者在 AI 版上否掉的正是"三种按钮各有各的底色、摆在一起像三个层级"。
 *    iOS 的做法相反：只有**主 / 次**两档，主档有色，次档只是"更浅的底"，
 *    层级靠位置和留白表达，不靠颜色堆。这里照这个原则做两档。
 *
 *  ★ 注释里反复出现的"克制"指两件事：
 *    ① 圆角半径不超过高度的一半（胶囊已经是极限，再大就成"药丸气泡"）；
 *    ② 动效只有按压缩放这一种，时长 140ms —— 比 Material 的 200ms 短，
 *       手表上点一下必须立刻有回执，等 200ms 会被误认成"没点上"。
 */

/**
 * 胶囊按钮。
 *
 * @param primary 主档（有色底 + 白字）/ 次档（浅底 + 正文色）。
 * @param danger  仅用于"会改变系统状态"的动作（重启界面等），红字淡底。
 * @param enabled 关掉时只做视觉变浅，不响应点击（避免"点了没反应"的错觉）。
 * @param modifier 默认撑满宽度；并排时传入 `Modifier.weight(1f)` 即可。
 */
@Composable
fun AiCapsule(
    text: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    primary: Boolean = true,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> WC.cardHi.copy(alpha = 0.55f)
        danger -> WC.red.copy(alpha = 0.14f)
        primary -> WC.accent
        else -> WC.cardHi
    }
    val fg = when {
        !enabled -> WC.sub.copy(alpha = 0.70f)
        danger -> WC.red
        primary -> Color.White
        else -> WC.text
    }

    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        // 0.97 是"按下去一点"，不是"陷进去"：再小就像按钮在往屏幕里掉
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = 140),
        label = "aiCapsulePress"
    )

    Box(
        modifier
            .height(34.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(17.dp))
            .background(bg)
            .clickable(
                interactionSource = src,
                indication = null,      // 自己画按压反馈，不要再叠一层水波纹
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg),
            maxLines = 1
        )
    }
}

/**
 * 页脚小注：「界面参考 iOS 设计原则」。
 *
 * ★ 为什么要把这句写在界面上：
 *   这一版借的是 iOS 的**原则**（克制的圆角、克制的动效、清晰的层级），
 *   不是像素级复刻；不注明的话，看到胶囊和分段控件的人会以为是在模仿外观，
 *   而实际上这里连字体、间距、图标都是自己的。写一句，省掉一轮解释。
 *
 * 字号 10sp + 次要色：它是"说明"，不是"内容" —— 小到不抢视线，但足够看清。
 */
@Composable
fun AiIosNote(modifier: Modifier = Modifier) {
    BasicText(
        text = "界面参考 iOS 设计原则",
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
        style = TextStyle(fontSize = 10.sp, color = WC.sub, textAlign = TextAlign.Center)
    )
}
