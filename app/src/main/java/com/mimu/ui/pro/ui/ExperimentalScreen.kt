package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter

/**
 * ExperimentalScreen —— 设置里的「实验性」合集页（2026-12-18）。
 *
 * 2027-01-01：
 *   · 应用内市场选项卡删除，市场 / 提交到市场 / 我的投稿 三个入口全部收进本页；
 *   · 打开任意一个市场入口前必须输入特定密码（与开发者选项同一把密码锁）；
 *   · 版式取 ThemeCenter 当前主题，三套界面共用同一份实现。
 */
@Composable
fun ExperimentalScreen(a: Context, onOpen: (String) -> Unit) {
    val themeId = ThemeCenter.currentId(a)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(a) }
    var gateTarget by remember { mutableStateOf<String?>(null) }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(12.dp))

            ExpItem(
                title = "SystemUI 增强",
                summary = "从零实现的液态镜面 · 下拉面板 · 音量 · 亮度",
                theme = theme,
                onClick = { onOpen(ROUTE_SYSTEMUI_ENHANCE) }
            )

            // 主题中心
            ExpItem(
                title = "主题中心",
                summary = "选一套皮 · 全局换色与背景",
                theme = theme,
                onClick = { onOpen("theme-center") }
            )

            // 计步步数改写
            ExpItem(
                title = "步数改写",
                summary = "改写计步应用最近七天的记录",
                theme = theme,
                onClick = { onOpen("walk-steps") }
            )

            // ── 市场功能区（全部需要密码） ──
            BasicText(
                text = "市场（需要密码）",
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 6.dp),
                style = TextStyle(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = theme.onSurface.copy(alpha = 0.55f)
                )
            )
            ExpItem(
                title = "市场",
                summary = "应用 · 主题 · 用户上传 · 输入密码后打开",
                theme = theme,
                onClick = { gateTarget = "market" }
            )
            ExpItem(
                title = "提交到市场",
                summary = "把你的作品提交审核 · 输入密码后打开",
                theme = theme,
                onClick = { gateTarget = MARKET_SUBMIT_ROUTE }
            )
            ExpItem(
                title = "我的投稿",
                summary = "查看投稿审核进度 · 输入密码后打开",
                theme = theme,
                onClick = { gateTarget = MARKET_MINE_ROUTE }
            )

            Spacer(Modifier.height(72.dp))
        }

        val target = gateTarget
        if (target != null) {
            MarketPasswordGate(
                theme = theme,
                target = target,
                onCancel = { gateTarget = null },
                onUnlocked = {
                    gateTarget = null
                    onOpen(target)
                }
            )
        }
    }
}

/**
 * 实验性市场入口的密码门：输入正确密码才放行到目标页面。
 * 密码校验复用开发者选项的 SHA256 密码，不在界面或日志里展示明文。
 */
@Composable
private fun MarketPasswordGate(
    theme: ThemeCenter.Theme,
    target: String,
    onCancel: () -> Unit,
    onUnlocked: () -> Unit
) {
    var pwd by remember(target) { mutableStateOf("") }
    var err by remember(target) { mutableStateOf("") }

    fun submit() {
        if (isDevPassword(pwd)) {
            onUnlocked()
        } else {
            err = "密码不正确，请重试"
        }
    }

    val title = when (target) {
        "market" -> "打开市场"
        MARKET_SUBMIT_ROUTE -> "提交到市场"
        MARKET_MINE_ROUTE -> "我的投稿"
        else -> "需要密码"
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(theme.surface.copy(alpha = 1f))
                .border(1.dp, theme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            BasicText(
                text = "需要密码",
                style = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = theme.onSurface
                )
            )
            Spacer(Modifier.height(3.dp))
            BasicText(
                text = "$title · 需要输入特定密码",
                style = TextStyle(
                    fontSize = 11.sp,
                    color = theme.onSurface.copy(alpha = 0.58f)
                )
            )
            Spacer(Modifier.height(10.dp))

            BasicTextField(
                value = pwd,
                onValueChange = {
                    pwd = it
                    err = ""
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 14.sp,
                    color = theme.onSurface
                ),
                cursorBrush = SolidColor(theme.primary),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                decorationBox = { inner ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(theme.background)
                            .border(1.dp, theme.onSurface.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (pwd.isEmpty()) {
                            BasicText(
                                text = "输入密码",
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    color = theme.onSurface.copy(alpha = 0.35f)
                                )
                            )
                        }
                        inner()
                    }
                }
            )

            if (err.isNotEmpty()) {
                Spacer(Modifier.height(5.dp))
                BasicText(
                    text = err,
                    style = TextStyle(fontSize = 10.5.sp, color = theme.primary)
                )
            }
            Spacer(Modifier.height(11.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GateButton(
                    text = "取消",
                    primary = false,
                    theme = theme,
                    modifier = Modifier.weight(0.8f),
                    onClick = onCancel
                )
                GateButton(
                    text = "确认",
                    primary = true,
                    theme = theme,
                    modifier = Modifier.weight(1f),
                    onClick = { submit() }
                )
            }
        }
    }
}

@Composable
private fun GateButton(
    text: String,
    primary: Boolean,
    theme: ThemeCenter.Theme,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "gateButtonPress"
    )
    Box(
        modifier
            .height(36.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) theme.primary else theme.onSurface.copy(alpha = 0.08f))
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (primary) androidx.compose.ui.graphics.Color.White else theme.onSurface
            )
        )
    }
}

/** 一枚带开关的实验项（整行可点，跟随主题）。 */
@Composable
private fun ExpToggleItem(
    title: String,
    summary: String,
    checked: Boolean,
    theme: ThemeCenter.Theme,
    onToggle: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "experimentalItemPress"
    )
    val track by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt()),
        label = "experimentalSwitchTrack"
    )
    val knobX by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt()),
        label = "experimentalSwitchKnob"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clip(RoundedCornerShape(14.dp))
            .background(theme.surface)
            .clickable(
                interactionSource = source,
                indication = null,
                onClick = onToggle
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = title,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = summary,
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = theme.onSurface.copy(alpha = 0.62f)
                    )
                )
            }
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier
                    .width(42.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        androidx.compose.ui.graphics.lerp(
                            theme.onSurface.copy(alpha = 0.18f), theme.primary, track
                        )
                    )
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .offset(x = knobX)
                        .size(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(theme.surface)
                )
            }
        }
    }
}

/** 一枚实验项卡片（跟随主题）。 */
@Composable
private fun ExpItem(
    title: String,
    summary: String,
    theme: ThemeCenter.Theme,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "experimentalRowPress"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(theme.surface)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = title,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = summary,
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = theme.onSurface.copy(alpha = 0.62f)
                    )
                )
            }
            BasicText(
                text = "›",
                style = TextStyle(fontSize = 16.sp, color = theme.onSurface.copy(alpha = 0.5f))
            )
        }
    }
}
