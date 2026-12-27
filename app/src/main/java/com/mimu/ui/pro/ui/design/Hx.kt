package com.mimu.ui.pro.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.ui.GlassState
import com.mimu.ui.pro.ui.UiMotion
import com.mimu.ui.pro.ui.watch.LocalWatch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SwitchColors
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Hx —— MIMU Pro 的设计系统（2026-11-22 全量重写为 MIMUX 官方组件）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这次重写的原则（使用者 2026-11-22 要求）
 * ══════════════════════════════════════════════════════════════════════
 *  「MIMUX 提供的全都用，不用其他的；所有 UI 组件都用官方的。」
 *
 *  上一版的问题：组件是官方的，但**组装方式是手搓的** ——
 *  自己写 Column 骨架、自己画折叠箭头、自己拼开关行（BasicComponent + Switch）。
 *  结果每一页的间距、层级、按压反馈都差一点，"看着像官方的，用着不像"。
 *
 *  这版直接采用 miuix 的官方组装件：
 *
 *      ┌─ 以前手搓 ──────────────┬─ 现在官方 ──────────┐
 *      │ BasicComponent + Switch │ preference.SwitchPreference   │
 *      │ BasicComponent + onClick│ preference.ArrowPreference    │
 *      │ BasicText 灰字标题      │ basic.SmallTitle    │
 *      │ 自绘弹窗                │ overlay.OverlayDialog   │
 *      └────────────────────────┴─────────────────────┘
 *
 *  这些官方组件自带：正确的间距、按压涟漪、动画、无障碍语义 ——
 *  手搓版永远补不齐的那部分，全归官方管。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  纪律（延续上一版）
 * ══════════════════════════════════════════════════════════════════════
 *  页面里不许写字面量 dp/sp，一律从 [Hx] 取值 —— 改一处全局变。
 */
object Hx {

    // ── 间距（dp） ──
    /** 页面左右边距。 */
    val pageH = 16.dp

    /** 卡片内部左右边距。 */
    val cardH = 16.dp

    /** 卡片内部上下边距。 */
    val cardV = 12.dp

    /** 同一组内的元素间距。 */
    val gap = 8.dp

    /** 不同分组之间的间距（比 gap 大一档，用来分层次）。 */
    val sectionGap = 18.dp

    /** 分组标题与它下面第一张卡之间。 */
    val titleGap = 8.dp

    // ── 字号（sp） ──
    /** 页面主标题。 */
    const val SP_TITLE = 16f

    /** 卡片行标题 / 正文强调。 */
    const val SP_ROW = 15f

    /** 普通正文。 */
    const val SP_BODY = 13f

    /** 次要说明（摘要）。 */
    const val SP_SUMMARY = 12f

    /** 脚注 / 提示。 */
    const val SP_CAPTION = 11f

    // ── 行高（sp，跟字号配套，避免挤在一起） ──
    const val LH_BODY = 19f
    const val LH_SUMMARY = 16f
    const val LH_CAPTION = 15f
}

/**
 * 页面骨架 —— 所有页面的唯一入口。
 *
 * 统一处理三件事，页面里不用再写：
 *   · 垂直滚动
 *   · 左右边距（跟随设备形态：表盘窄、手机宽）
 *   · 底部留白（避开悬浮导航栏）
 *
 * 2026-11-22 说明：保持 Column + scroll 的简单形态 ——
 * 官方 Scaffold 的 TopAppBar/Fab 联动对这块 368dp 宽的表盘没有收益，
 * 那些组件按需在各页面里用，骨架只负责"滚动 + 边距"这两件必然重复的事。
 */
@Composable
fun HxPage(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // 底部留白避开悬浮导航栏、左右边距跟随设备形态（表盘 8dp / 手机 16dp）
            .padding(bottom = LocalWatch.current.dockReserve)
            .padding(horizontal = LocalWatch.current.pageInset)
    ) {
        content()
    }
}

/**
 * 分组标题 —— **官方 SmallTitle**。
 *
 * miuix 的 SmallTitle 自带正确的字号、颜色与间距语义，
 * 不再手写 BasicText + 一串 padding。
 */
@Composable
fun HxSection(text: String, modifier: Modifier = Modifier) {
    Spacer(Modifier.height(Hx.sectionGap))
    HxSectionTitle(text, modifier = modifier)
}

/**
 * 分组标题的唯一排版实现（2026-12-18 统一收口）。
 *
 * ★ 为什么单独抽出来：AppRoot 的 SectionTitleMx 与 SubScreens 的 SectionTitle
 *   原来是两份各自手写 padding 的实现（top 18/bottom 8 与 top 16/bottom 6），
 *   同一级标题在不同页面高度不一样 —— 现在两处都转调这里，只此一份。
 */
@Composable
fun HxSectionTitle(text: String, modifier: Modifier = Modifier) {
    SmallTitle(
        text = text,
        modifier = modifier.padding(start = 4.dp, top = Hx.sectionGap, bottom = Hx.titleGap)
    )
}

