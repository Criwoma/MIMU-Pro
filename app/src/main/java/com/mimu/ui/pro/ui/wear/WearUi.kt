package com.mimu.ui.pro.ui.wear

import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.ui.GlassState
import com.mimu.ui.pro.ui.UiMotion
import com.mimu.ui.pro.ui.design.LiquidLook
import com.mimu.ui.pro.ui.design.qyinLiquidGlass
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * WearUi —— 「AI 自绘版」的视觉与组件层（纯 Compose Foundation，零 miuix）。
 *
 * ★ 与手表版（Wear Compose）的分工：
 *   手表版用 ScalingLazyColumn 做逐项弧形缩放；这一版不做逐帧变换，
 *   靠 52dp 行高 + 20dp 圆角卡片 + 3 列网格，信息密度更高、滚动更省电。
 *
 * ★ 顶栏由 AiAppRoot 在外层固定（AiHeader），本文件的 WPage 只排内容。
 */

// ---------------------------------------------------------------------
//  色板
// ---------------------------------------------------------------------
/**
 * AiTheme —— AI 自绘版的明暗开关（整块色板跟着它走）。
 *
 * ★ 为什么需要它（2026-11-28）：
 *   上一版"AI 版浅色"只换了**背景渐变**，卡片和文字仍然取自写死的深色色板 ——
 *   切到浅色后就是"近白底 + 一块块深灰卡片"，正是使用者在手表版浅色上骂过的
 *   "浅底上一块黑胶布"（见 WatchTheme 里那次教训）。
 *
 * ★ 为什么放在这里而不是 core/：它只服务 AI 这一套界面的配色，
 *   不是业务配置；离开这棵树它没有任何意义。
 *
 * ★ 为什么用 mutableStateOf：开关拨下去 → 写属性给被注入进程看 →
 *   同时改这里的 state → 整棵 AI 树重组。只写属性不写 state 的话，
 *   界面要等下一次别的原因重组才变色（"拨了没反应"）。
 */
object AiTheme {

    private const val PROP = "persist.mimupro.ai_light"

    private val state = mutableStateOf(readProp())

    /** 当前是否浅色。读它会订阅重组。 */
    val light: Boolean get() = state.value

    /** 改开关：落属性（被注入进程/系统侧也能读到）+ 改 state（界面立刻变）。 */
    fun set(v: Boolean) {
        state.value = v
        try {
            com.mimu.ui.pro.core.Root.setProp(PROP, if (v) 1 else 0)
        } catch (_: Throwable) {
            // 没 root 时只影响本进程内的观感，不影响功能
        }
    }

    private fun readProp(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, PROP, "0") as? String) == "1"
    } catch (_: Throwable) {
        false
    }
}

/**
 * AI 自绘版色板。
 *
 * ★ 2026-11-28：**跟随明暗**。
 *   跟渲染相关的 6 个颜色（bg / card / cardHi / text / sub / sep）改成
 *   `@Composable get()`，读 [AiTheme.light] 现算；语义色（accent/green/red …）
 *   两套明暗下都够用，保持常量。
 *
 *   这样改的原因与手表版 2026-11-20 那次一致：色板是一个整体，
 *   只换背景不换卡片 = 半截主题。调用点一行没动，全部自动跟随。
 */
object WC {
    val bg: Color
        @Composable get() = if (AiTheme.light) Color(0xFFF7F9FC) else Color(0xFF000000)

    val card: Color
        @Composable get() = if (AiTheme.light) Color(0xFFFFFFFF) else Color(0xFF1C1C1E)

    val cardHi: Color
        @Composable get() = if (AiTheme.light) Color(0xFFE9EDF4) else Color(0xFF2C2C2E)

    val text: Color
        @Composable get() = if (AiTheme.light) Color(0xFF111114) else Color(0xFFFFFFFF)

    val sub: Color
        @Composable get() = if (AiTheme.light) Color(0xFF6B7280) else Color(0xFF9A9AA0)

    val sep: Color
        @Composable get() = if (AiTheme.light) Color(0xFFE3E7EE) else Color(0xFF2E2E33)

    // ── 语义色：两套明暗共用（浅色底上蓝色/绿色依然清楚，不必分叉）──
    val accent = Color(0xFF0A84FF)
    val green = Color(0xFF30D158)
    val orange = Color(0xFFFF9F0A)
    val red = Color(0xFFFF453A)
    val purple = Color(0xFFBF5AF2)
    val teal = Color(0xFF40C8E0)
    val yellow = Color(0xFFFFD60A)
    val pink = Color(0xFFFF375F)
}

// ★ 2026-11-28：这七个文字样式从「常量」改成**每次取值现算**。
//   原因：WC 的颜色现在跟随明暗（@Composable get），常量会在类初始化时把
//   当时那一套颜色永久固化下来 —— 切到浅色后文字还是白的，等于半截主题。
private val T_TITLE: TextStyle
    @Composable get() = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = WC.text)

