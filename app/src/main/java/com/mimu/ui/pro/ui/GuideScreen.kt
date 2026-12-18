package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.center.ThemeCenter
import kotlinx.coroutines.delay

/**
 * GuideScreen —— 应用使用向导（2026-12-18 第三版：浮空助手 + 定位讲解）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么改成这一版
 * ══════════════════════════════════════════════════════════════════════
 *  上一版把「上一步 / 下一步 / 标题 / 提示」全部铺在页面上，像一页说明文档，
 *  助手也只是固定在功能盘右下角，缺少「浮空助手主动来找你讲」的感觉。
 *  需求是：
 *    · 整套向导做成浮空形态：一块浮空功能盘 + 浮空助手 + 浮空气泡 + 浮空按钮；
 *    · 打开（首次）时助手默认出现在**屏幕正中**，短暂停顿后飞到功能盘右下角，
 *      落定后才开始气泡讲解；
 *    · 步骤切换时助手**不再移动**，只有定位高亮与讲解词变化；
 *    · 「上一步 / 下一步」做成一排悬浮胶囊按钮，并新增「跳过」；
 *    · 底部主按钮上仍保留虚拟手指循环点按引导。
 *
 *  ★ 权限步骤（第 2 步）进入时自动检测一次权限，缺什么就直接拉起系统默认授权窗口
 *    （见 MainActivity.ensurePermissions）。启动时也会自动检查一次，两处同一套逻辑。
 *  ★ 颜色取 [ThemeCenter] 当前主题，三套界面打开向导都是同一套观感、只随主题换色。
 */
private data class GuideStep(
    val title: String,      // 顶部浮空步骤标签里的标题
    val page: String,       // 功能盘窗口标题（定位到的功能页）
    val rows: List<String>, // 功能盘里的三行条目
    val targetRow: Int,     // 定位到第几行（0 起）
    val bubble: String      // 浮空助手在右下角的讲解词
)

private val GUIDE_STEPS = listOf(
    GuideStep(
        title = "三套界面",
        page = "设置",
        rows = listOf("应用更新", "外观与动效", "使用向导"),
        targetRow = 1,
        bubble = "在这里切换三套界面，功能完全一致"
    ),
    GuideStep(
        title = "两项权限",
        page = "权限",
        rows = listOf("Root 授权", "无障碍服务", "悬浮窗"),
        targetRow = 1,
        bubble = "无障碍与 root 都要开，缺了会自动弹授权窗"
    ),
    GuideStep(
        title = "侧边栏",
        page = "侧边栏",
        rows = listOf("启用侧边栏", "把手位置", "应用白名单"),
        targetRow = 0,
        bubble = "先打开侧边栏，白名单里挑要挂的应用"
    ),
    GuideStep(
        title = "市场与投稿",
        page = "主题市场",
        rows = listOf("搜索 · 分类", "列表 · 安装", "投稿 · 我的"),
        targetRow = 1,
        bubble = "点列表里的安装，下载完直接应用"
    )
)

/** 手指配色（暖肤色，和主题色区分开，不至于看成界面按钮的一部分）。 */
private val FingerSkin = Color(0xFFFFD7B5)
private val FingerShade = Color(0xFFE8B28A)
private val FingerNail = Color(0xFFFFF3E8)

