package com.mimu.ui.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * HxDivider —— 列表条目之间的分隔线，澎湃 OS / HyperOS 的形态。
 *
 * ★ 为什么不用 miuix 自带的 `HorizontalDivider()`：
 *   0.8.8 的 `HorizontalDivider` 内部用 `PathEffect.dashPathEffect` 画的是**虚线**
 *   （反编译 `DividerKt` 能看到 PathEffect 引用）。这在设置列表里会显得很「工具软件」，
 *   而 HyperOS 的设置页用的是**一条 1px 实线，并且左侧留出与文字对齐的内缩**。
 *
 * ★ 两个细节决定了它像不像 HyperOS：
 *   1. 真的画 1 个**物理像素**（`1f.toDp()`），不是 1dp —— 这台表 192dpi 下 1dp=2px，
 *      2px 的线在浅色卡片上又粗又脏。
 *   2. 左侧内缩默认 16dp，与 `Card` 内 16dp 的内容边距对齐；线不顶到卡片圆角，
 *      这是 HyperOS 列表最明显的特征。
 *
 * 颜色统一取 `colorScheme.dividerLine`，深浅色主题都跟着走，不用各处写色值。
 */
@Composable
fun HxDivider(
    startIndent: Dp = 16.dp,
    endIndent: Dp = 0.dp
) {
    // 1 个物理像素对应多少 dp（192dpi 上是 0.5dp）
    val hairline = with(LocalDensity.current) { 1f.toDp() }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = startIndent, end = endIndent)
            .height(hairline)
            .background(MiuixTheme.colorScheme.dividerLine)
    )
}