private val T_HEAD: TextStyle
    @Composable get() = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = WC.text)

private val T_ROW: TextStyle
    @Composable get() = TextStyle(fontSize = 15.sp, color = WC.text)

private val T_SUB: TextStyle
    @Composable get() = TextStyle(fontSize = 11.sp, color = WC.sub, lineHeight = 15.sp)

private val T_SECTION: TextStyle
    @Composable get() = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = WC.sub)

private val T_VALUE: TextStyle
    @Composable get() = TextStyle(fontSize = 13.sp, color = WC.sub)

private val T_BIG: TextStyle
    @Composable get() = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Light, color = WC.text)

// ---------------------------------------------------------------------
//  页面骨架
// ---------------------------------------------------------------------

/**
 * 页面内容容器（不含顶栏，顶栏在外层固定）。
 *
 * @param scroll true 时内容可滚（二级页基本都是）。
 */
@Composable
fun WPage(
    @Suppress("UNUSED_PARAMETER") title: String,
    subtitle: String? = null,
    @Suppress("UNUSED_PARAMETER") onBack: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        if (trailing != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End
            ) { trailing() }
        }
        if (!subtitle.isNullOrBlank()) {
            BasicText(
                text = subtitle,
                modifier = Modifier.padding(start = 10.dp, top = 2.dp, bottom = 2.dp),
                style = T_SUB
            )
        }
        if (scroll) {
            val scrollState = rememberScrollState()
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 10.dp)
            ) {
                content()
                Spacer(Modifier.height(14.dp))
            }
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                content()
            }
        }
    }
}

/**
 * 固定顶栏（AI 自绘版）。
 *
 * ★ 2026-12-06：标题改为**居中**并去掉切换动画。
 *   原来是 Row：返回键 + 标题依次排开，于是标题永远贴左 ——
 *   在这块圆角屏上贴着左边缘，长标题还会伸进弧面里被切掉。
 *   现在返回键单独浮在左侧（只看位置，不参与标题排版），标题在整宽里居中，
 *   两侧各留 40dp，保证任何标题都不会压到圆角。
 *   另外去掉了 Crossfade：宽度不同的标题交叠淡入，看着像整页在漂。
 */
@Composable
fun AiHeader(title: String, onBack: (() -> Unit)?) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
    ) {
        if (onBack != null) {
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            val sc by animateFloatAsState(if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f, UiMotion.press(), label = "aiBack")
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .size(30.dp)
                    .graphicsLayer { scaleX = sc; scaleY = sc }
                    .clip(CircleShape)
                    .background(WC.cardHi)
                    .clickable(interactionSource = src, indication = null, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                // ★ 箭头颜色跟随明暗：原来写死白色，浅色主题下浅底上的白箭头等于没有
                BasicText("‹", style = TextStyle(fontSize = 20.sp, color = WC.text))
            }
        }
        // ★ 2026-12-04 Apple 风格：分类页（没有返回键）用"大标题"，
        //   功能页保持 16sp 的 inline 标题。iOS 的大标题是版式的骨架，
        //   一眼能看出"我在第几层"；大小一样的话层次全平了。
        //   22sp 是 368 宽屏上的上限 —— 再大字就要换行了。
        BasicText(
            text = title,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 44.dp),
            // ★ 对齐写进 style：BasicText 没有 textAlign 参数（那是 Text 才有的写法）
            style = (if (onBack == null) {
                T_TITLE.copy(fontSize = 22.sp, textAlign = TextAlign.Center)
            } else {
                T_HEAD.copy(textAlign = TextAlign.Center)
            }),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ---------------------------------------------------------------------
//  卡片 / 分组
// ---------------------------------------------------------------------

@Composable
fun WCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    // ★ 2026-12-04 Apple 风格：卡片要有"材质"，不能贴在底上。
    //   苹果的卡片永远浮在背景之上 —— 体现在三件事：
    //     ① 一层很淡的投影（不是重阴影，重了像脏）
    //     ② 边缘一道 0.5dp 高光（浅色主题是白边，深色是极淡的白）
    //     ③ 圆角 20dp 保持一致（连续圆角的近似）
    //   投影用 ambient + spot 两个色，浅色主题下压到 8%，
    //   深色主题给 35% —— 深色背景上阴影弱了等于没有，卡片会"糊"进背景。
    val shape = RoundedCornerShape(20.dp)
    val light = AiTheme.light
    val spot = if (light) Color.Black.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.35f)
    val ambient = if (light) Color.Black.copy(alpha = 0.04f) else Color.Black.copy(alpha = 0.20f)
    val hairline = if (light) Color.White.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.08f)

    // ★ 2026-12-05：深色主题**不画投影**。
    //   黑底上的黑阴影肉眼看不出，但每张卡仍要单独走一次 RenderNode 分层 ——
    //   一屏七八张卡叠起来就是七八层，在 8541E 上滚动时会掉帧。
    //   深色时靠 0.5dp 的高光边表达边界，既省一层也更干净。
    val elevation = if (light) 6.dp else 0.dp
    val ctx = LocalContext.current
    val liquid = remember(GlassState.version) { LiquidLook.isOn(ctx) }

    Column(
        modifier
            .fillMaxWidth()
            .shadow(elevation = elevation, shape = shape, ambientColor = ambient, spotColor = spot)
            .clip(shape)
            .then(
                if (liquid) {
                    Modifier.qyinLiquidGlass(WC.card, 0.26f, shape)
                } else {
                    Modifier.background(WC.card)
                        .border(width = 0.5.dp, color = hairline, shape = shape)
                }
            )
    ) {
        content()
    }
}

