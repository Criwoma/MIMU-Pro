package com.mimu.ui.pro.ui.design

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import android.os.Build
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Glass —— 全局「毛玻璃」凭证（2026-11-28 新增）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么是"半透明 + 高光描边"而不是真模糊
 * ══════════════════════════════════════════════════════════════════════
 *  这台设备是 Android 8.1（API 27）：实时高斯模糊只有 RenderEffect（31+）
 *  或 RenderScript（已废弃）能做，两者都没有。任何号称"模糊"的库在 31 以下
 *  都会退化成噪声叠加，比不做还脏（AppRoot 的 GlassSurface 注释里也写过同一件事）。
 *
 *  所以整套玻璃观感靠三样东西合成：
 *    ① 半透明底色（alpha 由用户调，默认 0.82 —— 太透会看不清字，太实就没有玻璃感）
 *    ② 1dp 的顶部高光边（玻璃的"厚度"）
 *    ③ 底下必须有**会滚动的内容**：玻璃只有在内容从它后面经过时才成立，
 *       这也是为什么 AppRoot 的页面底色改成了渐变、顶栏和底栏都盖在内容之上。
 *
 *  ★ 透明度是**全局一个值**：改一处，顶栏 / 底栏 / 顶栏玻璃全部同步，
 *    不会出现"底栏透了、顶栏还是实心"的割裂感。
 */
object Glass {

    private const val PREF = "mimu_settings"
    private const val KEY = "glass_alpha"

    /** 默认 82%：既能看出背后有东西，又不影响正文对比度。 */
    const val DEF = 0.82f
    const val MIN = 0.55f
    const val MAX = 0.96f

    fun read(c: Context): Float = try {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getFloat(KEY, DEF).coerceIn(MIN, MAX)
    } catch (_: Throwable) {
        DEF
    }

    fun write(c: Context, v: Float) {
        try {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putFloat(KEY, v.coerceIn(MIN, MAX)).apply()
        } catch (_: Throwable) {
        }
    }
}

/** 当前玻璃透明度；页面里读它来做合成。 */
val LocalGlassAlpha = compositionLocalOf { Glass.DEF }

/**
 * 全局 Haze 状态（2026-11-29 引入开源库）。
 *
 * ★ 为什么现在才引：用户明确要求"毛玻璃直接用别人开源做好的库"。
 *   Haze 是 Compose 生态里最完整的实现，做法是：
 *     · 内容侧 `Modifier.hazeSource(state)` 把这一层登记成"被模糊源"；
 *     · 玻璃侧 `Modifier.hazeEffect(state)` 对它取景做模糊。
 *
 * ★ 必须说清楚的事实：**真模糊依赖 RenderEffect，要求 API 31+**。
 *   这块表是 Android 8.1（API 27），Haze 在上面会自动降级成"半透明 + 着色"——
 *   观感和我们原来手写的那层玻璃**完全等价**，不会变好看，也不会变差。
 *   引入它的意义是：换到 31+ 的设备/系统上，同一个组件直接就是真模糊，
 *   不用再改一次代码。所以 GlassSurface 里做了双路：能模糊就模糊，不能就退回原来的合成。
 */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

/** 是否支持真模糊（API 31+ 才有 RenderEffect）。 */
val hazeSupported: Boolean get() = Build.VERSION.SDK_INT >= 31

/**
 * 一块玻璃：半透明底 + 高光描边。
 *
 * @param color  底色（一般传 surface / background）
 * @param alpha  透明度（不传就跟随全局设置）
 */
@Composable
fun glassSurface(
    color: Color,
    shape: Shape = RoundedCornerShape(18.dp),
    alpha: Float = LocalGlassAlpha.current
): Modifier {
    val haze = LocalHazeState.current
    val base = Modifier
        .clip(shape)
        .background(color.copy(alpha = alpha))
    // API 31+ 且挂了 HazeState：叠一层真模糊；否则保持原来的"半透明 + 高光"
    val withBlur = if (haze != null && hazeSupported) {
        base.hazeEffect(state = haze)
    } else {
        base
    }
    return withBlur
        // 顶部高光：一条极淡的白边，模拟玻璃边缘的折射
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.06f))
            ),
            shape = shape
        )
}

/** 页面底色渐变（玻璃要有东西可以"透"，纯色底做不出层次）。 */
@Composable
fun glassBackdrop(): Brush {
    val base = MiuixTheme.colorScheme.background
    return Brush.verticalGradient(
        0f to base,
        0.42f to base,
        1f to base.copy(
            red = (base.red * 0.94f).coerceIn(0f, 1f),
            green = (base.green * 0.95f).coerceIn(0f, 1f),
            blue = (base.blue * 0.97f).coerceIn(0f, 1f),
            alpha = base.alpha
        )
    )
}
