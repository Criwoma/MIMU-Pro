package com.mimu.ui.pro.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.core.FileBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * FileBrowserScreen —— 内置文件浏览器（2026-11-29，自研）。
 *
 * 存在的理由见 [FileBrowser] 的注释：手表上的系统选择器太难用。
 * 这一页只做三件事：进目录、回上一级、选中文件后回调。不做重命名/删除等操作 ——
 * 这里的目标是"挑个文件"，功能越少越不容易误触。
 */
@Composable
fun FileBrowserScreen(
    // 2026-12-04：起始目录改为智能选择（Download 可能不存在，会让页面一片空白）
    startPath: String = FileBrowser.startDir(),
    /** 只列出该后缀的文件（null = 全部列出）。目录永远可进。 */
    filterSuffix: String? = null,
    /**
     * 多个可接受后缀（任一命中即可）。
     *
     * ★ 2026-12-05 新增：插件包既可能是单个 manifest.json，也可能是 .zip，
     *   单一后缀表达不了；APK 与主题包则继续用 [filterSuffix] 那条老路，不必改调用点。
     */
    filterSuffixes: List<String> = emptyList(),
    hint: String = "",
    onPick: (String) -> Unit,
    onBack: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    var path by remember { mutableStateOf(startPath) }
    // ★ 列表不能放在组合期：读不到公开目录时会回落到 root 的 ls（见 FileBrowser.listByRoot），
    //   那是同步 su，进页面就会卡住主线程。改成进页面后在 IO 上读。
    var entries by remember(path) { mutableStateOf(emptyList<FileBrowser.Entry>()) }
    LaunchedEffect(path) {
        entries = withContext(Dispatchers.IO) { FileBrowser.list(path) }
    }

    // 后缀判定收在一处：目录永远可进，文件按白名单放行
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
            item {
                // 顶部：返回 + 当前路径 + 上一级
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "‹ 返回",
                        modifier = Modifier.clickable(onClick = onBack).padding(end = 10.dp),
                        style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.primary)
                    )
                    Text(
                        text = path,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                    )
                    Text(
                        text = "上一级",
                        modifier = Modifier
                            .clickable { path = FileBrowser.parent(path) }
                            .padding(start = 8.dp),
                        style = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = c.primary)
                    )
                }
            }

            if (hint.isNotBlank()) {
                item {
                    Text(
                        text = hint,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                    )
                }
            }

            item { SmallTitle("当前目录") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    if (entries.isEmpty()) {
                        Text(
                            text = "这个目录是空的（或没有读取权限）",
                            modifier = Modifier.padding(16.dp),
                            style = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = c.onSurfaceVariantSummary)
                        )
                    } else {
                        entries.forEach { e ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (e.dir) {
                                            path = e.path
                                        } else if (accept(e.name)) {
                                            onPick(e.path)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    // 目录加一个后缀斜杠，不依赖图标也能一眼分辨
                                    text = if (e.dir) e.name + "/" else e.name,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = androidx.compose.ui.text.TextStyle(
                                        fontSize = 13.sp,
                                        color = if (e.dir) c.onSurface else c.onSurface
                                    )
                                )
                                if (!e.dir) {
                                    Text(
                                        text = FileBrowser.sizeText(e.size),
                                        style = androidx.compose.ui.text.TextStyle(
                                            fontSize = 10.sp,
                                            color = c.onSurfaceVariantSummary
                                        )
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }

            item {
                // 说明为什么有些目录点不进去，省得以为是 bug
                Text(
                    text = "只显示可读目录。系统分区需要 root，读取失败时列表为空。",
                    modifier = Modifier.padding(16.dp),
                    style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                )
            }
        }
    }
}