@Composable
fun GuideScreen(a: Context, onDone: () -> Unit) {
    val theme = remember { ThemeCenter.current(a) }
    var step by remember { mutableStateOf(0) }
    val last = step == GUIDE_STEPS.lastIndex

    // ★ 权限步骤：进入时自动检测一次；缺运行时权限就弹系统默认对话框，
    //   缺悬浮窗 / 无障碍就直接拉起系统对应的授权页（与启动时的自动检查同一套逻辑）。
    LaunchedEffect(step) {
        if (step == 1) {
            (a as? MainActivity)?.ensurePermissions()
        }
    }

    // 入场动画：0 = 助手停在屏幕正中，1 = 已飞到功能盘右下角。
    // ★ 只在进入向导时跑一次；切步骤时不重播（助手位置保持不变）。
    val flight = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(420)
        flight.animateTo(1f, animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing))
    }
    val flyP by flight.asState()

    // 常驻动效：准星外圈扩散（pulse）与助手呼吸（breathe），只改大小不动位置
    val inf = rememberInfiniteTransition(label = "guideIdle")
    val pulse by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )
    val breathe by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()

        // 底部悬浮按钮排的几何位置（给虚拟手指定位用）
        val padH = with(density) { 16.dp.toPx() }
        val gap = with(density) { 8.dp.toPx() }
        val bottomPad = with(density) { 14.dp.toPx() }
        val pillH = with(density) { 34.dp.toPx() }
        val total = wPx - padH * 2
        val hasPrev = step > 0
        val nextCenterX = if (!hasPrev) {
            padH + total / 2f
        } else {
            val usable = total - gap
            val prevW = usable * 0.8f / 1.8f
            val nextW = usable * 1f / 1.8f
            padH + prevW + gap + nextW / 2f
        }
        val nextCenterY = hPx - bottomPad - pillH / 2f

        val cur = GUIDE_STEPS[step]
        val measurer = rememberTextMeasurer()

        // 功能盘（浮空卡片）的矩形
        val cardLeft = with(density) { 14.dp.toPx() }
        val cardRight = wPx - with(density) { 14.dp.toPx() }
        val cardTop = with(density) { 50.dp.toPx() }
        val cardBottom = hPx - with(density) { 108.dp.toPx() }

        // 助手停靠点（功能盘右下角）与入场起点（屏幕正中）
        val robotR = with(density) { 18.dp.toPx() }
        val dockCx = cardRight - robotR - with(density) { 4.dp.toPx() }
        val dockCy = cardBottom - robotR - with(density) { 4.dp.toPx() }
        val startCx = wPx / 2f
        val startCy = hPx * 0.46f
        // 二次贝塞尔：控制点偏右上，飞出一条自然的弧线
        val ctrlCx = wPx * 0.76f
        val ctrlCy = hPx * 0.30f

        // 气泡文字排版（宽度固定为停靠后助手左侧的可用宽度）
        val bubblePadH = with(density) { 9.dp.toPx() }
        val bubblePadV = with(density) { 6.dp.toPx() }
        val bubbleRight = dockCx - robotR - with(density) { 9.dp.toPx() }
        val bubbleMaxW = (bubbleRight - with(density) { 14.dp.toPx() } - bubblePadH * 2)
            .toInt().coerceAtLeast(60)
        val bubbleLayout = remember(cur.bubble, bubbleMaxW) {
            measurer.measure(
                text = cur.bubble,
                style = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp, color = theme.onSurface),
                constraints = Constraints(maxWidth = bubbleMaxW)
            )
        }
        val bubbleW = bubbleLayout.size.width + bubblePadH * 2
        val bubbleH = bubbleLayout.size.height + bubblePadV * 2
        val bubbleLeft = (bubbleRight - bubbleW).coerceAtLeast(with(density) { 8.dp.toPx() })
        val bubbleTop = dockCy - robotR - bubbleH - with(density) { 8.dp.toPx() }
        val bubbleAlpha = ((flyP - 0.86f) / 0.14f).coerceIn(0f, 1f)

        // 主画布：浮空功能盘 + 定位高亮 + 连线 + 气泡 + 助手
        Canvas(Modifier.fillMaxSize()) {
            drawFloatingGuide(
                cur = cur,
                primary = theme.primary,
                onSurface = theme.onSurface,
                surface = theme.surface,
                cardLeft = cardLeft,
                cardRight = cardRight,
                cardTop = cardTop,
                cardBottom = cardBottom,
                robotR = robotR,
                startCx = startCx,
                startCy = startCy,
                dockCx = dockCx,
                dockCy = dockCy,
                ctrlCx = ctrlCx,
                ctrlCy = ctrlCy,
                flyP = flyP,
                bubbleLayout = bubbleLayout,
                bubbleLeft = bubbleLeft,
                bubbleTop = bubbleTop,
                bubbleW = bubbleW,
                bubbleH = bubbleH,
                bubblePadH = bubblePadH,
                bubblePadV = bubblePadV,
                bubbleAlpha = bubbleAlpha,
                measurer = measurer,
                pulse = pulse,
                breathe = breathe
            )
        }

        // 顶部浮空标签：步骤标题 + 进度（左）
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, top = 12.dp)
                .shadow(8.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(theme.surface)
                .border(1.dp, theme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BasicText(
                text = cur.title,
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.onSurface
                )
            )
            BasicText(
                text = "${step + 1}/${GUIDE_STEPS.size}",
                style = TextStyle(fontSize = 10.5.sp, color = theme.primary)
            )
        }

        // 顶部浮空「跳过」（右）
        FloatingPill(
            text = "跳过",
            background = theme.surface,
            textColor = theme.onSurface.copy(alpha = 0.72f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 16.dp, top = 12.dp),
            onClick = { onDone() }
        )

        // 底部悬浮按钮排：上一步 / 下一步（或开始使用）
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (hasPrev) {
                FloatingPill(
                    text = "上一步",
                    background = theme.surface,
                    textColor = theme.onSurface.copy(alpha = 0.72f),
                    modifier = Modifier.weight(0.8f),
                    onClick = { step-- }
                )
            }
            FloatingPill(
                text = if (last) "开始使用" else "下一步",
                background = theme.primary,
                textColor = Color.White,
                modifier = Modifier.weight(1f),
                onClick = { if (last) onDone() else step++ }
            )
        }

        // 虚拟手指：等助手落定后出现，循环点按右下角的主按钮
        if (flyP >= 0.9f) {
            FingerGuide(
                tip = Offset(nextCenterX, nextCenterY),
                primary = theme.primary,
                alpha = ((flyP - 0.9f) / 0.1f).coerceIn(0f, 1f),
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * 浮空向导主画面。
 *
 * 坐标全部用调用方算好的像素值：
 *   · 功能盘是圆角浮空卡片（投影用两层错位半透明圆角矩形近似，省掉真模糊）；
 *   · 目标行高亮 + 脉冲准星 = 定位点；
 *   · 助手从屏幕正中沿二次贝塞尔弧线飞到功能盘右下角（flyP 0→1），落定后不再移动；
 *   · 虚线从助手连到定位点，气泡在助手左侧讲解。
 */
private fun DrawScope.drawFloatingGuide(
    cur: GuideStep,
    primary: Color,
    onSurface: Color,
    surface: Color,
    cardLeft: Float,
    cardRight: Float,
    cardTop: Float,
    cardBottom: Float,
    robotR: Float,
    startCx: Float,
    startCy: Float,
    dockCx: Float,
    dockCy: Float,
    ctrlCx: Float,
    ctrlCy: Float,
    flyP: Float,
    bubbleLayout: TextLayoutResult,
    bubbleLeft: Float,
    bubbleTop: Float,
    bubbleW: Float,
    bubbleH: Float,
    bubblePadH: Float,
    bubblePadV: Float,
    bubbleAlpha: Float,
    measurer: TextMeasurer,
    pulse: Float,
    breathe: Float
) {
    val dp = 1.dp.toPx()

    // ── 浮空功能盘（卡片 + 两层近似投影） ─────────────────────
    val cardW = cardRight - cardLeft
    val cardH = cardBottom - cardTop
    val cardRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
    // 投影（越靠下越淡）
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.10f),
        topLeft = Offset(cardLeft + 1f * dp, cardTop + 6f * dp),
        size = Size(cardW, cardH),
        cornerRadius = cardRadius
    )
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.06f),
        topLeft = Offset(cardLeft, cardTop + 12f * dp),
        size = Size(cardW, cardH),
        cornerRadius = cardRadius
    )
    // 卡片本体
    drawRoundRect(
        color = surface,
        topLeft = Offset(cardLeft, cardTop),
        size = Size(cardW, cardH),
        cornerRadius = cardRadius
    )
    drawRoundRect(
        color = onSurface.copy(alpha = 0.10f),
        topLeft = Offset(cardLeft, cardTop),
        size = Size(cardW, cardH),
        cornerRadius = cardRadius,
        style = Stroke(width = 1f * dp)
    )

    // 窗口标题栏：三个小圆点 + 功能页标题
    val headCy = cardTop + 17.dp.toPx()
    listOf(0.18f, 0.14f, 0.10f).forEachIndexed { i, a ->
        drawCircle(
            color = onSurface.copy(alpha = a),
            radius = 2.2.dp.toPx(),
            center = Offset(cardLeft + 16.dp.toPx() + i * 8.dp.toPx(), headCy)
        )
    }
    drawText(
        textMeasurer = measurer,
        text = cur.page,
        topLeft = Offset(cardLeft + 46.dp.toPx(), headCy - 7.5.dp.toPx()),
        style = TextStyle(
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = onSurface.copy(alpha = 0.72f)
        )
    )

    // 三行功能条目
    val rowsTop = cardTop + 34.dp.toPx()
    // 底部给助手留出停靠的高度
    val rowsBottom = cardBottom - 44.dp.toPx()
    val gap = 6.dp.toPx()
    val rowH = ((rowsBottom - rowsTop - gap * (cur.rows.size - 1)) / cur.rows.size)
        .coerceIn(22.dp.toPx(), 34.dp.toPx())
    val rowLeft = cardLeft + 10.dp.toPx()
    val rowRight = cardRight - 10.dp.toPx()

    // 定位点（目标行右侧准星中心），虚线指到这里
    var anchor = Offset(rowRight - 14.dp.toPx(), rowsTop + rowH / 2f)

    cur.rows.forEachIndexed { i, label ->
        val top = rowsTop + i * (rowH + gap)
        val centerY = top + rowH / 2f
        val focused = i == cur.targetRow

        if (focused) {
            drawRoundRect(
                color = primary.copy(alpha = 0.13f),
                topLeft = Offset(rowLeft, top),
                size = Size(rowRight - rowLeft, rowH),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )
            drawRoundRect(
                color = primary,
                topLeft = Offset(rowLeft, top),
                size = Size(rowRight - rowLeft, rowH),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                style = Stroke(width = 1.6.dp.toPx())
            )
            val cx = rowRight - 14.dp.toPx()
            anchor = Offset(cx, centerY)
            // 准星：内外两圈，外圈随脉冲扩散
            val ringR = 5.dp.toPx() + 6.dp.toPx() * pulse
            drawCircle(
                color = primary.copy(alpha = (1f - pulse) * 0.5f),
                radius = ringR,
                center = anchor,
                style = Stroke(width = 1.3.dp.toPx())
            )
            drawCircle(
                color = primary,
                radius = 5.dp.toPx(),
                center = anchor,
                style = Stroke(width = 1.6.dp.toPx())
            )
            drawCircle(color = primary, radius = 1.8.dp.toPx(), center = anchor)
        } else {
            drawRoundRect(
                color = onSurface.copy(alpha = 0.045f),
                topLeft = Offset(rowLeft, top),
                size = Size(rowRight - rowLeft, rowH),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )
        }

        drawCircle(
            color = if (focused) primary.copy(alpha = 0.85f) else onSurface.copy(alpha = 0.22f),
            radius = 3.dp.toPx(),
            center = Offset(rowLeft + 14.dp.toPx(), centerY)
        )
        drawText(
            textMeasurer = measurer,
            text = label,
            topLeft = Offset(rowLeft + 26.dp.toPx(), centerY - 7.5.dp.toPx()),
            style = TextStyle(
                fontSize = 12.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (focused) primary else onSurface.copy(alpha = 0.72f)
            )
        )
        if (!focused) {
            drawText(
                textMeasurer = measurer,
                text = "›",
                topLeft = Offset(rowRight - 18.dp.toPx(), centerY - 8.dp.toPx()),
                style = TextStyle(fontSize = 13.sp, color = onSurface.copy(alpha = 0.30f))
            )
        }
    }

    // ── 助手位置：二次贝塞尔，p=0 屏幕正中 → p=1 功能盘右下角 ──
    val oneMinus = 1f - flyP
    val robotCx = oneMinus * oneMinus * startCx + 2f * oneMinus * flyP * ctrlCx + flyP * flyP * dockCx
    val robotCy = oneMinus * oneMinus * startCy + 2f * oneMinus * flyP * ctrlCy + flyP * flyP * dockCy
    val flying = flyP < 0.999f

    // 落定后：虚线 + 箭头 + 气泡
    if (!flying) {
        val from = Offset(robotCx - robotR * 0.74f, robotCy - robotR * 0.74f)
        drawLine(
            color = primary.copy(alpha = 0.55f),
            start = from,
            end = anchor,
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f),
            cap = StrokeCap.Round
        )
        val dx = anchor.x - from.x
        val dy = anchor.y - from.y
        val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        val ux = dx / len
        val uy = dy / len
        val head = 7.dp.toPx()
        val wing = 4.dp.toPx()
        drawLine(
            color = primary,
            start = Offset(anchor.x - ux * head - uy * wing, anchor.y - uy * head + ux * wing),
            end = anchor,
            strokeWidth = 1.5.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = primary,
            start = Offset(anchor.x - ux * head + uy * wing, anchor.y - uy * head - ux * wing),
            end = anchor,
            strokeWidth = 1.5.dp.toPx(),
            cap = StrokeCap.Round
        )

        // 气泡（助手左侧）
        if (bubbleAlpha > 0.01f) {
            drawRoundRect(
                color = primary.copy(alpha = 0.10f * bubbleAlpha),
                topLeft = Offset(bubbleLeft, bubbleTop),
                size = Size(bubbleW, bubbleH),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
            )
            drawRoundRect(
                color = primary.copy(alpha = 0.38f * bubbleAlpha),
                topLeft = Offset(bubbleLeft, bubbleTop),
                size = Size(bubbleW, bubbleH),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                style = Stroke(width = 1f * dp)
            )
            drawText(
                textLayoutResult = bubbleLayout,
                topLeft = Offset(bubbleLeft + bubblePadH, bubbleTop + bubblePadV),
                alpha = bubbleAlpha
            )
        }
    }

    // 助手本体：入场时有轻微前倾；落定后仅呼吸缩放
    val tilt = if (flying) kotlin.math.sin(flyP * Math.PI.toFloat()) * -12f else 0f
    val scale = if (flying) 1.06f else 1f + 0.025f * breathe
    rotate(degrees = tilt, pivot = Offset(robotCx, robotCy)) {
        drawRobot(
            cx = robotCx,
            cy = robotCy,
            r = robotR * scale,
            primary = primary,
            antennaGlow = breathe
        )
    }
}