/**
 * 跳转行 —— **官方 ArrowPreference**。
 *
 * 带 title / summary / 右侧箭头 / 按压涟漪，替代上一版手拼的
 * BasicComponent(onClick) 组合。
 */
/**
 * 液态外观全局卡片（2026-12-27）。
 *
 * 「外观 → 液态外观」关闭时直接渲染官方 Card，行为与原布局完全一致；
 * 开启后同一张卡切换为青音液态玻璃面（通透水晶底 + 青音 GlassLens 边缘与反射），
 * 全应用所有 Card / HxRow / HxCard / HxSwitch 都通过它自动跟随，无需逐页改样式。
 */
@Composable
fun LiquidCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    content: @Composable () -> Unit
) {
    val ctx = LocalContext.current
    val ver = GlassState.version
    val liquid = remember(ver) { LiquidLook.isOn(ctx) }
    if (!liquid) {
        if (cornerRadius == null) Card(modifier = modifier) { content() }
        else Card(modifier = modifier, cornerRadius = cornerRadius) { content() }
        return
    }
    val shape = RoundedCornerShape(cornerRadius ?: LocalWatch.current.cardRadius)
    // 必须保持垂直 Column（与 Miuix Card 的 ColumnScope 一致）：
    // 之前误用 Box，像关于页「KvRow / HxDivider / KvRow」这种直接多子项会全部叠在一起。
    Column(modifier.clip(shape).qyinLiquidGlass(MiuixTheme.colorScheme.surface, 0.16f, shape)) {
        content()
    }
}

@Composable
fun HxRow(
    title: String,
    summary: String? = null,
    onClick: (() -> Unit)? = null
) {
    LiquidCard(modifier = Modifier.fillMaxWidth()) {
        ArrowPreference(
            title = title,
            summary = summary,
            onClick = onClick ?: {}
        )
    }
    Spacer(Modifier.height(Hx.gap))
}

/**
 * 内容卡片 —— 官方 Card 包一列，内容自己排版。
 *
 * 保留这个抽象是因为"一组静态内容"确实存在（版本信息、说明文），
 * 但行级交互一律走 [HxRow]（ArrowPreference）；带开关的行走 HxSwitch（SwitchPreference）。
 */
@Composable
fun HxCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    LiquidCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = Hx.cardH, vertical = Hx.cardV)) {
            content()
        }
    }
    Spacer(Modifier.height(Hx.gap))
}

/**
 * 开关配色 —— 全应用（MIMUX / 手表版 / 开发者选项）开关的唯一来源（2026-12-18）。
 *
 * ★ 为什么单独抽一份：
 *   miuix 的 Switch 默认就是这套映射（轨道 checked=primary / unchecked=secondary，
 *   滑块 checked=onPrimary / unchecked=onSecondary），本身没有问题；
 *   问题出在自定义色板曾把 onSecondary 配成近黑 → 关闭态成了「灰底黑点」。
 *   这里把映射显式钉死，色板之后哪怕又被误改，至少本函数是有据可查的单一入口；
 *   同时三套界面都走同一个函数，不会再出现某页自己传色的情况。
 *
 *   注意：onSecondary / onSecondaryContainer 是两个不同角色；
 *   不要因为它们的名字像就互相替换（详见 WatchTheme.kt 顶部警告）。
 */
@Composable
fun HxSwitchColors(): SwitchColors {
    val c = MiuixTheme.colorScheme
    return SwitchDefaults.switchColors(
        checkedThumbColor = c.onPrimary,
        uncheckedThumbColor = c.onSecondary,
        disabledCheckedThumbColor = c.disabledOnPrimary,
        disabledUncheckedThumbColor = c.disabledOnSecondary,
        checkedTrackColor = c.primary,
        uncheckedTrackColor = c.secondary,
        disabledCheckedTrackColor = c.disabledPrimary,
        disabledUncheckedTrackColor = c.disabledSecondary
    )
}

/**
 * 开关行 —— 不带外框的官方 [SwitchPreference]。
 *
 * 用于「已经在 Card 里、行间靠 HxDivider 分隔」的成组开关（外观与动效的风格三选一、
 * 手表版明暗、面板应用白名单……），这样整行可点、配色统一，又不会多套一层卡片。
 */
@Composable
fun HxSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    SwitchPreference(
        title = title,
        summary = summary,
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        switchColors = HxSwitchColors()
    )
}

/**
 * 开关行 —— **官方 SwitchPreference**（自带 Card 的独立一行）。
 *
 * 替代上一版的手拼三件套：BasicComponent(title/summary) + endActions + Switch。
 * SwitchPreference 自带开关状态、点击涟漪、summary 随状态变化的官方处理，
 * 而且 checked/onCheckedChange 直接作为参数，比手拼少写一半代码。
 *
 * ★ 2026-12-18：配色不再交给库默认值，而是走 [HxSwitchColors] ——
 *   三套界面、所有开关共用同一份配色映射。
 */
