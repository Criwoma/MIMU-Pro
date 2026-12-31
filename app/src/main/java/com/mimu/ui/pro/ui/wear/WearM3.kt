package com.mimu.ui.pro.ui.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.ui.GlassState
import com.mimu.ui.pro.ui.design.LiquidLook
import com.mimu.ui.pro.ui.design.qyinLiquidGlass
import androidx.wear.compose.material3.Button as M3Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Slider
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import com.mimu.ui.pro.ui.watch.LocalWatchDark

/**
 * WearM3 —— 手表适配版的**MD3 官方控件层**（2026-11-28 按需求重做）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么重做
 * ══════════════════════════════════════════════════════════════════════
 *  原话：「WmD 三的所有按钮全部重做，使用 WmD 三的官方规范，
 *             然后返回键也使用 WmD 三的官方规范」。
 *
 *  之前手表版的"按钮"其实都是自己拼的：
 *    · 列表行 = Row + clip(22dp) + background + clickable + graphicsLayer 缩放；
 *    · 开关行 = Row + 手拼标题 + M2 的 Switch；
 *    · 返回键 = Box + 一个"‹"字符（连图标都不是）。
 *  看着不难看，但**触摸反馈、无障碍语义、形状动画**全都是自己写的，
 *  和系统里其它 MD3 应用的按压表现对不上 —— 使用者一眼就看出来了。
 *
 *  这一版全部换成 `androidx.wear.compose.material3` 的官方组件：
 *
 *      ┌─ 以前（手拼）──────────────┬─ 现在（MD3 官方）──────┐
 *      │ Row + 背景 + clickable     │ Card(onClick)          │
 *      │ Row + M2 Switch            │ Card + SwitchButton    │
 *      │ Box + "‹" 字符             │ IconButton + Icon      │
 *      │ 手搓胶囊按钮                │ Button(官方填充形状)    │
 *      │ M2 InlineSlider            │ Slider(官方值条)        │
 *      └────────────────────────────┴────────────────────────┘
 *
 *  ★ 颜色仍然走我们自己的色板（[WM3]）：
 *    官方组件的颜色本来取 MaterialTheme.colorScheme，但那套色板是 Google 的
 *    默认蓝紫，和我们这套 watchOS 蓝 / HyperOS 语言都不搭；
 *    所以每个组件都显式传 colors —— 形状、动效、触感归官方，配色归产品。
 *
 *  ★ 明暗两套必须都传：只写深色的话，浅色主题下会白底白字（手表版踩过一次）。
 */

// =====================================================================
//  色板（跟随 LocalWatchDark，和首页其余部分同源）
// =====================================================================
object WM3 {
    val card: Color
        @Composable get() = if (LocalWatchDark.current) Color(0xFF1B1F27) else Color(0xFFFFFFFF)

    /**
     * 次要容器（IconButton / 次要按钮的底）。
     *
     * ★ 2026-11-28 反馈「MD3 下有些选项还是灰的，默认应该是白的」：
     *   原来浅色用 #E7ECF3（浅灰），在纯白卡片旁边就是一块灰。
     *   Wear MD3 的次要容器本来就该和卡片同色（差别靠描边/文字色体现），
     *   所以这里改成**纯白**；深色主题下用略高一档的深灰（不能纯白，会刺眼）。
     */
    val cardHigh: Color
        @Composable get() = if (LocalWatchDark.current) Color(0xFF2A303C) else Color(0xFFFFFFFF)

    val title: Color
        @Composable get() = if (LocalWatchDark.current) Color(0xFFF2F4F8) else Color(0xFF111114)

    val sub: Color
        @Composable get() = if (LocalWatchDark.current) Color(0xCC97A0B0) else Color(0xFF6B7280)

    val accent: Color
        @Composable get() = if (LocalWatchDark.current) Color(0xFF64A8FF) else Color(0xFF0A84FF)