/**
 * 机器人「小助手」：外圈柔光 + 圆机身 + 天线 + 面罩 + 眼睛 + 微笑。
 *
 * ★ 只在入场时从屏幕正中飞到右下角停靠点；停靠后位置固定不变，
 *   只有呼吸缩放与天线闪烁。
 */
private fun DrawScope.drawRobot(
    cx: Float,
    cy: Float,
    r: Float,
    primary: Color,
    antennaGlow: Float
) {
    // 外圈柔光：让圆球像"浮"在背景上
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(primary.copy(alpha = 0.30f), primary.copy(alpha = 0f)),
            center = Offset(cx, cy),
            radius = r * 2.0f
        ),
        radius = r * 2.0f,
        center = Offset(cx, cy)
    )
    // 机身圆
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color.White, primary.copy(alpha = 0.92f)),
            start = Offset(cx - r, cy - r),
            end = Offset(cx + r, cy + r)
        ),
        radius = r,
        center = Offset(cx, cy)
    )
    // 天线
    drawLine(
        color = Color.White,
        start = Offset(cx, cy - r * 0.92f),
        end = Offset(cx, cy - r * 1.28f),
        strokeWidth = r * 0.10f,
        cap = StrokeCap.Round
    )
    // 天线顶端：随呼吸发光
    drawCircle(
        color = primary.copy(alpha = 0.25f + 0.35f * antennaGlow),
        radius = r * 0.24f,
        center = Offset(cx, cy - r * 1.34f)
    )
    drawCircle(color = Color.White, radius = r * 0.12f, center = Offset(cx, cy - r * 1.34f))
    // 两侧耳机点
    drawCircle(color = Color.White.copy(alpha = 0.9f), radius = r * 0.10f, center = Offset(cx - r * 0.98f, cy))
    drawCircle(color = Color.White.copy(alpha = 0.9f), radius = r * 0.10f, center = Offset(cx + r * 0.98f, cy))
    // 面罩底（浅主色，托住五官）
    val faceW = r * 1.34f
    val faceH = r * 0.96f
    drawRoundRect(
        color = primary.copy(alpha = 0.16f),
        topLeft = Offset(cx - faceW / 2f, cy - faceH / 2f + r * 0.06f),
        size = Size(faceW, faceH),
        cornerRadius = CornerRadius(r * 0.34f, r * 0.34f)
    )
    // 眼睛
    drawCircle(color = primary, radius = r * 0.115f, center = Offset(cx - r * 0.30f, cy - r * 0.04f))
    drawCircle(color = primary, radius = r * 0.115f, center = Offset(cx + r * 0.30f, cy - r * 0.04f))
    // 微笑弧
    drawArc(
        color = primary,
        startAngle = 20f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(cx - r * 0.26f, cy + r * 0.04f),
        size = Size(r * 0.52f, r * 0.32f),
        style = Stroke(width = r * 0.09f, cap = StrokeCap.Round)
    )
}

