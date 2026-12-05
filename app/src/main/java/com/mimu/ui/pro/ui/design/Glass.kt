package com.mimu.ui.pro.ui.design

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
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
 *    ① 半透明底色（alpha 由使用者调，默认 0.82 —— 太透会看不清字，太实就没有玻璃感）
 *    ② 1dp 的顶部高光边（玻璃的"厚度"）
 *    ③ 底下必须有**会滚动的内容**：玻璃只有在内容从它后面经过时才成立，
 *       这也是为什么 AppRoot 的页面底色改成了渐变、顶栏和底栏都盖在内容之上。
 *
 *  ★ 透明度是**全局一个值**：改一处，顶栏 / 底栏 / 顶栏玻璃全部同步，
 *    不会出现"底栏透了、顶栏还是实心"的割裂感。
 */
object Glass {

    private const val PREF = "mimu_settings"
    private const val KEY_ALPHA = "glass_alpha"
    /** 毛玻璃总开关（外观 → 毛玻璃）。true = 保留玻璃质感，false = 全程序实色。 */
    private const val KEY_ON = "glass_on"

    /** 默认 82%：既能看出背后有东西，又不影响正文对比度。 */
    // ★ 2026-11-29 调整：默认从 0.82 降到 0.62 —— 0.82 叠在浅色渐变上几乎不透，
    //   视觉上就是一块白板。下限放到 0.25 让"很透"这一端真的能到，
    //   上限 0.95 对应"几乎不透明"，滑杆两端都有实际意义。
    const val DEF = 0.62f
    const val MIN = 0.25f
    const val MAX = 0.95f

    /** 浓度以百分数（Int）落盘，与外观页那根滑杆共用同一份数据。 */
    private const val DEF_PCT = 62

    fun read(c: Context): Float = try {
        // ★ 2026-12-05 修：外观页写的是 putInt(30..100)，这里原本用 getFloat 读。
        //   同一个 key 用两种类型读写会在取值时抛 ClassCastException，
        //   被 catch 吃掉之后**永远返回默认值** —— 滑杆拖了也等于没拖。
        //   现在统一按 Int 读写，再换算成 0~1 的比例。
        val pct = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getInt(KEY_ALPHA, DEF_PCT)
        (pct / 100f).coerceIn(MIN, MAX)
    } catch (_: Throwable) {
        DEF
    }

    fun write(c: Context, v: Float) {
        try {
            val pct = (v.coerceIn(MIN, MAX) * 100).toInt()
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putInt(KEY_ALPHA, pct).apply()
        } catch (_: Throwable) {
        }
    }

    /**
     * 毛玻璃总开关。
     *
     * ★ 2026-12-05：这个开关必须**被所有玻璃图层读到**才有意义。
     *   之前只有底栏那一处 GlassSurface 读它，而页面真正看得见的背景
     *   是 WallpaperLayer 的渐变 + 光斑 —— 关掉开关只让底栏从半透明变实色，
     *   肉眼几乎分不出来，表现就是"关了跟没关一样"。
     */
    fun isOn(c: Context): Boolean = try {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)
    } catch (_: Throwable) {
        true
    }
}

/** 当前玻璃透明度；页面里读它来做合成。 */
val LocalGlassAlpha = compositionLocalOf { Glass.DEF }

/**
 * 全局 Haze 状态（2026-11-29 引入开源库）。
 *
 * ★ 为什么现在才引：使用者明确要求"毛玻璃直接用别人开源做好的库"。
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


/**
 * 玻璃的"磨砂颗粒"（2026-11-29 优化）。
 *
 * ★ 为什么需要它：这台设备是 API 27，没有 RenderEffect，做不出真模糊。
 *   但人眼判断"这是不是玻璃"并不只靠模糊 —— **颗粒感 + 边缘高光**同样关键。
 *   在一块 94% 白的板子叠几层极淡的随机噪点，观感立刻从"半透明白块"
 *   变成"磨砂玻璃"，这是 iOS / HyperOS 在很多低算力设备上的做法。
 *
 * ★ 成本：噪点图只生成一次（96×96 ARGB），用 BitmapShader 平铺，
 *   不参与每帧计算；alpha 控制在 3% 以内，不影响正文对比度。
 */
