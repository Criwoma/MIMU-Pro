package com.mimu.ui.pro.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.Root
import java.io.File

/**
 * ThemeMakerScreen —— 主题制作器（2026-11-29）。
 *
 * 这是 App 的第一个「插件」形态的功能：从插件中心装上后在这里打开，
 * 用可视化的界面调一套配色，所见即所得地预览、保存、导出。
 *
 * 为什么是「调色板 + 主色 + 圆角」而不是放三原色滑块：
 *   · 手表屏只有 368×448，塞四个 HSV 取色器根本点不准；
 *   · 绝大多数主题的差别就是"底色深浅 + 一个主色"，用预设底板 + 换主色
 *     已经覆盖了绝大部分想要的效果，而且怎么点都不会做出看不清字的配色。
 *   · 真要细调，走「网页编辑」（同一套参数，浏览器里可以慢慢挑）。
 */
@Composable
fun ThemeMakerScreen(a: Context, onBack: (() -> Unit)? = null) {
    val ctx = a
    val c = MiuixTheme.colorScheme

    // 底板：底色 / 卡片 / 文字三件套。主色单独可换。
    data class Base(val name: String, val bg: Color, val surface: Color, val on: Color)

    val bases = remember {
        listOf(
            Base("雾白", Color(0xFFF2F3F5), Color(0xB3FFFFFF), Color(0xFF0F0F10)),
            Base("暖沙", Color(0xFFF7E7D6), Color(0xB3FFF7EE), Color(0xFF3A2A18)),
            Base("青瓷", Color(0xFFE4EDEC), Color(0xB3F2F8F7), Color(0xFF12211E)),
            Base("晨粉", Color(0xFFFFE3E7), Color(0xB3FFF2F4), Color(0xFF3A1E22)),
            Base("苔绿", Color(0xFFE2EFD8), Color(0xB3F4FAEE), Color(0xFF1B2A16)),
            Base("夜航", Color(0xFF14171D), Color(0xB3262B33), Color(0xFFE8EEF6)),
            Base("深海", Color(0xFF1E2A3A), Color(0xB3253245), Color(0xFFE6F0FA)),
            Base("酒红", Color(0xFF3A2228), Color(0xB34A2C33), Color(0xFFFBE9EC))
        )
    }
    val accents = remember {
        listOf(
            Color(0xFF3482FF), Color(0xFFFF8A3D), Color(0xFFE0556E), Color(0xFF4C9A3F),
            Color(0xFF1F8A70), Color(0xFF8E6BF2), Color(0xFFE0A21C), Color(0xFF3FA9F5)
        )
    }

    var baseIdx by remember { mutableIntStateOf(0) }
    var accentIdx by remember { mutableIntStateOf(0) }
    var radius by remember { mutableIntStateOf(18) }

    val base = bases[baseIdx]
    val primary = accents[accentIdx]

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxWidth()) {
            if (onBack != null) {
                item {
                    Text(
                        text = "‹ 返回",
                        modifier = Modifier
                            .clickable(onClick = onBack)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.primary)
                    )
                }
            }

            // ── 实时预览 ──────────────────────────────────────────────
            item { SmallTitle("预览") }
            item {
                Box(
                    Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(radius.dp))
                        .background(base.bg)
                        .padding(12.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(primary)
                            )
                            Text(
                                text = "示例标题",
                                modifier = Modifier.padding(start = 8.dp),
                                style = androidx.compose.ui.text.TextStyle(
                                    fontSize = 14.sp, color = base.on
                                )
                            )
                        }
                        Box(
                            Modifier
                                .padding(top = 8.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape((radius - 4).coerceAtLeast(8).dp))
                                .background(base.surface)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "卡片正文 · 圆角 ${radius}dp · 主色已应用",
                                style = androidx.compose.ui.text.TextStyle(
                                    fontSize = 11.sp, color = base.on
                                )
                            )
                        }
                    }
                }
            }

            // ── 底板 ─────────────────────────────────────────────────
            item { SmallTitle("底板") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    bases.forEachIndexed { i, b ->
                        if (i > 0) HorizontalDivider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { baseIdx = i }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp, 22.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(1.dp, c.dividerLine, RoundedCornerShape(6.dp))
                                    .background(b.bg)
                            )
                            Text(
                                text = b.name,
                                modifier = Modifier.padding(start = 12.dp).weight(1f),
                                style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.onSurface)
                            )
                            if (i == baseIdx) Text(
                                text = "当前",
                                style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = primary)
                            )
                        }
                    }
                }
            }

            // ── 主色 ─────────────────────────────────────────────────
            item { SmallTitle("主色") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        accents.forEachIndexed { i, col ->
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(col)
                                    .border(
                                        width = if (i == accentIdx) 2.dp else 1.dp,
                                        color = if (i == accentIdx) c.onSurface else c.dividerLine,
                                        shape = RoundedCornerShape(50)
                                    )
                                    .clickable { accentIdx = i }
                            )
                        }
                    }
                }
            }

            // ── 圆角 ─────────────────────────────────────────────────
            item { SmallTitle("圆角") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Slider(
                            value = radius.toFloat(),
                            onValueChange = { radius = it.toInt() },
                            valueRange = 8f..32f,
                            steps = 23,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "当前 $radius dp",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                        )
                    }
                }
            }

            // ── 操作 ─────────────────────────────────────────────────
            item { SmallTitle("保存与分享") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    MakerRow("保存并启用", "存成「我的主题」，立刻全局生效") {
                        val t = ThemeCenter.saveCustom(
                            ctx,
                            name = "我的主题 " + (ThemeCenter.installed(ctx).count { it.author == "本地制作" } + 1),
                            background = base.bg,
                            surface = base.surface,
                            primary = primary,
                            onSurface = base.on,
                            radius = radius
                        )
                        ThemeCenter.select(ctx, t.id)
                        Toast.makeText(ctx, "已保存并启用「${t.name}」", Toast.LENGTH_SHORT).show()
                    }
                    HorizontalDivider()
                    MakerRow("导出主题包", "生成 .mimu-theme 到「下载」，可分享或上架市场") {
                        val theme = ThemeCenter.saveCustom(
                            ctx,
                            name = "我的主题 " + (ThemeCenter.installed(ctx).count { it.author == "本地制作" } + 1),
                            background = base.bg,
                            surface = base.surface,
                            primary = primary,
                            onSurface = base.on,
                            radius = radius
                        )
                        val cache = File(ctx.cacheDir, "${theme.id}.mimu-theme")
                        val ok = ThemeCenter.export(ctx, theme, cache)
                        if (!ok) {
                            Toast.makeText(ctx, "导出失败", Toast.LENGTH_SHORT).show()
                        } else {
                            // 写到「下载」需要 root：app 没有存储写权限，root 有
                            val dst = "/sdcard/Download/${theme.id}.mimu-theme"
                            Root.execAndWait(
                                "cp '${cache.absolutePath}' '$dst' 2>/dev/null; " +
                                        "chmod 644 '$dst' 2>/dev/null"
                            )
                            Toast.makeText(ctx, "已导出到 $dst", Toast.LENGTH_LONG).show()
                        }
                    }
                    HorizontalDivider()
                    MakerRow("网页编辑", "在浏览器里慢慢挑色，保存后自动回到 App") {
                        try {
                            ctx.startActivity(
                                Intent(ctx, WebViewActivity::class.java).apply {
                                    // 走本地页面：不联网也能用，也不依赖任何外部站点
                                    putExtra(
                                        WebViewActivity.EXTRA_URL,
                                        "file:///android_asset/web/theme_editor.html" +
                                                "?bg=${ThemeCenter.toHex(base.bg).removePrefix("#")}" +
                                                "&surface=${ThemeCenter.toHex(base.surface).removePrefix("#")}" +
                                                "&primary=${ThemeCenter.toHex(primary).removePrefix("#")}" +
                                                "&on=${ThemeCenter.toHex(base.on).removePrefix("#")}" +
                                                "&radius=$radius"
                                    )
                                }
                            )
                        } catch (t: Throwable) {
                            Toast.makeText(ctx, "打不开网页编辑器：${t.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            item {
                Text(
                    text = "提示：主题会先落到本机，卸载 App 时一并删除；要长期保留请导出主题包。",
                    modifier = Modifier.padding(16.dp),
                    style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                )
            }
        }
    }
}

@Composable
private fun MakerRow(title: String, summary: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp)
    ) {
        Text(
            text = title,
            style = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
        )
        Text(
            text = summary,
            style = androidx.compose.ui.text.TextStyle(
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        )
    }
}
