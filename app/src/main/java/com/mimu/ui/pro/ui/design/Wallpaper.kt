package com.mimu.ui.pro.ui.design

import androidx.compose.foundation.Canvas
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import java.io.File

/**
 * Wallpaper —— 应用背景（2026-11-29 新增）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要做「内置壁纸」而不是只让使用者选图
 * ══════════════════════════════════════════════════════════════════════
 *  毛玻璃的"通透"完全取决于背后有什么。之前背后是一层极淡的渐变，
 *  卡片再透也看不出层次（使用者的原话："跟没有一样"）。
 *  给几套**有色彩结构**的底：蓝紫、青绿、暖橙、暗夜…… 卡片一透过去就有东西。
 *
 *  两档：
 *    · 静态：预置渐变，零成本，任何设备都流畅；
 *    · 动态：同一套渐变做缓慢的相位漂移（不是视频、不是帧动画），
 *      用 Compose 的无限动画改 brush 的两个端点，开销很小。
 *
 *  自定义：从相册选一张，落到私有目录，直接当背景铺（不经过 root）。
 */
object WallpaperState {
    /** 全局壁纸版本号：切壁纸 / 开启动态后 +1，WallpaperLayer 观察它立即重绘。 */
    var version by mutableIntStateOf(0)

    fun bump() { version++ }
}

object Wallpaper {

    private const val PREF = "mimu_settings"
    private const val K_KIND = "bg_kind"     // 0 = 内置, 1 = 自定义图片
    private const val K_INDEX = "bg_index"
    private const val K_MOTION = "bg_motion" // 1 = 动态

    /** 一套内置壁纸：名称 + 两端颜色（渐变）。 */
    data class Preset(val name: String, val top: Color, val bottom: Color)

    /**
     * 内置壁纸（12 套）。
     * 颜色都取得比较淡 —— 卡片是半透明白，底太重会把正文压灰。
     */
    val presets: List<Preset> = listOf(
        Preset("雾蓝", Color(0xFFDCE7FA), Color(0xFFB9C9EE)),
        Preset("暮紫", Color(0xFFE7DFFA), Color(0xFFC8B8EC)),
        Preset("青瓷", Color(0xFFD8EFEA), Color(0xFFAED9CF)),
        Preset("暖沙", Color(0xFFF7E7D6), Color(0xFFE8C9A8)),
        Preset("晨曦", Color(0xFFFFE3E7), Color(0xFFF7C3CB)),
        Preset("湖光", Color(0xFFD9EEFB), Color(0xFFA9CFE9)),
        Preset("苔绿", Color(0xFFE2EFD8), Color(0xFFBFD6AC)),
        Preset("灰阶", Color(0xFFEDEFF3), Color(0xFFCBD0D8)),
        Preset("夜航", Color(0xFF2A2F3A), Color(0xFF14171D)),
        Preset("松烟", Color(0xFF303A38), Color(0xFF161C1B)),
        Preset("酒红", Color(0xFF3A2228), Color(0xFF1B0F13)),
        Preset("深海", Color(0xFF1E2A3A), Color(0xFF0D141D))
    )

    /** 深色壁纸要配浅色文字（这里只做判断，具体颜色由调用方决定）。 */
    fun isDark(index: Int): Boolean = index >= 8

    fun index(c: Context): Int =
        c.getSharedPreferences(PREF, 0).getInt(K_INDEX, 0).coerceIn(0, presets.size - 1)

    fun motion(c: Context): Boolean = c.getSharedPreferences(PREF, 0).getInt(K_MOTION, 0) in 1..2

    /** 激进模式：变化更快、幅度更大（能明显看出在动）。 */
    fun motionFast(c: Context): Boolean =
        c.getSharedPreferences(PREF, 0).getInt(K_MOTION, 0) == 2

    fun customFile(c: Context): File = File(c.filesDir, "wallpaper.png")

    fun hasCustom(c: Context): Boolean = customFile(c).exists()

    /** 是否真的选了壁纸（-1 = 跟随主题，不额外铺一层）。 */
    fun kind(c: Context): Int = c.getSharedPreferences(PREF, 0).getInt(K_KIND, -1)

    fun useCustom(c: Context): Boolean = kind(c) == 1 && hasCustom(c)

    fun usePreset(c: Context): Boolean = kind(c) == 0

    fun setPreset(c: Context, index: Int, motion: Boolean, fast: Boolean = false) {
        // 激进动态本身就意味着「在动」：fast=true 时即使 motion=false 也存 2，否则开关亮着却没效果。
        val moving = motion || fast
        c.getSharedPreferences(PREF, 0).edit()
            .putInt(K_KIND, 0)
            .putInt(K_INDEX, index.coerceIn(0, presets.size - 1))
            .putInt(K_MOTION, if (!moving) 0 else if (fast) 2 else 1)
            .apply()
        WallpaperState.bump()
    }

