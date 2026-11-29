package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.core.PluginManager

/**
 * PluginCenterScreen —— 插件中心（Beta2.6）。
 *
 * 插件是**声明式**的：manifest.json 描述动作，App 用自己权限执行，
 * 插件拿不到额外能力（见 core/PluginManager.kt）。
 * 这一页只做三件事：列出已装插件、启用/停用、执行一次。
 */
@Composable
fun PluginCenterScreen(a: Context, onOpen: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ver by remember { mutableStateOf(0) }
    var msg by remember { mutableStateOf("") }
    val list = remember(ver) { PluginManager.installed(ctx) }
    // ★ 2026-11-29：**应用内直接安装插件** —— 选一个 manifest.json 就装进去，
    //   不用再去网页上传/下载。真实插件包里 manifest 与资源放同一目录即可。
    val pickPlugin = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val n = PluginManager.installFromUri(ctx, uri)
        ver++
        msg = if (n == null) "安装失败：manifest 解析不出来"
        else "已安装：$n"
    }

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad)) {
            item { SmallTitle("已安装") }
            item {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    if (list.isEmpty()) {
                        BasicComponent(
                            title = "还没有插件",
                            summary = "下面可以装两个示例，看看格式长什么样",
                            onClick = { }
                        )
                    } else {
                        list.forEachIndexed { i, p ->
                            if (i > 0) HorizontalDivider()
                            BasicComponent(
                                title = p.name,
                                summary = p.summary.ifBlank { "v${p.version}" },
                                endActions = {
                                    // 界面类插件（screen 非空）没有"启用"概念，不显示开关
                                    if (p.screen.isBlank()) {
                                        Switch(
                                            checked = PluginManager.isOn(ctx, p.id),
                                            onCheckedChange = { v ->
                                                PluginManager.setOn(ctx, p.id, v)
                                                ver++
                                            }
                                        )
                                    }
                                },
                                onClick = {
                                    if (p.screen.isNotBlank()) {
                                        // ★ 界面插件：直接进对应页面（主题制作器）
                                        onOpen(p.screen)
                                    } else if (!PluginManager.isOn(ctx, p.id)) {
                                        msg = "先在右边启用"
                                    } else {
                                        scope.launch {
                                            val r = withContext(Dispatchers.IO) {
                                                PluginManager.run(ctx, p)
                                            }
                                            msg = r.joinToString("\n") { x ->
                                                val head = if (x.ok) "✓" else "✗"
                                                val tail = if (x.actual.isNotBlank())
                                                    " → 当前值 ${x.actual}" else ""
                                                "$head ${x.command}$tail"
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            if (msg.isNotBlank()) {
                item {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                }
            }

            // ★ 2026-11-29：执行历史（最近 5 条），重开应用也还在
            item { SmallTitle("最近执行") }
            item {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    val his = PluginManager.history(ctx)
                    if (his.isEmpty()) {
                        BasicComponent(title = "还没有记录", summary = "执行一次插件就会出现在这里", onClick = { })
                    } else {
                        his.forEachIndexed { i, line ->
                            if (i > 0) HorizontalDivider()
                            BasicComponent(title = line, summary = "", onClick = { })
                        }
                    }
                }
            }

            item { SmallTitle("获取插件") }
            item {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "安装示例插件",
                        summary = "屏幕常亮 · 省电模式（内置，无需联网）",
                        onClick = {
                            val n = PluginManager.installSamples(ctx)
                            ver++
                            msg = "已安装 $n 个示例插件"
                        }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "从文件安装",
                        summary = "选一个 manifest.json 直接装进来",
                        onClick = { pickPlugin.launch("application/json") }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "插件格式说明",
                        summary = "manifest.json 的 actions：settings / prop / shell",
                        onClick = {
                            msg = "示例：{\"type\":\"settings\",\"ns\":\"system\"," +
                                    "\"key\":\"screen_off_timeout\",\"value\":\"2147483647\"}"
                        }
                    )
                }
            }
        }
    }
}
