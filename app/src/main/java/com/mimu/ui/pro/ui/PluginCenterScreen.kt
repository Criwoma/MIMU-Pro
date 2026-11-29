package com.mimu.ui.pro.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle

/**
 * PluginCenterScreen —— 插件中心（Beta2.5）。
 *
 * 插件和市场刻意分开：市场放「应用 / 主题」，插件只放实验功能。
 * 上传入口直接指向 GitHub 的上传仓库 —— 现在没有服务端，这就是唯一能收包的通道。
 */
@Composable
fun PluginCenterScreen(a: android.content.Context) {
    val ctx = LocalContext.current

    fun open(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad)) {
            item { SmallTitle("已安装") }
            item {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "还没有启用任何插件",
                        summary = "插件是实验功能，装上后可随时关掉",
                        onClick = { }
                    )
                }
            }
            item { SmallTitle("获取插件") }
            item {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    BasicComponent(
                        title = "上传插件",
                        summary = "提交到 MIMU-Pro-Upload（GitHub）",
                        onClick = { open("https://github.com/Criwoma/MIMU-Pro-Upload") }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "浏览全部插件",
                        summary = "打开市场，按「插件」筛选",
                        onClick = { open("https://github.com/Criwoma/MIMU-Pro-Upload") }
                    )
                }
            }
        }
    }
}
