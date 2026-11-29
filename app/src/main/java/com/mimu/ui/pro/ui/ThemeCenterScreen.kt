package com.mimu.ui.pro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.center.ThemeCenter

/**
 * ThemeCenterScreen —— 主题中心（Beta2.4）。
 *
 * 现在只做「选内置主题」，第三方主题包（.mimu-theme）安装链路在下一版接市场。
 * 这一页不自己造色板：所有颜色都来自 [ThemeCenter]，主题一换，卡片/文字跟着变。
 */
@Composable
fun ThemeCenterScreen(a: android.content.Context) {
    val ctx = a
    var cur by remember { mutableStateOf(ThemeCenter.currentId(ctx)) }
    val c = MiuixTheme.colorScheme

    // ★ 外面那层页面壳已经渲染了「主题中心」标题，这里不再套 TopAppBar，
    //   否则会出现两个一样的大标题（实测截图里就是重复的）。
    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxWidth()) {
            item { SmallTitle("内置主题") }
            item {
                Card(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
                    ThemeCenter.builtIns.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    ThemeCenter.select(ctx, t.id)
                                    cur = t.id
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 色卡：背景 → 卡片 → 强调，一眼看出这套皮长什么样
                            Row(
                                Modifier
                                    .size(64.dp, 32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, c.dividerLine, RoundedCornerShape(8.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(t.background, t.surface, t.primary)
                                        )
                                    )
                            ) {}
                            Text(
                                text = t.name,
                                modifier = Modifier.padding(start = 12.dp).weight(1f),
                                style = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = c.onSurface)
                            )
                            if (t.id == cur) Text(
                                text = "当前",
                                style = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = t.primary)
                            )
                        }
                    }
                }
            }
            item {
                BasicComponent(
                    title = "第三方主题",
                    summary = "从「市场」下载 .mimu-theme 主题包后在这里启用",
                    onClick = { }
                )
            }
        }
    }
}
