package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.CloudAnnouncement

/**
 * AnnouncementCenterScreen —— 云端全部公告列表（2027-01-01 新增）。
 *
 * 三套界面共用；内容区自行滚动，外层顶栏/返回按钮由各自界面提供。
 * 展示云端 announcement.json 里保留的全部公告（含历史），支持公告图片、外部链接，
 * 并可手动刷新云端公告。
 */
@Composable
fun AnnouncementCenterScreen(ctx: Context) {
    val themeId = ThemeCenter.currentId(ctx)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(ctx) }
    val notices = CloudAnnouncement.all.value
    val current = CloudAnnouncement.current.value
    val refreshing = CloudAnnouncement.refreshing.value
    val err = CloudAnnouncement.lastError.value
    val muted = CloudAnnouncement.muted.value

    LaunchedEffect(Unit) {
        CloudAnnouncement.init(ctx)
        // 进入页面先拉一次，保证看到的是云端最新列表
        CloudAnnouncement.refreshAsync(ctx)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp)
            .padding(top = 4.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = "云端公告",
                    style = TextStyle(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.onSurface
                    )
                )
                BasicText(
                    text = "共 ${notices.size} 条 · 由官方地址实时下发",
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        color = theme.onSurface.copy(alpha = 0.55f)
                    )
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(theme.primary.copy(alpha = 0.14f))
                    .clickable(enabled = !refreshing) { CloudAnnouncement.refreshNow(ctx) }
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            ) {
                BasicText(
                    text = if (refreshing) "刷新中…" else "刷新",
                    style = TextStyle(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.primary
                    )
                )
            }
        }

        if (err.isNotBlank()) {
            BasicText(
                text = err,
                modifier = Modifier.padding(horizontal = 2.dp),
                style = TextStyle(fontSize = 10.sp, color = theme.primary)
            )
        }

        if (notices.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(theme.surface.copy(alpha = 1f))
                    .border(1.dp, theme.onSurface.copy(alpha = 0.07f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BasicText(
                    text = "暂时没有云端公告",
                    style = TextStyle(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "连接网络后点「刷新」获取官方公告",
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        color = theme.onSurface.copy(alpha = 0.55f)
                    )
                )
            }
        }

        notices.forEach { n ->
            val isCurrent = current != null && n.id == current.id
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(theme.surface.copy(alpha = 1f))
                    .border(
                        1.dp,
                        if (isCurrent) theme.primary.copy(alpha = 0.28f) else theme.onSurface.copy(alpha = 0.07f),
                        RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 11.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = n.title,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = theme.onSurface
                        ),
                        maxLines = 2
                    )
                    if (isCurrent) {
                        Box(
                            Modifier
                                .padding(start = 6.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(theme.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            BasicText(
                                text = "当前",
                                style = TextStyle(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = theme.primary
                                )
                            )
                        }
                    }
                }
                if (n.updatedAt.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        text = "更新于 ${n.updatedAt}",
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = theme.onSurface.copy(alpha = 0.46f)
                        )
                    )
                }
                if (n.image.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    AnnouncementImage(
                        url = n.image,
                        modifier = Modifier.fillMaxWidth().height(104.dp),
                        corner = 12
                    )
                }
                Spacer(Modifier.height(7.dp))
                BasicText(
                    text = n.text,
                    modifier = Modifier.fillMaxWidth(),
                    style = TextStyle(
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        color = theme.onSurface.copy(alpha = 0.84f)
                    )
                )
                if (n.link.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    AnnouncementLinkPill(
                        ctx = ctx,
                        url = n.link,
                        label = n.linkText.ifBlank { "查看详情" },
                        accent = theme.primary
                    )
                }
            }
        }

        // 每次启动弹出公告的开关（选「不再提醒」后在这里也能重新开启）
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(theme.onSurface.copy(alpha = 0.05f))
                .clickable {
                    if (muted) CloudAnnouncement.unmute(ctx)
                    else CloudAnnouncement.mute(ctx, current)
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = if (muted) "启动公告提醒：已关闭" else "启动公告提醒：已开启",
                modifier = Modifier.weight(1f),
                style = TextStyle(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.onSurface
                )
            )
            BasicText(
                text = if (muted) "点此恢复" else "点此不再提醒",
                style = TextStyle(
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = theme.primary
                )
            )
        }

        BasicText(
            text = "公告来自官方地址，保留历史版本；支持在公告里设置链接与图片。每次启动都会提醒，除非选择「不再提醒」。",
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp),
            style = TextStyle(
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = theme.onSurface.copy(alpha = 0.45f)
            )
        )
    }
}