@Composable
fun WSection(text: String, top: Int = 14) {
    BasicText(
        text = text,
        modifier = Modifier.padding(start = 6.dp, top = top.dp, bottom = 5.dp),
        style = T_SECTION
    )
}

@Composable
fun WDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 50.dp)
            .height(0.6.dp)
            .background(WC.sep)
    )
}

// ---------------------------------------------------------------------
//  行
// ---------------------------------------------------------------------

/**
 * 标准行：图标 + 标题/副标题 + 右侧（值 / 开关 / 箭头）。
 * 高度固定 52dp —— 触摸目标够大，也不会因为副标题换行把行高撑爆。
 */
@Composable
fun WRow(
    title: String,
    icon: ImageVector? = null,
    tint: Color = WC.accent,
    sub: String? = null,
    value: String? = null,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "rowPress"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = src,
                        indication = null,
                        onClick = onClick
                    )
                } else Modifier
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            WIcon(icon, tint)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            BasicText(text = title, style = T_ROW, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) {
                BasicText(
                    text = sub,
                    style = T_SUB,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (value != null) {
            Spacer(Modifier.width(8.dp))
            BasicText(text = value, style = T_VALUE, maxLines = 1)
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            BasicText("›", style = TextStyle(fontSize = 18.sp, color = WC.sub))
        }
    }
}

/** 带开关的行：整行可点，不用去戳那个小开关。 */
@Composable
fun WSwitchRow(
    title: String,
    icon: ImageVector? = null,
    tint: Color = WC.accent,
    sub: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    WRow(
        title = title,
        icon = icon,
        tint = tint,
        sub = sub,
        onClick = { onChange(!checked) },
        trailing = { WSwitch(checked) { onChange(it) } }
    )
}

/** 图标块：28dp 方块 + 18% 透明底色，比纯图标更有层次。 */
@Composable
fun WIcon(icon: ImageVector, tint: Color, box: Int = 28, glyph: Int = 17) {
    Box(
        Modifier
            .size(box.dp)
            .clip(RoundedCornerShape((box * 0.3f).dp))
            .background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = rememberVectorPainter(icon),
            contentDescription = null,
            modifier = Modifier.size(glyph.dp),
            colorFilter = ColorFilter.tint(tint)
        )
    }
}

// ---------------------------------------------------------------------
//  自绘开关 / 滑块 / 按钮
// ---------------------------------------------------------------------