    /**
     * 开关未选中时的轨道。
     *
     * ★ 2026-11-28 按需求改成**白底**：
     *   原来是"黑 12%"——在浅色主题下就是一坨灰，看着像整个开关被禁用了。
     *   现在浅色给纯白、深色给比卡片亮一档的深灰（MD3 的未选中态是
     *   "surface 容器 + 描边"的语言，不是灰块）。
     *   拇指色保留中灰，否则白轨道上的白拇指会消失。
     */
    val trackOff: Color
        @Composable get() = if (LocalWatchDark.current) Color(0xFF3A4150) else Color(0xFFFFFFFF)

    val thumbOff: Color
        @Composable get() = if (LocalWatchDark.current) Color(0xFF9AA3AF) else Color(0xFFB6BDC8)
}

// =====================================================================
//  列表行 / 开关行 —— MD3 Card
// =====================================================================

/**
 * 可点的一行 —— **官方 Card(onClick)**。
 *
 * Card 自带：正确的圆角（MD3 的 18dp 不是我们以前写的 22dp）、
 * 按压时的表面变形、涟漪与无障碍按钮语义。
 */
@Composable
fun WM3Row(
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val ctx = LocalContext.current
    val liquid = remember(GlassState.version) { LiquidLook.isOn(ctx) }
    val shape = RoundedCornerShape(18.dp)
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (liquid) Modifier.clip(shape).qyinLiquidGlass(WM3.card, 0.26f, shape)
                else Modifier
            ),
        shape = shape,
        // ★ 2026-11-28：把 MD3 Card 的默认内边距收紧。
        //   官方默认（16dp 上下 + 最小 52dp 高）是给 400+dp 的方形表用的；
        //   这块 368×448 的屏上，5 个分类卡会撑到一屏放不下，
        //   而且行的视觉重量比内容还重。收紧到 8dp/6dp 后行高回到 ~64dp。
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 0.dp, vertical = 0.dp
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (liquid) Color.Transparent else WM3.card,
            contentColor = WM3.title
        )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                WM3Icon(icon)
                Spacer(Modifier.width(9.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = WM3.title,
                    // ★ 2026-11-28 反馈「字体有点小」：15sp → 17sp。
                    //   368px 屏上 15sp 只有 27px 高，主标题和下面的说明挤成一坨；
                    //   17sp 是这块屏上"一眼能读出四个字"的下限（底部还有 5 个分类要排）。
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = WM3.sub,
                        // ★ 说明文字 11sp → 12.5sp：11sp 在 184dpi 上只有 20px，
                        //   汉字笔画会糊在一起（截图里「无障碍·性能·快充」就是一坨灰）
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = "›",
                style = MaterialTheme.typography.bodyLarge,
                color = WM3.sub,
                fontSize = 16.sp
            )
        }
    }
}

/**
 * 开关行 —— 官方 Card + 官方 [SwitchButton]。
 *
 * ★ 为什么整行不能点：MD3 的规范里，开关是一个**独立可聚焦控件**，
 *   整行可点会和开关本身的点击语义打架（无障碍会读两遍"按钮"）。
 *   所以这里 Card 不带 onClick，点击只发生在开关上。
 */
@Composable
fun WM3Toggle(
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    val liquid = remember(GlassState.version) { LiquidLook.isOn(ctx) }
    val shape = RoundedCornerShape(18.dp)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (liquid) Modifier.clip(shape).qyinLiquidGlass(WM3.card, 0.26f, shape)
                else Modifier
            ),
        shape = shape,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 0.dp, vertical = 0.dp
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (liquid) Color.Transparent else WM3.card,
            contentColor = WM3.title
        )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                WM3Icon(icon)
                Spacer(Modifier.width(9.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = WM3.title,
                    // ★ 2026-11-28 反馈「字体有点小」：15sp → 17sp。
                    //   368px 屏上 15sp 只有 27px 高，主标题和下面的说明挤成一坨；
                    //   17sp 是这块屏上"一眼能读出四个字"的下限（底部还有 5 个分类要排）。
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = WM3.sub,
                        // ★ 说明文字 11sp → 12.5sp：11sp 在 184dpi 上只有 20px，
                        //   汉字笔画会糊在一起（截图里「无障碍·性能·快充」就是一坨灰）
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            SwitchButton(
                checked = checked,
                onCheckedChange = onChange,
                // ★ SwitchButton 的 `label` 是**必填槽位**（官方实现里是握柄中间那个小字），
                //   手表屏上塞不下字，给个空槽 —— 不写会直接编译不过
                //   （报 "No value passed for parameter 'label'"，第一次踩）。
                label = {},
                colors = SwitchButtonDefaults.switchButtonColors(
                    checkedContainerColor = WM3.accent,
                    checkedContentColor = Color.White,
                    uncheckedContainerColor = WM3.trackOff,
                    uncheckedContentColor = WM3.thumbOff
                )
            )
        }
    }
}

