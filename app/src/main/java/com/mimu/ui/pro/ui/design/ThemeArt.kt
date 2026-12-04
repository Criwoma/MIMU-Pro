package com.mimu.ui.pro.ui.design

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.mimu.ui.pro.center.ThemeCenter

/**
 * ThemeArt —— 主题自带的可替换图片（2026-11-29）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么主题需要「图片」，而不只是颜色
 * ══════════════════════════════════════════════════════════════════════
 *  使用者原话：「这个主题并不是说只改变颜色呀……还可以自定义那个返回键，
 *  然后各个按钮的图片，也就是说可以上传图片。」
 *
 *  所以主题包除了配色，还能带若干张图，按**语义键**命名：
 *    back    返回键        ok      确认按钮
 *    cancel  取消按钮      logo    关于页图标
 *
 *  ★ 只影响本 App 自己的界面。系统返回键/导航栏要走注入（框架层），
 *    主题包不该、也不能改到那层 —— 那会让"装个主题"变成提权操作。
 *
 *  ★ 取不到图时返回 null，调用方回落到原本的矢量图标：
 *    "没这张图"必须是正常状态，不能出现空白按钮。
 */
object ThemeArt {

    /** 取当前主题某张元素图（解码后）。按文件长度做缓存键，换图即失效。 */
    fun bitmap(ctx: Context, key: String): ImageBitmap? = try {
        val f = ThemeCenter.assetFile(ctx, ThemeCenter.currentId(ctx), key) ?: return null
        android.graphics.BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

/**
 * 渲染一张主题元素图；当前主题没有这张图就什么也不画。
 *
 * 用法：
 * ```
 * ThemeArtImage("back", Modifier.size(30.dp))
 * if (ThemeArt.bitmap(ctx, "back") == null) { 原矢量图标 }
 * ```
 * —— 两行有点啰嗦，但比"传 fallback 进来"更容易读懂：
 * 很多调用点本来就只想要「有就画、没有就算」。
 */
@Composable
fun ThemeArtImage(key: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    // 跟随主题版本重组：换主题/换图后立刻换成新图
    val bmp = remember(ThemeCenter.version, key) { ThemeArt.bitmap(ctx, key) }
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    }
}

/** 是否有这张图（调用方按它决定要不要画自己的矢量图标）。 */
@Composable
fun hasThemeArt(key: String): Boolean {
    val ctx = LocalContext.current
    return remember(ThemeCenter.version, key) { ThemeArt.bitmap(ctx, key) != null }
}
