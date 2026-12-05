package com.mimu.ui.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.market.MarketSubmit
import com.mimu.ui.pro.ui.design.HxChip
import com.mimu.ui.pro.ui.design.MxButton
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

/**
 * MarketSubmitScreen —— 应用内投稿（2026-12-05）。
 *
 * 手表用户要传一个主题或插件，不该被要求去注册 GitHub、填网页表单。
 * 这里填完点一下就走：附件传到待审区，条目也进待审区，
 * **维护者审核通过之后才会出现在市场的清单里**。
 *
 * 界面上刻意不做多余说明 —— 每一行标题已经说明它是什么了。
 */
@Composable
fun MarketSubmitScreen(a: MainActivity, onBack: () -> Unit) {
    var browsing by remember { mutableStateOf(false) }
    var apk by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("应用") }

    val name = rememberTextFieldState()
    val summary = rememberTextFieldState()
    val version = rememberTextFieldState()
    val author = rememberTextFieldState()
    val url = rememberTextFieldState()

    // 选安装包：复用内置文件浏览器
    if (browsing) {
        FileBrowserScreen(
            filterSuffix = ".apk",
            hint = "选一个安装包",
            onBack = { browsing = false },
            onPick = { p -> browsing = false; apk = p }
        )
        return
    }

    val categories = listOf("应用", "插件", "主题", "工具")

    fun canSubmit(): Boolean {
        if (name.text.isBlank() || summary.text.isBlank() || version.text.isBlank()) return false
        // 没有附件时必须有链接，否则上架了也点不开
        if (apk.isBlank() && !url.text.trim().startsWith("http")) return false
        return true
    }

    PageShell {
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(title = "← 返回市场", summary = "", onClick = onBack)
        }

        SmallTitle("投稿")
        Card(Modifier.fillMaxWidth()) {
            TextField(
                state = name,
                label = "名称",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
            TextField(
                state = summary,
                label = "一句话简介",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
            TextField(
                state = version,
                label = "版本",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
            TextField(
                state = author,
                label = "作者",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
            TextField(
                state = url,
                label = "链接（选了安装包可留空）",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        SmallTitle("分类")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            categories.forEach { c ->
                HxChip(text = c, selected = category == c, onClick = { category = c })
            }
        }

        Spacer(Modifier.height(10.dp))
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "安装包",
                summary = if (apk.isBlank()) "不选就按链接提交" else File(apk).name,
                onClick = { browsing = true }
            )
        }

        MxButton(
            text = if (busy) "提交中…" else "提交",
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && canSubmit(),
            onClick = {
                busy = true
                msg = ""
                MarketSubmit.submit(
                    a,
                    MarketSubmit.Draft(
                        name = name.text.toString(),
                        summary = summary.text.toString(),
                        category = category,
                        version = version.text.toString(),
                        author = author.text.toString(),
                        url = url.text.toString(),
                        apkPath = apk
                    )
                ) { ok, m ->
                    busy = false
                    msg = m
                    if (ok) onBack()
                }
            }
        )

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = msg,
                style = TextStyle(
                    fontSize = 11.sp,
                    color = if (msg.startsWith("已提交")) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.error
                )
            )
        }

        Spacer(Modifier.height(6.dp))
        BasicText(
            text = "提交后由维护者审核，通过才会出现在市场里。",
            style = TextStyle(
                fontSize = 10.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        )
    }
}