/** 行首图标块（官方 Icon + 我们自己调的底）。 */
@Composable
private fun WM3Icon(icon: ImageVector) {
    Box(
        Modifier
            .size(26.dp)
            .padding(0.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = WM3.accent
        )
    }
}

// =====================================================================
//  返回键 —— MD3 官方 IconButton
// =====================================================================

/**
 * 顶栏返回键 —— **官方 IconButton（填充 tonal 形态）+ 官方 Icon**。
 *
 * 以前是一个 Box 里放一个"‹"字符：字重、垂直居中、触摸热区全靠手动调，
 * 而且它不是图标，缩放时边缘会糊。现在形状、热区（48dp）、按压反馈都归官方管。
 */
@Composable
fun WM3BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onBack,
        modifier = modifier.size(34.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = WM3.cardHigh,
            contentColor = WM3.title
        )
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            modifier = Modifier.size(18.dp)
        )
    }
}

// =====================================================================
//  主按钮 / 滑杆 —— MD3 官方 Button / Slider
// =====================================================================

/**
 * 主按钮 —— 官方 [Button]。
 *
 * @param primary true = 主操作（蓝底白字）；false = 次要（卡片色底）
 * @param danger  危险操作（红底淡色）
 */
@Composable
fun WM3Button(
    text: String,
    primary: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val container = when {
        danger -> Color(0x2EFF453A)
        primary -> WM3.accent
        else -> WM3.cardHigh
    }
    val content = when {
        danger -> Color(0xFFFF453A)
        primary -> Color.White
        else -> WM3.title
    }
    M3Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 参数滑杆 —— 官方 [Slider]（带步进与加减号）。
 *
 * ★ 用 M3 的 Slider 而不是自己画：它的"握柄在弧面上随值移动"、
 *   加减号自动淡出、拖动时值气泡，都是官方实现里才有的细节。
 */
@Composable
fun WM3SliderRow(
    title: String,
    value: Int,
    range: IntRange,
    unit: String = "",
    onChange: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text(
            text = "$title　$value$unit",
            style = MaterialTheme.typography.bodySmall,
            color = WM3.sub,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 8.dp, bottom = 1.dp)
        )
        Slider(
            value = value,
            onValueChange = { v -> onChange(v.coerceIn(range)) },
            valueProgression = range,
            increaseIcon = {
                Text("+", style = MaterialTheme.typography.bodySmall, color = WM3.title)
            },
            decreaseIcon = {
                Text("−", style = MaterialTheme.typography.bodySmall, color = WM3.title)
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 一行小字说明（页脚那种）。 */
@Composable
fun WM3Note(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = WM3.sub,
            fontSize = 12.5.sp
        )
    }
}

/** 分组小标题。 */
@Composable
fun WM3Section(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 8.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = WM3.sub,
            fontSize = 12.5.sp
        )
    }
}

// =====================================================================
//  Button —— 与老调用点同签名的 MD3 版本
// =====================================================================

/**
 * 主按钮（MD3 官方形状）。
 *
 * ★ 为什么要取一个和旧组件**同名**的 `Button`：
 *   手表版里原来有 16 处 `Button(onClick = ..., modifier = ...) { Text(...) }`，
 *   每一处都改签名等于把 16 个地方逐个改错的机会。这里用同名包装 +
 *   把 WearApp / WearTools 里的旧 import 删掉，Kotlin 会优先解析同包的这个函数，
 *   调用点一行都不用动，但底下已经是 MD3 的 Button 了。
 *
 * ★ 默认主色（蓝底白字）；要次要/危险样式用 [WM3Button]。
 */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    M3Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = WM3.accent,
            contentColor = Color.White
        )
    ) {
        content()
    }
}
