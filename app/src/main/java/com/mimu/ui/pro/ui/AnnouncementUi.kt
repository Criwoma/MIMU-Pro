package com.mimu.ui.pro.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** 打开公告里的外部链接（补全 https://，失败不崩溃）。 */
internal fun openAnnouncementUrl(ctx: Context, raw: String) {
    val url = raw.trim().let {
        if (it.isEmpty()) return
        if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
    }
    try {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
    } catch (_: Throwable) {
    }
}

private fun loadRemoteBitmap(url: String): ImageBitmap? = try {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 5_000
        readTimeout = 7_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "MIMUPro-Announcement")
    }
    try {
        if (conn.responseCode in 200..299) {
            conn.inputStream.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        } else null
    } finally {
        conn.disconnect()
    }
} catch (_: Throwable) {
    null
}

/** 公告里设置的图片：异步下载并完整等比显示（Fit），绝不裁切，失败/空地址时不占位。 */
@Composable
internal fun AnnouncementImage(
    url: String,
    modifier: Modifier = Modifier,
    corner: Int = 12
) {
    if (url.isBlank()) return
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) { loadRemoteBitmap(url) }
    }
    val bmp = bitmap ?: return
    Image(
        bitmap = bmp,
        contentDescription = "公告图片",
        contentScale = ContentScale.Fit,
        modifier = modifier.clip(RoundedCornerShape(corner.dp))
    )
}

/** 公告链接按钮：小巧的胶囊文字按钮，点击用系统浏览器打开。 */
@Composable
internal fun AnnouncementLinkPill(
    ctx: Context,
    url: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    if (url.isBlank()) return
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.13f))
            .clickable { openAnnouncementUrl(ctx, url) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = label.ifBlank { "查看详情" } + " ↗",
            style = TextStyle(
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = accent
            ),
            maxLines = 1
        )
    }
}