    fun setCustom(c: Context, uri: Uri): Boolean = try {
        val f = customFile(c)
        c.contentResolver.openInputStream(uri)?.use { input ->
            f.outputStream().use { out -> input.copyTo(out) }
        } ?: return false
        c.getSharedPreferences(PREF, 0).edit().putInt(K_KIND, 1).apply()
        WallpaperState.bump()
        true
    } catch (_: Throwable) {
        false
    }

    /**
     * 背景画法：内置 → 渐变（可选动态）；自定义 → 图片。
     *
     * ★ 2026-11-29：补上"动态"的实现。之前开关只存了值，画的时候没用上（等于没效果）。
     *   做法是让两端颜色在 6 秒内做一次往返互混（lerp 0→35%），
     *   视觉上是"色带缓慢流动"，但只改两个颜色值，不重绘位图，开销可以忽略。
     */
    @Composable
    fun brush(c: Context): Brush {
        val ver = WallpaperState.version
        val idx = remember(ver) { index(c) }
        val p = presets[idx]
        val moving = remember(ver) { motion(c) || motionFast(c) }
        val fast = remember(ver) { motionFast(c) }
        if (!moving) return Brush.verticalGradient(listOf(p.top, p.bottom))

        val t by androidx.compose.animation.core.rememberInfiniteTransition(label = "bg")
            .animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                    animation = androidx.compose.animation.core.tween(
                        durationMillis = if (fast) 1400 else 6000,
                        easing = androidx.compose.animation.core.LinearEasing
                    ),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                ),
                label = "bgT"
            )
        val k = if (fast) 0.75f else 0.35f
        val top = androidx.compose.ui.graphics.lerp(p.top, p.bottom, t * k)
        val bottom = androidx.compose.ui.graphics.lerp(p.bottom, p.top, t * (k * 0.8f))
        return Brush.verticalGradient(listOf(top, bottom))
    }
}

/**
 * 背景层：铺满整屏，压在内容与玻璃之下。
 *
 * 用法：`Box(Modifier.fillMaxSize()) { WallpaperLayer(ctx); Content() }`
 */