/** 40×24 的开关，比系统 Switch 小一圈，正好落在 52dp 的行里。 */
@Composable
fun WSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(
        targetValue = if (checked) 18.dp else 2.dp,
        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt()),
        label = "wswitch"
    )
    val bg by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt()),
        label = "wswitchBg"
    )
    Box(
        Modifier
            .size(40.dp, 24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(lerpColor(Color(0xFF3A3A3C), WC.green, bg))
            .clickable { onChange(!checked) }
    ) {
        Box(
            Modifier
                .offset(x = x, y = 2.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/** 颜色线性插值（开关底色过渡用，避免硬切）。 */
private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t
)

/**
 * 滑块：Canvas 画轨道 + 圆点，拖动与点按都直接映射到值。
 * 不用 Material 的 Slider —— 它要 MaterialTheme，而且自带一堆可组合层。
 */
@Composable
fun WSlider(
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var width by remember { mutableStateOf(1) }
    val span = (range.last - range.first).coerceAtLeast(1)
    val frac = ((value - range.first).toFloat() / span).coerceIn(0f, 1f)

    fun pick(px: Float) {
        val f = (px / width.toFloat()).coerceIn(0f, 1f)
        onChange((range.first + span * f).roundToInt())
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(30.dp)
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(range) {
                detectTapGestures { pick(it.x) }
            }
            .pointerInput(range) {
                detectHorizontalDragGestures(
                    onDragStart = { pick(it.x) },
                    onHorizontalDrag = { change, _ -> pick(change.position.x) }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val h = 6.dp.toPx()
            val cy = size.height / 2f
            val r = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(
                color = Color(0xFF3A3A3C),
                topLeft = Offset(0f, cy - h / 2f),
                size = Size(size.width, h),
                cornerRadius = r
            )
            val w = (size.width * frac).coerceAtLeast(0f)
            if (w > 0f) {
                drawRoundRect(
                    color = WC.accent,
                    topLeft = Offset(0f, cy - h / 2f),
                    size = Size(w, h),
                    cornerRadius = r
                )
            }
            drawCircle(
                color = Color.White,
                radius = 9.dp.toPx(),
                center = Offset(w.coerceIn(0f, size.width), cy)
            )
        }
    }
}

/** 参数行：标题 + 当前值 + 滑块，整体放在同一张卡片里。 */
@Composable
fun WSliderRow(
    title: String,
    value: Int,
    range: IntRange,
    unit: String = "",
    onChange: (Int) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(text = title, style = T_ROW, modifier = Modifier.weight(1f))
            BasicText(text = "$value$unit", style = T_VALUE)
        }
        Spacer(Modifier.height(2.dp))
        WSlider(value, range, onChange, Modifier.padding(horizontal = 2.dp))
    }
}

/** 主 / 次按钮。 */
@Composable
fun WButton(
    text: String,
    primary: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        danger -> WC.red.copy(alpha = 0.18f)
        primary -> WC.accent
        else -> WC.cardHi
    }
    val fg = when {
        danger -> WC.red
        primary -> Color.White
        else -> WC.text
    }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "btnPress"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        BasicText(text = text, style = TextStyle(fontSize = 15.sp, color = fg))
    }
}

// ---------------------------------------------------------------------
//  文本块
// ---------------------------------------------------------------------

/** 说明文字：小字、可换行、留白克制。 */
@Composable
fun WHint(text: String) {
    BasicText(
        text = text,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        style = T_SUB
    )
}

/** 大字数值（天气温度 / 当前频率）。 */
@Composable
fun WBig(value: String, unit: String = "", label: String? = null) {
    Column(Modifier.padding(start = 10.dp, top = 4.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(text = value, style = T_BIG, maxLines = 1)
            if (unit.isNotBlank()) {
                BasicText(
                    text = unit,
                    modifier = Modifier.padding(bottom = 8.dp, start = 2.dp),
                    style = TextStyle(fontSize = 16.sp, color = WC.sub)
                )
            }
        }
        if (label != null) {
            BasicText(text = label, style = T_SUB)
        }
    }
}

/** 状态徽标：一行小胶囊，用于首页顶部显示当前配置。 */
@Composable
fun WBadge(text: String, tint: Color = WC.green) {
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(tint)
        )
        Spacer(Modifier.width(5.dp))
        BasicText(text = text, style = TextStyle(fontSize = 10.sp, color = tint))
    }
}

// ---------------------------------------------------------------------
//  首页网格
// ---------------------------------------------------------------------

data class WGridEntry(
    val title: String,
    val icon: ImageVector,
    val tint: Color,
    val route: String
)

/** 3 列图标网格：手表应用抽屉的经典形态，比一列胶囊信息密度高得多。 */
@Composable
fun WGrid(entries: List<WGridEntry>, onGo: (String) -> Unit) {
    val cols = 3
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        entries.chunked(cols).forEach { rowItems ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEachIndexed { _, e ->
                    val idx = entries.indexOf(e).coerceAtLeast(0)
                    var shown by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        delay((idx.coerceIn(0, 11) * 28).toLong())
                        shown = true
                    }
                    val ap by animateFloatAsState(
                        targetValue = if (shown) 1f else 0f,
                        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.STANDARD_MS.toInt()),
                        label = "cell"
                    )
                    val src = remember { MutableInteractionSource() }
                    val pressed by src.collectIsPressedAsState()
                    val cellScale by animateFloatAsState(
                        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
                        animationSpec = UiMotion.press(),
                        label = "cellPress"
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(84.dp)
                            .graphicsLayer {
                                alpha = ap
                                translationY = (1f - ap) * 14.dp.toPx()
                                scaleX = cellScale
                                scaleY = cellScale
                            }
                            .clip(RoundedCornerShape(20.dp))
                            .background(WC.card)
                            .clickable(interactionSource = src, indication = null) { onGo(e.route) }
                    ) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            WIcon(e.icon, e.tint, box = 34, glyph = 20)
                            Spacer(Modifier.height(7.dp))
                            BasicText(
                                text = e.title,
                                style = TextStyle(fontSize = 11.sp, color = WC.text),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                // 不足 3 个时补空位，保证左对齐
                repeat(cols - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
