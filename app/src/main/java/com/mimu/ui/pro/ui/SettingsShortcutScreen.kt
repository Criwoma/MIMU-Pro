package com.mimu.ui.pro.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.SettingsShortcut
import com.mimu.ui.pro.ui.design.HxSwitchRow
import com.mimu.ui.pro.ui.design.LiquidCard
import com.mimu.ui.pro.ui.design.MxChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text as MxText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * SettingsShortcutScreen —— 「设置捷径」（2026-12-31 优化重做）。
 *
 * 功能：把常用应用挂到系统设置首页，和 MIMU Pro、侧边栏并排直达。
 * 交互优化：
 *  - 顶部状态卡展示 Root 授权、已用数量 / 上限、一键打开系统设置预览、刷新应用列表；
 *  - 支持按应用名 / 包名搜索，已加入与可添加分组展示；
 *  - 达到上限自动阻止继续添加并提示；开关先在本地即时响应，写入失败回滚并说明原因。
 */
@Composable
fun SettingsShortcutScreen(a: MainActivity) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MiuixTheme.colorScheme

    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<Set<String>>(emptySet()) }
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(TextFieldValue("")) }
    var onSet by remember {
        mutableStateOf(
            SettingsShortcut.read().filter { it.kind != SettingsShortcut.KIND_MIMU }
                .map { it.pkg }.toSet()
        )
    }
    var mimuOn by remember {
        mutableStateOf(
            SettingsShortcut.read().filter { it.kind == SettingsShortcut.KIND_MIMU }
                .map { it.component }.toSet()
        )
    }
    val totalOn = onSet.size + mimuOn.size

    suspend fun reload() {
        refreshing = true
        try {
            val list = withContext(Dispatchers.IO) { SettingsShortcut.candidates(ctx) }
            val entries = withContext(Dispatchers.IO) { SettingsShortcut.read() }
            apps = list
            onSet = entries.filter { it.kind != SettingsShortcut.KIND_MIMU }.map { it.pkg }.toSet()
            mimuOn = entries.filter { it.kind == SettingsShortcut.KIND_MIMU }
                .map { it.component }.toSet()
        } finally {
            refreshing = false
        }
    }

    LaunchedEffect(Unit) {
        if (rootOk == null) {
            rootOk = withContext(Dispatchers.IO) { Root.available() }
        }
        reload()
    }

    fun toggle(pkg: String, label: String, want: Boolean) {
        if (pkg in busy) return
        if (want && totalOn >= SettingsShortcut.MAX_ENTRIES) {
            msg = "最多只能添加 ${SettingsShortcut.MAX_ENTRIES} 个，请先移除一个"
            return
        }
        val prev = onSet
        onSet = if (want) onSet + pkg else onSet - pkg
        busy = busy + pkg
        msg = ""
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (want) {
                    val entry = SettingsShortcut.launcherEntry(ctx, pkg)
                    if (entry != null && SettingsShortcut.add(entry)) true else false
                } else {
                    SettingsShortcut.remove(pkg)
                }
            }
            if (!ok) onSet = prev
            val realAfter = withContext(Dispatchers.IO) {
                SettingsShortcut.read().filter { it.kind != SettingsShortcut.KIND_MIMU }
                    .map { it.pkg }.toSet()
            }
            onSet = realAfter
            val landed = if (want) pkg in realAfter else pkg !in realAfter
            msg = when {
                landed && want -> "已加入 $label · 下次进系统设置首页可见"
                landed -> "已移出 $label"
                !ok -> "写入失败：没有 Root 权限或读取应用失败"
                else -> "没写进去：系统属性未变更（检查 Root 授权或 SELinux）"
            }
            busy = busy - pkg
        }
    }

    fun toggleMimu(route: String, label: String, want: Boolean) {
        val key = "mimu:$route"
        if (key in busy) return
        if (want && totalOn >= SettingsShortcut.MAX_ENTRIES) {
            msg = "最多只能添加 ${SettingsShortcut.MAX_ENTRIES} 个，请先移除一个"
            return
        }
        val prev = mimuOn
        mimuOn = if (want) mimuOn + route else mimuOn - route
        busy = busy + key
        msg = ""
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (want) SettingsShortcut.add(SettingsShortcut.mimuEntry(route))
                else SettingsShortcut.removeMimu(route)
            }
            if (!ok) mimuOn = prev
            val realAfter = withContext(Dispatchers.IO) {
                SettingsShortcut.read().filter { it.kind == SettingsShortcut.KIND_MIMU }
                    .map { it.component }.toSet()
            }
            mimuOn = realAfter
            val landed = if (want) route in realAfter else route !in realAfter
            msg = when {
                landed && want -> "已加入 $label · 下次进系统设置首页可见"
                landed -> "已移出 $label"
                !ok -> "写入失败：没有 Root 权限"
                else -> "没写进去：系统属性未变更（检查 Root 授权或 SELinux）"
            }
            busy = busy - key
        }
    }

    val q = query.text.trim().lowercase()
    val addedApps = remember(apps, onSet, q) {
        apps.filter { it.first in onSet && (q.isEmpty() || matches(it, q)) }
            .sortedBy { it.second.lowercase() }
    }
    val candidates = remember(apps, onSet, q) {
        apps.filter { it.first !in onSet && (q.isEmpty() || matches(it, q)) }
            .sortedBy { it.second.lowercase() }
    }
    val mimuList = remember(q) {
        SettingsShortcut.MIMU_FEATURES.filter { f ->
            q.isEmpty() || f.label.lowercase().contains(q) ||
                f.desc.lowercase().contains(q) || f.route.lowercase().contains(q)
        }
    }

    PageShell {
        // ── 顶部状态卡 ──
        LiquidCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .width(8.dp)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                when (rootOk) {
                                    true -> c.primary
                                    false -> c.error
                                    else -> c.onSurfaceVariantSummary
                                }
                            )
                    )
                    Spacer(Modifier.width(7.dp))
                    MxText(
                        text = when (rootOk) {
                            true -> "Root 已授权"
                            false -> "未获得 Root 权限"
                            else -> "正在检测 Root…"
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface
                    )
                    Spacer(Modifier.weight(1f))
                    MxText(
                        text = "${totalOn} / ${SettingsShortcut.MAX_ENTRIES}",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.primary
                    )
                }
                Spacer(Modifier.height(4.dp))
                MxText(
                    text = "把常用应用和 MIMU Pro 功能挂到系统设置首页；修改后重新进入系统设置即可看到。",
                    fontSize = 11.sp,
                    color = c.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    MxChoice(
                        text = if (refreshing) "刷新中…" else "刷新列表",
                        selected = false,
                        enabled = !refreshing,
                        modifier = Modifier.width(82.dp),
                        onClick = { scope.launch { reload() } }
                    )
                    MxChoice(
                        text = "打开系统设置",
                        selected = true,
                        modifier = Modifier.width(116.dp),
                        onClick = {
                            try {
                                ctx.startActivity(
                                    Intent(AndroidSettings.ACTION_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {
                                msg = "无法打开系统设置"
                            }
                        }
                    )
                }
            }
        }

        if (rootOk == false) {
            Spacer(Modifier.height(8.dp))
            MxText(
                text = "未获得 Root 权限，开关改动不会生效。请先在 Root 管理器中授权，再重开本页。",
                modifier = Modifier.padding(horizontal = 4.dp),
                fontSize = 11.sp,
                color = c.error
            )
        }

        // ── 搜索框 ──
        Spacer(Modifier.height(10.dp))
        SettingsShortcutSearchField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth()
        )

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            MxText(
                text = msg,
                modifier = Modifier.padding(horizontal = 4.dp),
                fontSize = 11.sp,
                color = c.primary
            )
        }

        // ── MIMU Pro 功能 ──
        SectionTitle(if (q.isEmpty()) "MIMU Pro 功能（已加入 ${mimuOn.size}）" else "MIMU Pro 功能 · 搜索")
        if (mimuList.isEmpty()) {
            InfoCard("MIMU Pro 功能里没有匹配“${query.text}”的条目。")
        } else {
            LiquidCard(Modifier.fillMaxWidth()) {
                mimuList.forEachIndexed { i, f ->
                    if (i > 0) HxDivider()
                    val key = "mimu:${f.route}"
                    val checked = f.route in mimuOn
                    val limit = !checked && totalOn >= SettingsShortcut.MAX_ENTRIES
                    val writing = key in busy
                    HxSwitchRow(
                        title = f.label,
                        summary = f.desc + when {
                            writing -> " · 正在写入…"
                            limit -> " · 已达 ${SettingsShortcut.MAX_ENTRIES} 个上限"
                            checked -> " · 已显示在设置首页"
                            else -> ""
                        },
                        checked = checked,
                        enabled = !writing && !limit,
                        onCheckedChange = { want -> toggleMimu(f.route, f.label, want) }
                    )
                }
            }
        }

        // ── 已加入的外部应用 ──
        SectionTitle("已加入的应用（${onSet.size} / ${SettingsShortcut.MAX_ENTRIES}）")
        if (addedApps.isEmpty()) {
            InfoCard(if (q.isEmpty()) "还没有加入外部应用；在下方列表打开开关即可。" else "已加入的应用里没有匹配“${query.text}”的应用。")
        } else {
            LiquidCard(Modifier.fillMaxWidth()) {
                addedApps.forEachIndexed { i, pair ->
                    if (i > 0) HxDivider()
                    val pkg = pair.first
                    val label = pair.second
                    HxSwitchRow(
                        title = label,
                        summary = pkg + if (pkg in busy) " · 正在写入…" else " · 已显示在设置首页",
                        checked = true,
                        enabled = pkg !in busy,
                        onCheckedChange = { want -> toggle(pkg, label, want) }
                    )
                }
            }
        }

        // ── 可添加 ──
        SectionTitle(if (q.isEmpty()) "可添加应用（${candidates.size}）" else "搜索结果（${candidates.size}）")
        if (refreshing && apps.isEmpty()) {
            InfoCard("正在加载应用列表…")
        } else if (candidates.isEmpty()) {
            InfoCard(if (q.isEmpty()) "可添加的外部应用都已经加入。" else "没有找到与“${query.text}”匹配的应用。")
        } else {
            LiquidCard(Modifier.fillMaxWidth()) {
                candidates.forEachIndexed { i, pair ->
                    if (i > 0) HxDivider()
                    val pkg = pair.first
                    val label = pair.second
                    val limit = totalOn >= SettingsShortcut.MAX_ENTRIES
                    HxSwitchRow(
                        title = label,
                        summary = if (pkg in busy) "$pkg · 正在写入…"
                        else if (limit) "$pkg · 已达 ${SettingsShortcut.MAX_ENTRIES} 个上限"
                        else pkg,
                        checked = false,
                        enabled = pkg !in busy && !limit,
                        onCheckedChange = { want -> toggle(pkg, label, want) }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        MxText(
            text = "开关改动会写入系统属性（persist.mimupro.sc.*）；系统设置进程读取后注入首页。",
            modifier = Modifier.padding(horizontal = 4.dp),
            fontSize = 10.sp,
            color = c.onSurfaceVariantSummary
        )
    }
}

private fun matches(pair: Pair<String, String>, q: String): Boolean =
    pair.second.lowercase().contains(q) || pair.first.lowercase().contains(q)

@Composable
private fun SettingsShortcutSearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.onSurface.copy(alpha = 0.08f), shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MxText(text = "⌕", fontSize = 17.sp, color = c.onSurfaceVariantSummary)
        Spacer(Modifier.width(7.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            modifier = Modifier.weight(1f),
            textStyle = TextStyle(fontSize = 13.sp, color = c.onSurface),
            cursorBrush = SolidColor(c.primary),
            decorationBox = { inner ->
                if (value.text.isEmpty()) {
                    BasicText(
                        text = "搜索应用名称或包名",
                        style = TextStyle(fontSize = 13.sp, color = c.onSurfaceVariantSummary)
                    )
                }
                inner()
            }
        )
        if (value.text.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .width(26.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .clickable { onValueChange(TextFieldValue("")) },
                contentAlignment = Alignment.Center
            ) {
                MxText(text = "✕", fontSize = 11.sp, color = c.onSurfaceVariantSummary)
            }
        }
    }
}