private val glassNoise: ShaderBrush by lazy {
    val size = 96
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val px = IntArray(size * size)
    val rnd = java.util.Random(20261129L)
    for (i in px.indices) {
        // 一半像素微微提亮、一半微微压暗，整体透明度 0~7
        val white = rnd.nextBoolean()
        val a = rnd.nextInt(8)
        px[i] = if (white) (a shl 24) or 0x00FFFFFF else (a shl 24)
    }
    bmp.setPixels(px, 0, size, 0, 0, size, size)
    ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/**
 * 磨砂玻璃修饰符：底色 → 颗粒 → 顶部高光。
 *
 * @param color 底色（一般传 surface）
 * @param alpha 底色不透明度（已经算过使用者浓度）
 */
@Composable
fun Modifier.frostedGlass(color: Color, alpha: Float, shape: Shape): Modifier =
    this
        .clip(shape)
        .background(color.copy(alpha = alpha))
        // ① 颗粒：磨砂质感的主体
        .background(glassNoise)
        // ② 顶部高光：光源在上方，玻璃上沿会亮一点、下沿沉一点
        .background(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.22f),
                0.45f to Color.White.copy(alpha = 0.04f),
                1f to Color.Black.copy(alpha = 0.05f)
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.72f), Color.White.copy(alpha = 0.10f))
            ),
            shape = shape
        )

/** 页面底色渐变（玻璃要有东西可以"透"，纯色底做不出层次）。 */
/** 颜色混合：把 [over] 按 [ratio] 混进来（给底色染色用）。 */
private fun Color.blend(over: Color, ratio: Float): Color {
    val r = ratio.coerceIn(0f, 1f)
    return Color(
        red = red * (1 - r) + over.red * r,
        green = green * (1 - r) + over.green * r,
        blue = blue * (1 - r) + over.blue * r,
        alpha = alpha * (1 - r) + over.alpha * r
    )
}

@Composable
fun glassBackdrop(): Brush {
    val base = MiuixTheme.colorScheme.background
    // ★ 2026-11-29 第四次调（关键）：**底色本身太白了，玻璃透过去还是白**。
    //   半透明卡片能透出什么，取决于它背后是什么颜色；底色 #F2F3F5 几乎是白纸，
    //   卡片 60% 白叠上去 = 视觉上依然是一块白板。
    //   这里把底色染成极淡的蓝→紫渐变（不是加饱和度，只是让"背后有色"），
    //   卡片透出来才有冷暖差，磨砂质感才成立。
    return Brush.verticalGradient(
        0f to base.blend(Color(0xFFE7EEFC), 0.55f),
        0.42f to base.blend(Color(0xFFF0ECFB), 0.45f),
        1f to base.blend(Color(0xFFE9E6F8), 0.5f)
    )
}

/**
 * 页面底色的**光斑层**（2026-11-29）。
 *
 * ★ 关键认知：半透明卡片之所以看起来像玻璃，是因为**背后有东西在动/有色块**。
 *   如果背景是一整块纯色渐变，94% 白的卡片后面什么都看不出来，
 *   再调透明度也只会"变灰"，不会"变玻璃"。
 *   这里在底色上压两团极淡的径向色斑（蓝 / 紫），卡片透过去就有了冷暖层次，
 *   滚动时视线移动，玻璃的"通透感"才成立。
 */
fun Modifier.glassBlobs(): Modifier = this.drawWithCache {
    // ★ 2026-11-29 性能：两个径向渐变按尺寸缓存（尺寸不变就不再重建）
    val w = size.width
    val h = size.height
    val blue = Brush.radialGradient(
        colors = listOf(Color(0x663482FF), Color(0x003482FF)),
        center = Offset(w * 0.18f, h * 0.12f),
        radius = w * 0.72f
    )
    val purple = Brush.radialGradient(
        colors = listOf(Color(0x557C3AED), Color(0x007C3AED)),
        center = Offset(w * 0.9f, h * 0.82f),
        radius = w * 0.66f
    )
    onDrawBehind {
        drawCircle(blue, w * 0.72f, Offset(w * 0.18f, h * 0.12f))
        drawCircle(purple, w * 0.66f, Offset(w * 0.9f, h * 0.82f))
    }
}
