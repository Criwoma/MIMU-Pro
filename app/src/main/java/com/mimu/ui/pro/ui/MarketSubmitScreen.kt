package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import com.mimu.ui.pro.ui.design.HxSectionTitle
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.market.MarketSubmit
import com.mimu.ui.pro.ui.design.HxChip
import com.mimu.ui.pro.ui.design.MxButton
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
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
    // 0..100；-1 表示没在提交。上传大包时没有进度条就是干等
    var pct by remember { mutableStateOf(-1) }
    var msg by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("应用") }

    val name = rememberTextFieldState()
    val summary = rememberTextFieldState()
    val version = rememberTextFieldState()
    val author = rememberTextFieldState()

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

    val categories = listOf("应用", "主题", "工具")

    // ★ 2026-12-19：只收 APK 附件，链接投稿整体去掉。
    fun canSubmit(): Boolean {
        return name.text.isNotBlank() && summary.text.isNotBlank() &&
                version.text.isNotBlank() && apk.isNotBlank()
    }

    // ★ 2026-12-19 修复「提交按钮太下点不到」：
    //   整页塞进可滚动 Column，提交按钮单独固定在屏幕底部 —— 无论表单多长都一眼可见、
    //   一伸手就能点到；列表底部留出 96dp 空白避免最后一行被按钮压住。
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            LiquidCard(Modifier.fillMaxWidth()) {
                BasicComponent(title = "← 返回市场", summary = "", onClick = onBack)
            }

            HxSectionTitle("投稿")
            LiquidCard(Modifier.fillMaxWidth()) {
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
            }

            HxSectionTitle("分类")
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEach { c ->
                    HxChip(text = c, selected = category == c, onClick = { category = c })
                }
            }

            Spacer(Modifier.height(10.dp))
            LiquidCard(Modifier.fillMaxWidth()) {
                BasicComponent(
                    title = "安装包",
                    summary = if (apk.isBlank()) "必须选择一个安装包文件" else File(apk).name,
                    onClick = { browsing = true }
                )
            }

            if (busy && pct >= 0) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MiuixTheme.colorScheme.secondaryVariant)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(pct / 100f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MiuixTheme.colorScheme.primary)
                    )
                }
            }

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
                text = "上传后会先进行审核，通过后才会出现在市场里。",
                style = TextStyle(
                    fontSize = 10.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
            Spacer(Modifier.height(96.dp))
        }

        MxButton(
            text = if (busy) "提交中… ${if (pct > 0) "$pct%" else ""}" else "提交",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            enabled = !busy && canSubmit(),
            onClick = {
                busy = true
                pct = 0
                msg = ""
                MarketSubmit.submit(
                    a,
                    MarketSubmit.Draft(
                        name = name.text.toString(),
                        summary = summary.text.toString(),
                        category = category,
                        version = version.text.toString(),
                        author = author.text.toString(),
                        apkPath = apk
                    ),
                    onProgress = { pct = it }
                ) { ok, m ->
                    busy = false
                    pct = -1
                    msg = m
                    if (ok) onBack()
                }
            }
        )
    }
}

/**
 * MarketMineScreen —— 我的投稿。
 *
 * 投稿人最常问的两句是"我那条还在审吗"和"为什么没过"。
 * 这一页把三处状态（待审 / 已通过 / 被拒绝+原因）摊开，不用去仓库里翻。
 */
@Composable
fun MarketMineScreen(a: MainActivity, onBack: () -> Unit) {
    var list by remember { mutableStateOf<List<MarketSubmit.Status>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf("") }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { MarketSubmit.statusOf(a) }.getOrDefault(emptyList())
        }
        loading = false
    }

    PageShell {
        LiquidCard(Modifier.fillMaxWidth()) {
            BasicComponent(title = "← 返回市场", summary = "", onClick = onBack)
        }

        HxSectionTitle("我的投稿")
        LiquidCard(Modifier.fillMaxWidth()) {
            when {
                loading -> BasicComponent(title = "查询中…", summary = "", onClick = {})
                list.isEmpty() -> BasicComponent(
                    title = "还没有投稿",
                    summary = "在市场页点「提交到市场」",
                    onClick = {}
                )
                else -> list.forEachIndexed { i, it ->
                    if (i > 0) HxDivider()
                    BasicComponent(
                        title = it.name,
                        summary = when (it.state) {
                            "被拒绝" -> if (it.reason.isBlank()) "被拒绝" else "被拒绝：${it.reason}"
                            "待审核" -> "待审核 · 审核通过后会出现在市场里"
                            "已通过" -> "已通过 · 可在市场里搜到"
                            else -> "记录已失效（可能已被清理）"
                        },
                        endActions = {
                            BasicText(
                                text = it.state,
                                style = TextStyle(
                                    fontSize = 11.sp,
                                    color = when (it.state) {
                                        "已通过" -> MiuixTheme.colorScheme.primary
                                        "被拒绝" -> MiuixTheme.colorScheme.error
                                        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    }
                                )
                            )
                        },
                        onClick = {}
                    )
                }
            }
        }

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(text = msg, style = TextStyle(fontSize = 11.sp))
        }
    }
}