/**
 * 虚拟手指：等助手落定后出现，循环点按底部的主按钮（tip 由调用方按按钮几何位置算好）。
 *
 * ★ 独立 Canvas 叠在最上层，不消费触摸事件：它只负责"指给你看"，
 *   真正点击仍由使用者自己完成。
 */
@Composable
private fun FingerGuide(
    tip: Offset,
    primary: Color,
    alpha: Float,
    modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "guideFinger")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tapPhase"
    )
    Canvas(modifier) {
        // 按下 / 抬起：0 → 1（按下）→ 0
        val contact = when {
            phase < 0.22f -> phase / 0.22f
            phase < 0.42f -> 1f
            phase < 0.66f -> 1f - (phase - 0.42f) / 0.24f
            else -> 0f
        }
        if (phase in 0.22f..0.58f) {
            val ripple = ((phase - 0.22f) / 0.36f).coerceIn(0f, 1f)
            val rr = 8.dp.toPx() + 18.dp.toPx() * ripple
            drawCircle(
                color = primary.copy(alpha = (1f - ripple) * 0.45f * alpha),
                radius = rr,
                center = tip,
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = primary.copy(alpha = (1f - ripple) * 0.14f * alpha),
                radius = rr * 0.72f,
                center = tip
            )
        }
        val dy = (-9.dp.toPx()) * (1f - contact)
        drawHand(Offset(tip.x, tip.y + dy), (1f - 0.05f * contact), alpha)
    }
}

