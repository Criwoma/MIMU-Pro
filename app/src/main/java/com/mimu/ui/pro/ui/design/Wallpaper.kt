package com.mimu.ui.pro.ui.design

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.lerp
import com.mimu.ui.pro.ui.GlassState
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用背景层（主题底色 / 主题背景图）。
 * 动态壁纸功能已删除，这里只保留跟随当前主题的背景兜底。
 */
@Composable
fun WallpaperLayer(ctx: Context, modifier: Modifier = Modifier) {
    val glassOn = remember(GlassState.version) { Glass.isOn(ctx) }
    if (!glassOn) {
        Box(
            modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.background)
        )
        return
    }
    val th = com.mimu.ui.pro.center.ThemeCenter.current(ctx)

    val themeBg = remember(th.id) { com.mimu.ui.pro.center.ThemeCenter.bgImage(ctx, th.id) }
    if (themeBg != null) {
        val bmp = remember(themeBg.length()) {
            runCatching { BitmapFactory.decodeFile(themeBg.absolutePath) }.getOrNull()
        }
        if (bmp != null) {
            val veil = if (th.scrim > 0f) th.scrim else 0.22f
            Box(modifier.fillMaxSize()) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(th.background.copy(alpha = veil))
                )
            }
            return
        }
    }

    val bg = remember(th.id) {
        Brush.verticalGradient(
            listOf(th.background, lerp(th.background, th.primary, 0.18f))
        )
    }
    val blob = remember(th.id) {
        Brush.radialGradient(
            listOf(th.primary.copy(alpha = 0.22f), th.primary.copy(alpha = 0f))
        )
    }
    Box(
        modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                val c = Offset(size.width * 0.22f, size.height * 0.14f)
                drawCircle(brush = blob, radius = size.width * 0.7f, center = c)
            }
    )
}