@Composable
fun HxSwitch(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    LiquidCard(modifier = Modifier.fillMaxWidth()) {
        HxSwitchRow(
            title = title,
            summary = summary,
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
    Spacer(Modifier.height(Hx.gap))
}

/**
 * MIMUX 按钮（2026-12-05 重新引入）。
 *
 * ★ 为什么要有这个东西：miuix 的 `Button` 默认取的是 **secondary**（浅灰蓝）当底色，
 *   直接 `Button { BasicText("刷新") }` 出来就是一块灰底黑字 —— 看着像禁用的，
 *   一屏里好几个按钮全是一个灰样，主次完全分不出来。
 *   库里其实已经给了 `ButtonDefaults.buttonColorsPrimary()`，只是没人用。
 *   这里把它固定成两种：主操作（蓝底白字）与次操作（灰底深字）。
 *
 * ★ 文字用 miuix 的 [Text] 而不是 BasicText：BasicText 不跟随按钮的
 *   contentColor，蓝底上可能还画黑字；miuix 的 Text 会取当前内容的可读色。
 */
@Composable
fun MxButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = if (primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()

    // ★ 2026-12-05：按下时轻微缩小。
    //   按钮最要紧的是"手指落下去有没有回应"，0.97 就够 ——
    //   而且只动 transform（GPU 合成），不触发重排；松手立刻回弹。
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else 1f,
        animationSpec = UiMotion.press(),
        label = "btn-scale"
    )

    Button(
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        enabled = enabled,
        colors = colors,
        interactionSource = interaction
    ) {
        // ★ 文字颜色显式跟着 ButtonColors 走，而不是交给默认样式。
        //   之前只传了 colors，文字仍用默认色 —— 于是次要底色上是一块黑字，
        //   禁用时底色变浅蓝、字却还是黑的，看上去像"坏掉的按钮"。
        //   现在：启用态取 contentColor（主色是白字），禁用态取 disabledContentColor。
        Text(
            text = text,
            fontSize = 14.sp,
            maxLines = 1,
            color = if (enabled) colors.contentColor else colors.disabledContentColor
        )
    }
}

/**
 * 紧凑选项按钮 —— 官方 miuix [Button] 的紧凑封装（2026-12-18）。
 *
 * ★ 为什么要有它：
 *   护眼浓度、快充电流、提醒间隔、计时模式这几处原本被改成手写
 *   `Box + clip + background + clickable` —— 没有官方按压反馈，也不跟随
 *   ButtonColors 的选中 / 禁用配色，放在一屏里和其余官方按钮明显不是一套东西。
 *   这里统一回到官方 Button：选中走主色（buttonColorsPrimary），未选中走次要色，
 *   只把最小高度压到 34dp，以适配手表屏里一排 4~6 个的密度。
 */
@Composable
fun MxChoice(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = if (selected) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()
    val scale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.98f,
        animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt()),
        label = "mxChoiceSelection"
    )
    Button(
        onClick = onClick,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        enabled = enabled,
        cornerRadius = 10.dp,
        minWidth = 0.dp,
        minHeight = 34.dp,
        colors = colors,
        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            maxLines = 1,
            color = if (enabled) colors.contentColor else colors.disabledContentColor
        )
    }
}

/**
 * 小胶囊 —— 用于分类选择、轻量筛选这类"一组里选一个"的场景。
 *
 * 为什么单独做：这类控件在整站出现了好几处（市场分类、投稿类型、插件触发方式），
 * 之前各写各的 —— 有的用方块、有的用文字、有的用 Card，看着不像同一套东西。
 * 统一成胶囊：选中实心主色、未选中浅灰，高度固定 28dp，字 12sp。
 *
 * ★ 2026-12-18：未选中底色从 secondaryContainer（半透明近白，压在玻璃卡片上几乎看不见）
 *   改为 secondaryVariant（实色浅灰蓝），文字配 onSecondaryVariant ——
 *   深色主题下它自动变成「中灰底白字」，浅色主题下是「浅灰底深字」，两种都读得清。
 */
@Composable
fun HxChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) com.mimu.ui.pro.core.MotionSpec.PRESS_SCALE else if (selected) 1f else 0.98f,
        animationSpec = UiMotion.press(),
        label = "hxChipPress"
    )
    Box(
        modifier = modifier
            .height(28.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) c.primary else c.secondaryVariant)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            color = if (selected) c.onPrimary else c.onSecondaryVariant,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

/**
 * 一段说明文字（灰色，用于卡片下方的补充）。
 * miuix 没有专门"脚注"组件，这里保持最小手写面（官方 Text + 语义色）。
 */
@Composable
fun HxNote(text: String, modifier: Modifier = Modifier) {
    Spacer(Modifier.height(2.dp))
    Text(
        text = text,
        modifier = modifier.padding(start = 4.dp),
        fontSize = Hx.SP_CAPTION.sp,
        lineHeight = Hx.LH_CAPTION.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
    )
    Spacer(Modifier.height(Hx.gap))
}