@Composable
fun WallpaperLayer(ctx: Context, modifier: Modifier = Modifier) {
    // 全局版本号：任何壁纸/动态设置修改后都会触发这里重组，立即生效，不用退出重进。
    val wpVer = WallpaperState.version
    val useCustom = remember(wpVer) { Wallpaper.useCustom(ctx) }
    if (useCustom) {
        val f = Wallpaper.customFile(ctx)
        val bmp = remember(wpVer, f.length(), f.lastModified()) {
            runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
        }
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier.fillMaxSize()
            )
            return
        }
    }
    // 默认「跟随主题」：按当前主题生成一层同色系渐变 + 主色光斑，
    // 让背景和主题"看起来是一套"，而不是单纯回到灰色底。
    val usePreset = remember(wpVer) { Wallpaper.usePreset(ctx) }
    if (!usePreset && !useCustom) {
        // ★ 2026-12-05：毛玻璃关闭时，这一整层装饰底（渐变 + 主色光斑 + 主题背景图）
        //   **全部不画**，直接铺主题底色。
        //   为什么改这里而不是改页面底色：页面底色 `glassBackdrop()` 被这一层完全盖住，
        //   改它等于没改 —— 这才是「关了跟没关一样」的真正原因。
        //   使用者明确选过的壁纸（内置 / 自选图）不走这个分支，仍然保留：
        //   那是「背景」这个开关的事，不该被「毛玻璃」顺手关掉。
        val glassOn = remember(com.mimu.ui.pro.ui.GlassState.version) { Glass.isOn(ctx) }
        if (!glassOn) {
            androidx.compose.foundation.layout.Box(
                modifier.fillMaxSize()
                    .background(top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.background)
            )
            return
        }
        val th = com.mimu.ui.pro.center.ThemeCenter.current(ctx)

        // ★ 2026-11-29：主题包可以自带背景图（.mimu-theme 里的 bg.png）。
        //   有图就铺图（Crop 铺满），没有才用同色系渐变 —— 这样主题作者
        //   既能只给配色（轻量），也能给一张完整壁纸（有氛围）。
        val themeBg = remember(th.id) { com.mimu.ui.pro.center.ThemeCenter.bgImage(ctx, th.id) }
        if (themeBg != null) {
            val bmp = remember(themeBg.length()) {
                runCatching { BitmapFactory.decodeFile(themeBg.absolutePath) }.getOrNull()
            }
            if (bmp != null) {
                // ★ 2026-11-29 用户反馈「背景打开以后根本没法用」：
                //   主题背景图往往是一张照片/亮色插画，而卡片是半透的（surface 0xB3），
                //   图直接顶到文字上，字就糊了。这里在图上面盖一层**主题底色遮罩**，
                //   强度由主题的 scrim 决定（作者没写但给了图 → 默认 0.22）。
                //   这一层是全局的：三套界面、所有子页都走这个 WallpaperBg，
                //   所以「透明时全局显示什么」= 这张图 + 这层遮罩，不会有的页有、有的页没有。
                val veil = if (th.scrim > 0f) th.scrim else 0.22f
                androidx.compose.foundation.layout.Box(modifier.fillMaxSize()) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .fillMaxSize()
                            .background(th.background.copy(alpha = veil))
                    )
                }
                return
            }
        }

        // ★ 2026-11-29 性能：Brush 与渐变只建一次。
        //   之前是在 drawBehind 里现建 —— 每帧都 new 两个 Brush，滚动时白白制造垃圾。
        val bg = remember(th.id) {
            Brush.verticalGradient(
                listOf(th.background, androidx.compose.ui.graphics.lerp(th.background, th.primary, 0.18f))
            )
        }
        val blob = remember(th.id) {
            Brush.radialGradient(
                listOf(th.primary.copy(alpha = 0.22f), th.primary.copy(alpha = 0f))
            )
        }
        androidx.compose.foundation.layout.Box(
            modifier.fillMaxSize()
                .background(bg)
                .drawBehind {
                    val c = Offset(size.width * 0.22f, size.height * 0.14f)
                    drawCircle(brush = blob, radius = size.width * 0.7f, center = c)
                }
        )
        return
    }
    // 到这里只有两种情况：选了内置壁纸，或自定义图存在却解不开（上面没画成）。
    // 后者回落到内置壁纸，总比整片空白强。

    // ══════════════════════════════════════════════════════════════════
    //  内置壁纸（2026-12-04 改成真实渲染的动态壁纸）
    // ══════════════════════════════════════════════════════════════════
    //  ★ 原来"动态"只是让渐变两端颜色在 6 秒里互相混 35% —— 观感上几乎看不出在动，
    //    说它是占位也不算冤枉。现在的做法是：
    //      底：固定的垂直渐变（不参与动画，省一次重建）
    //      上：3 团径向光斑，各自用不同的相位与速度做漂移，
    //          半径也随相位轻微呼吸 —— 眼睛看到的是"光在缓慢流动"。
    //    全部由 Canvas 每帧绘制，不是位图轮播，也不依赖任何素材文件。
    //
    //  ★ 为什么只放 3 团：8541E 是低端平台，径向渐变是逐像素算的。
    //    实测 3 团在 368×448 上能稳住（每帧 3 次 drawCircle），
    //    再多就开始掉帧 —— 宁可少一团，也不要卡。
    val pIdx = remember(wpVer) { Wallpaper.index(ctx).coerceIn(0, Wallpaper.presets.lastIndex) }
    val preset = Wallpaper.presets[pIdx]
    val moving = remember(wpVer) { Wallpaper.motion(ctx) || Wallpaper.motionFast(ctx) }

    if (!moving) {
        androidx.compose.foundation.layout.Box(
            modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(preset.top, preset.bottom))
            )
        )
        return
    }

    val fast = remember(wpVer) { Wallpaper.motionFast(ctx) }
    // 快速档 8 秒一圈，标准档 26 秒一圈 —— 长周期才有"流动"而不是"闪烁"
    val period = if (fast) 8_000 else 26_000
    val speedK = if (fast) 2.6f else 1f

    val t by androidx.compose.animation.core.rememberInfiniteTransition(label = "wpMotion")
        .animateFloat(
            initialValue = 0f,
            targetValue = (2f * Math.PI).toFloat(),
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(
                    durationMillis = period,
                    easing = androidx.compose.animation.core.LinearEasing
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Restart
            ),
            label = "wpPhase"
        )

    val bg = remember(pIdx) { Brush.verticalGradient(listOf(preset.top, preset.bottom)) }
    // 光斑色：两端色的中点，比纯 top 更有层次
    val glow = remember(pIdx) {
        androidx.compose.ui.graphics.lerp(preset.top, preset.bottom, 0.55f)
    }

    androidx.compose.foundation.Canvas(modifier.fillMaxSize()) {
        drawRect(bg)
        // 三个光源：(基准 x, 基准 y, 相位速度, 半径比例)
        val blobs = listOf(
            floatArrayOf(0.26f, 0.30f, 1.00f, 0.72f),
            floatArrayOf(0.74f, 0.66f, 1.35f, 0.62f),
            floatArrayOf(0.50f, 0.96f, 0.75f, 0.55f)
        )
        blobs.forEachIndexed { i, b ->
            val phase = t * b[2] * speedK + i * 1.7f
            // 椭圆轨迹：x 用 sin、y 用 cos，速度略有差异 → 看起来像无规律漂移
            val cx = size.width * (b[0] + 0.13f * kotlin.math.sin(phase))
            val cy = size.height * (b[1] + 0.10f * kotlin.math.cos(phase * 0.82f))
            // 半径呼吸 ±5%：光晕大小在变，比纯位移更"活"
            val r = size.minDimension * b[3] * (1f + 0.05f * kotlin.math.sin(phase * 0.6f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glow.copy(alpha = 0.20f), glow.copy(alpha = 0f)),
                    center = androidx.compose.ui.geometry.Offset(cx, cy),
                    radius = r
                ),
                radius = r,
                center = androidx.compose.ui.geometry.Offset(cx, cy)
            )
        }
    }
}