/** 手绘手指：食指 + 指甲 + 掌心 + 拇指，整体向右上倾斜，指尖落在 tip。 */
private fun DrawScope.drawHand(tip: Offset, scale: Float, alpha: Float = 1f) {
    val u = 1.dp.toPx() * scale
    // 正角度是顺时针：掌心偏到右上，食指从右上指向左下的按钮
    rotate(degrees = 20f, pivot = tip) {
        // 食指
        drawRoundRect(
            color = FingerSkin.copy(alpha = alpha),
            topLeft = Offset(tip.x - 5.5f * u, tip.y - 34f * u),
            size = Size(11f * u, 36f * u),
            cornerRadius = CornerRadius(5.5f * u, 5.5f * u)
        )
        // 指甲
        drawRoundRect(
            color = FingerNail.copy(alpha = alpha),
            topLeft = Offset(tip.x - 3.2f * u, tip.y - 32f * u),
            size = Size(6.4f * u, 9f * u),
            cornerRadius = CornerRadius(3.2f * u, 3.2f * u)
        )
        // 指节线
        drawLine(
            color = FingerShade.copy(alpha = 0.55f * alpha),
            start = Offset(tip.x - 4.5f * u, tip.y - 25f * u),
            end = Offset(tip.x + 4.5f * u, tip.y - 25f * u),
            strokeWidth = 1.2f * u,
            cap = StrokeCap.Round
        )
        // 掌心
        drawCircle(
            color = FingerSkin.copy(alpha = alpha),
            radius = 15f * u,
            center = Offset(tip.x + 1f * u, tip.y - 36f * u)
        )
        // 拇指
        drawRoundRect(
            color = FingerSkin.copy(alpha = alpha),
            topLeft = Offset(tip.x + 9f * u, tip.y - 37f * u),
            size = Size(15f * u, 9f * u),
            cornerRadius = CornerRadius(4.5f * u, 4.5f * u)
        )
    }
}

/**
 * 浮空胶囊按钮：34dp 高、半径等于半高，带投影与细描边。
 *
 * ★ 按压反馈用缩放而不是涟漪：这块屏幕小、按压面积也小，
 *   涟漪刚散开就已经抬手了，看起来像"没反应"；缩小 4% 立刻就有"按下去"的实感。
 */
@Composable
private fun FloatingPill(
    text: String,
    background: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "pillScale"
    )
    Box(
        modifier
            .height(34.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(8.dp, RoundedCornerShape(17.dp))
            .clip(RoundedCornerShape(17.dp))
            .background(background)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = textColor
            ),
            maxLines = 1
        )
    }
}
