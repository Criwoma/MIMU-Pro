package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import com.mimu.ui.pro.ui.design.HxSectionTitle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.core.FileBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * FileBrowserScreen —— 内置文件浏览器（2026-12-05 美化）。
 *
 * 为什么保留自研而不是换成系统选择器：手表上的系统 DocumentsUI 要点三层才落到目录，
 * 也看不到具体路径；这里一屏就能进目录、回上一级、看清文件体积。
 *
 * 这次只改观感，不改行为：
 *   · 上方换成一张卡片：当前路径 + 两枚胶囊（返回 / 上一级），不再是一行散字；
 *   · 每行左侧一枚圆形底板 + 图标（文件夹 / 文件），右侧是体积；
 *   · 目录排在文件之前，同类按名称排序 —— 找东西不用来回扫；
 *   · 不接受的文件变淡但仍可见，点它没反应（比直接隐藏更容易理解）。
 */
@Composable
fun FileBrowserScreen(
    startPath: String = FileBrowser.startDir(),
    filterSuffix: String? = null,
    filterSuffixes: List<String> = emptyList(),
    hint: String = "",
    onPick: (String) -> Unit,
    onBack: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    var path by remember { mutableStateOf(startPath) }
    var entries by remember(path) { mutableStateOf(emptyList<FileBrowser.Entry>()) }
    LaunchedEffect(path) {
        // 读不到公开目录时会回落到 root 的 ls，是同步 su —— 必须放 IO
        entries = withContext(Dispatchers.IO) { FileBrowser.list(path) }
    }

    val accept: (String) -> Boolean = remember(filterSuffix, filterSuffixes) {
        val suffixes = ArrayList<String>(2)
        filterSuffix?.let { suffixes.add(it) }
        suffixes.addAll(filterSuffixes)
        val fn: (String) -> Boolean = { name ->
            suffixes.isEmpty() || suffixes.any { name.endsWith(it, true) }
        }
        fn
    }

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            // ── 顶部：路径 + 两枚胶囊 ──
            item {
                LiquidCard(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Pill("返回", c.primary, c.onPrimary, onClick = onBack)
                        Text(
                            text = path,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontSize = 10.5.sp, color = c.onSurfaceVariantSummary)
                        )
                        Pill("上一级", c.secondaryContainer, c.onSecondaryContainer) {
                            path = FileBrowser.parent(path)
                        }
                    }
                }
            }

            if (hint.isNotBlank()) {
                item {
                    Text(
                        text = hint,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                        style = TextStyle(fontSize = 10.5.sp, color = c.onSurfaceVariantSummary)
                    )
                }
            }

            item { HxSectionTitle("当前目录") }
            item {
                LiquidCard(Modifier.fillMaxWidth()) {
                    if (entries.isEmpty()) {
                        Text(
                            text = "这个目录是空的，或没有读取权限",
                            modifier = Modifier.padding(16.dp),
                            style = TextStyle(fontSize = 12.sp, color = c.onSurfaceVariantSummary)
                        )
                    } else {
                        // 目录优先、同类按名称 —— 找文件时不用在一堆 apk 里翻文件夹
                        val sorted = remember(entries) {
                            entries.sortedWith(
                                compareByDescending<FileBrowser.Entry> { it.dir }
                                    .thenBy { it.name.lowercase() }
                            )
                        }
                        sorted.forEachIndexed { i, e ->
                            if (i > 0) HxDivider()
                            val usable = e.dir || accept(e.name)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (e.dir) {
                                            path = e.path
                                        } else if (usable) {
                                            onPick(e.path)
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 圆形底板 + 图标：比纯文字更容易一眼分开"文件夹 / 文件"
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(15.dp))
                                        .background(
                                            if (e.dir) c.primaryContainer.copy(alpha = 0.55f)
                                            else c.secondaryContainer
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = rememberVectorPainter(
                                            if (e.dir) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile
                                        ),
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(
                                            if (e.dir) c.primary else c.onSurfaceVariantSummary
                                        ),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                BasicText(
                                    text = e.name,
                                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(
                                        fontSize = 12.5.sp,
                                        fontWeight = if (e.dir) FontWeight.Medium else FontWeight.Normal,
                                        color = if (usable || e.dir) c.onSurface
                                        else c.onSurface.copy(alpha = 0.38f)
                                    )
                                )
                                if (!e.dir) {
                                    Text(
                                        text = FileBrowser.sizeText(e.size),
                                        style = TextStyle(fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 小胶囊按钮（这一页自己用，不额外抽组件）。 */
@Composable
private fun Pill(
    text: String,
    bg: Color,
    fg: Color,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, style = TextStyle(fontSize = 11.5.sp, color = fg))
    }
}
