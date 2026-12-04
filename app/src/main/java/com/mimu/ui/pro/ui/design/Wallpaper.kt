package com.mimu.ui.pro.ui.design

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
object Wallpaper {

    private const val PREF = "mimu_settings"
    private const val K_KIND = "bg_kind"     // 0 = 内置, 1 = 自定义图片
    private const val K_INDEX = "bg_index"
    private const val K_MOTION = "bg_motion" // 1 = 动态
    private const val K_FILE = "bg_file"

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

    fun motion(c: Context): Boolean =
        c.getSharedPreferences(PREF, 0).getInt(K_MOTION, 0) == 1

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
        c.getSharedPreferences(PREF, 0).edit()
            .putInt(K_KIND, 0)
            .putInt(K_INDEX, index.coerceIn(0, presets.size - 1))
            .putInt(K_MOTION, if (!motion) 0 else if (fast) 2 else 1)
            .apply()
    }

    fun setCustom(c: Context, uri: Uri): Boolean = try {
        val f = customFile(c)
        c.contentResolver.openInputStream(uri)?.use { input ->
            f.outputStream().use { out -> input.copyTo(out) }
        } ?: return false
        c.getSharedPreferences(PREF, 0).edit().putInt(K_KIND, 1).apply()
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
        val idx = remember { index(c) }
        val p = presets[idx]
        val moving = remember { motion(c) || motionFast(c) }
        val fast = remember { motionFast(c) }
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
    if (Wallpaper.useCustom(ctx)) {
        val f = Wallpaper.customFile(ctx)
        val bmp = remember(f.length()) {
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
    if (!Wallpaper.usePreset(ctx) && !Wallpaper.useCustom(ctx)) {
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
    if (!Wallpaper.usePreset(ctx)) return
    androidx.compose.foundation.layout.Box(
        modifier.fillMaxSize().background(Wallpaper.brush(ctx))
    )
}
