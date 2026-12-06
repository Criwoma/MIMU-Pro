package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.WenKaiFont

/**
 * WenKaiScreen —— 楷体（霞鹜文楷）的下载与保存。
 *
 * ★ 为什么单独做一页：
 *   字体是 26 MB 的可选资源，自动下载只在后台悄悄进行；想主动下、想看看
 *   下到哪了、想把它拷到别处用，都需要一个能看见状态的地方。
 *   这一页就是那个地方：状态、路径、两个动作，不多不少。
 */
@Composable
fun WenKaiScreen(a: Context) {
    val theme = remember { ThemeCenter.current(a) }
    var ready by remember { mutableStateOf(WenKaiFont.isReady(a)) }
    var saved by remember { mutableStateOf<String?>(null) }
    var clicked by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(12.dp))
            BasicText(
                text = if (ready) "已就绪 · 标题已使用楷体" else "尚未下载",
                style = TextStyle(fontSize = 13.sp, color = theme.onSurface.copy(alpha = 0.62f))
            )
            Spacer(Modifier.height(10.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(theme.surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicText(
                    text = "霞鹜文楷（LXGW WenKai），SIL OFL 授权，单文件约 26 MB。\n" +
                        "不放进安装包里：为几个标题把包撑大三成不值得。联网时后台下一份，" +
                        "存在应用私有目录，只给标题用。\n" +
                        "「保存到本地」会复制一份到 下载/MIMUPro/，方便在文件管理器里取走。",
                    style = TextStyle(
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = theme.onSurface.copy(alpha = 0.82f)
                    )
                )
            }

            Spacer(Modifier.height(14.dp))
            Btn("立即下载", theme.primary, Color.White) {
                clicked = true
                WenKaiFont.ensure(a)
            }
            Spacer(Modifier.height(8.dp))
            Btn("刷新状态", theme.surface, theme.onSurface) {
                ready = WenKaiFont.isReady(a)
            }
            Spacer(Modifier.height(8.dp))
            Btn(
                "保存到本地",
                if (ready) theme.surface else theme.surface.copy(alpha = 0.5f),
                theme.onSurface.copy(alpha = if (ready) 1f else 0.4f)
            ) {
                if (ready) saved = WenKaiFont.saveToDownloads(a)
            }

            if (saved != null) {
                Spacer(Modifier.height(10.dp))
                BasicText(
                    text = "已保存：$saved",
                    style = TextStyle(fontSize = 11.5.sp, color = theme.onSurface.copy(alpha = 0.6f))
                )
            } else if (clicked && !ready) {
                Spacer(Modifier.height(10.dp))
                BasicText(
                    text = "下载在后台进行，几十秒后点「刷新状态」；失败会在下次启动时重试。",
                    style = TextStyle(fontSize = 11.5.sp, color = theme.onSurface.copy(alpha = 0.5f))
                )
            }

            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun Btn(text: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = fg)
        )
    }
}
