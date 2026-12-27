package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import com.mimu.ui.pro.ui.design.HxSectionTitle
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.center.ThemeCenter

/**
 * ThemeCenterScreen —— 主题中心。
 *
 * 2026-11-29：补完第三方主题链路（之前界面上那句"从市场下载后在这里启用"点了没反应）。
 *   · 导入：系统文件选择器挑一个 `.mimu-theme`（zip），装到 filesDir/themes/<id>/
 *   · 卸载：列表里二次确认后删除；正在用的主题被删会自动回落默认
 *   · 选谁都用同一张 [ThemeCenter.Theme] 表，所以界面代码不区分内置 / 第三方
 *
 * 这一页不自己造色板：所有颜色都来自 [ThemeCenter]，主题一换，卡片/文字跟着变。
 */
@Composable
fun ThemeCenterScreen(a: Context) {
    val ctx = a
    val c = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    // ★ 用自增的本地版本号驱动刷新，而不是直接 remember(ThemeCenter.version)：
    //   ThemeCenter.version 是全局 Compose 状态，装/删主题后这里必须重新读文件列表。
    var ver by remember { mutableStateOf(0) }
    var cur by remember(ver) { mutableStateOf(ThemeCenter.currentId(ctx)) }
    var installed by remember(ver) { mutableStateOf(ThemeCenter.installed(ctx)) }
    var importing by remember { mutableStateOf(false) }
    /** 待确认删除的 id（点一次变「确认删除」，再点才真删）。 */
    var pendingDel by remember { mutableStateOf<String?>(null) }
    // 3.1.1：改用 MiuX 官方胶囊选项卡（内置 / 第三方 / 导入），不再把三段堆在一条长列表里。
    var tab by remember { mutableStateOf(0) }

    // ★ 2026-11-29：导入改用**内置文件浏览器**（ui/FileBrowserScreen），
    //   不再拉起系统 DocumentsUI —— 手表上那个选择器要点三层还落不到「下载」，
    //   实测连 EXTRA_INITIAL_URI 都被忽略。自己画一页又快又能保持观感。
    var browsing by remember { mutableStateOf(false) }

    // 兜底：系统选择器（content:// 授权，不需要存储权限），某些机型/目录只能用这条
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { ThemeCenter.install(ctx, uri) }
            importing = false
            r.onSuccess { t ->
                ThemeCenter.select(ctx, t.id); cur = t.id; ver++
                Toast.makeText(ctx, "已安装主题「${t.name}」", Toast.LENGTH_SHORT).show()
            }.onFailure { e ->
                Toast.makeText(ctx, "安装失败：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    if (browsing) {
        FileBrowserScreen(
            filterSuffix = ".mimu-theme",
            hint = "选一个 .mimu-theme 主题包（本质是 zip）",
            onBack = { browsing = false },
            onPick = { path ->
                browsing = false
                importing = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        // 公开目录 App 没权限读，copyToCache 会按需走 root 拷进缓存
                        val local = com.mimu.ui.pro.core.FileBrowser.copyToCache(ctx, path)
                        if (local == null) Result.failure<ThemeCenter.Theme>(Exception("读不到该文件"))
                        else ThemeCenter.installFromFile(ctx, local)
                    }
                    importing = false
                    r.onSuccess { t ->
                        ThemeCenter.select(ctx, t.id)
                        cur = t.id
                        ver++
                        Toast.makeText(ctx, "已安装主题「${t.name}」", Toast.LENGTH_SHORT).show()
                    }.onFailure { e ->
                        Toast.makeText(ctx, "安装失败：${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
        return
    }

    // 读「下载」需要存储权限：没有就先申请，授权后自动进浏览器
    val askPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            browsing = true
        } else {
            Toast.makeText(ctx, "没有存储权限，改用系统选择器导入", Toast.LENGTH_SHORT).show()
            picker.launch(arrayOf("*/*"))
        }
    }
    fun openBrowser() {
        val ok = runCatching {
            ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
        }.getOrDefault(true)
        if (ok) browsing = true else askPermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    Scaffold { pad ->
        Column(Modifier.padding(pad).fillMaxWidth()) {
            TabRow(
                tabs = listOf("内置", "第三方", "导入"),
                selectedTabIndex = tab,
                onTabSelected = { tab = it; pendingDel = null },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                when (tab) {
                    0 -> {
                        item { HxSectionTitle("内置主题") }
                        item {
                            LiquidCard(Modifier.fillMaxWidth()) {
                                ThemeCenter.builtIns.forEachIndexed { i, t ->
                                    if (i > 0) HxDivider()
                                    ThemeRow(
                                        t = t,
                                        selected = t.id == cur,
                                        onClick = {
                                            ThemeCenter.select(ctx, t.id)
                                            cur = t.id
                                        }
                                    )
                                }
                            }
                        }
                    }
                    1 -> {
                        item { HxSectionTitle("第三方主题") }
                        item {
                            LiquidCard(Modifier.fillMaxWidth()) {
                                if (installed.isEmpty()) {
                                    BasicComponent(
                                        title = "还没有第三方主题",
                                        summary = "导入 .mimu-theme 主题包后出现在这里",
                                        onClick = {}
                                    )
                                } else {
                                    installed.forEachIndexed { i, t ->
                                        if (i > 0) HxDivider()
                                        ThemeRow(
                                            t = t,
                                            selected = t.id == cur,
                                            onClick = {
                                                pendingDel = null
                                                ThemeCenter.select(ctx, t.id)
                                                cur = t.id
                                            },
                                            action = if (pendingDel == t.id) "确认删除" else "删除",
                                            actionColor = if (pendingDel == t.id) ColorWarn(c) else c.onSurfaceVariantSummary,
                                            onAction = {
                                                if (pendingDel == t.id) {
                                                    val ok = ThemeCenter.remove(ctx, t.id)
                                                    pendingDel = null
                                                    ver++
                                                    cur = ThemeCenter.currentId(ctx)
                                                    Toast.makeText(
                                                        ctx,
                                                        if (ok) "已删除「${t.name}」" else "删除失败",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                } else {
                                                    pendingDel = t.id
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        item { HxSectionTitle("导入") }
                        item {
                            LiquidCard(Modifier.fillMaxWidth()) {
                                BasicComponent(
                                    title = if (importing) "正在安装…" else "导入主题包",
                                    summary = "选一个 .mimu-theme 文件（本质是 zip）",
                                    onClick = { if (!importing) openBrowser() }
                                )
                                HxDivider()
                                BasicComponent(
                                    title = "用系统选择器导入",
                                    summary = "没有存储权限时走这条（系统会临时授权该文件）",
                                    onClick = { if (!importing) picker.launch(arrayOf("*/*")) }
                                )
                                HxDivider()
                                BasicComponent(
                                    title = "主题包格式",
                                    summary = "zip 内含 theme.json（id / name / author / radius / " +
                                            "colors{background,surface,primary,onSurface}），" +
                                            "可选 bg.png 作为背景图；颜色支持 #RGB / #RRGGBB / #AARRGGBB",
                                    onClick = {}
                                )
                            }
                        }
                    }
                }
            }
        }
    }}

/** 深色主题下的"危险色"要亮一点，浅色下用红 —— 跟着主题走，不写死。 */
private fun ColorWarn(c: top.yukonga.miuix.kmp.theme.Colors) =
    if (c.onSurface.luminanceSafe() > 0.5f) androidx.compose.ui.graphics.Color(0xFFFF6B6B)
    else androidx.compose.ui.graphics.Color(0xFFD9342B)

private fun androidx.compose.ui.graphics.Color.luminanceSafe(): Float =
    (0.299f * red + 0.587f * green + 0.114f * blue)

/** 一行主题：色卡 + 名称（+作者）+ 当前标记 + 右侧动作。 */
@Composable
private fun ThemeRow(
    t: ThemeCenter.Theme,
    selected: Boolean,
    onClick: () -> Unit,
    action: String? = null,
    actionColor: androidx.compose.ui.graphics.Color? = null,
    onAction: (() -> Unit)? = null
) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 色卡：背景 → 卡片 → 强调，一眼看出这套皮长什么样
        Row(
            Modifier
                .size(64.dp, 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, c.dividerLine, RoundedCornerShape(8.dp))
                .background(Brush.horizontalGradient(listOf(t.background, t.surface, t.primary)))
        ) {}

        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                text = t.name,
                style = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = c.onSurface)
            )
            // 作者只在第三方主题上显示：内置主题的作者是自己，写出来没信息量
            if (t.custom && t.author.isNotBlank()) {
                Text(
                    text = t.author,
                    style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                )
            }
        }

        if (action != null && onAction != null) {
            Text(
                text = action,
                modifier = Modifier
                    .clickable(onClick = onAction)
                    .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                style = androidx.compose.ui.text.TextStyle(
                    fontSize = 12.sp,
                    color = actionColor ?: c.onSurfaceVariantSummary
                )
            )
        }
        if (selected) {
            Text(
                text = "当前",
                modifier = Modifier.padding(start = 10.dp),
                style = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = t.primary)
            )
        }
    }
}
