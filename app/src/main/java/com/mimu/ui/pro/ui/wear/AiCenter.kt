package com.mimu.ui.pro.ui.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.FileBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AiCenter —— AI 自绘版的「主题中心 / 主题制作器」。
 *
 * 与手表适配版对应那两页**功能一一对齐**，但它们各用自己那套组件：
 *  · 手表版走 MD3 官方 Card / Button；
 *  · 这一版走自绘卡片 + 胶囊（[AiCapsule]），保持 iOS 那种"只有主次两档"的层级。
 *
 * ★ 为什么不做成"一套代码 + 主题参数"：
 *   两套界面的差别不只是颜色，还有版式（MD3 有官方按压与涟漪，自绘版刻意不要涟漪）。
 *   合并成一个函数后每个分支都要写 if，改一处动两套，最后谁都不敢动。
 *
 * ★ 这一版仍然只做选择，不做输入：手表屏打字等于劝退。
 */
// =====================================================================
//  主题中心
// =====================================================================

@Composable
internal fun AThemeCenter(a: MainActivity, back: () -> Unit, go: (String) -> Unit) {
    var msg by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    // 读版本号 = 订阅：选完/装完主题这一页立刻重排
    val centerVer = ThemeCenter.version
    val currentId = ThemeCenter.currentId(a)
    val list = remember(centerVer) { ThemeCenter.all(a) }

    if (picking) {
        AFilePicker(
            title = "选择主题包",
            accept = { it.endsWith(".zip", true) || it.endsWith(".mimu-theme", true) },
            onBack = { picking = false },
            onPick = { path ->
                picking = false
                val local = FileBrowser.copyToCache(a, path, "picked_theme.zip")
                if (local == null) {
                    msg = "读不到这个文件"
                } else {
                    val r = ThemeCenter.installFromFile(a, local)
                    msg = r.fold(
                        onSuccess = { "已安装「${it.name}」" },
                        onFailure = { "装不上：${it.message ?: "包格式不对"}" }
                    )
                }
            }
        )
        return
    }

    WPage("主题中心", "内置与已装共 ${list.size} 个 · 点一下即应用", onBack = back) {
        AiCapsule("导入主题包", primary = false) { picking = true }
        Spacer(Modifier.height(8.dp))

        list.forEach { t ->
            AThemeRow(
                name = t.name,
                sub = if (t.custom) "第三方 · ${t.author.ifBlank { "未知作者" }}" else "内置",
                primary = t.primary,
                background = t.background,
                current = t.id == currentId
            ) {
                // 选主题会按既有约定重建任务：三棵界面树与壁纸层都缓存过旧配色
                ThemeCenter.select(a, t.id)
            }
            Spacer(Modifier.height(6.dp))
        }

        if (msg.isNotBlank()) WHint(msg)

        Spacer(Modifier.height(2.dp))
        WCard {
            WRow(
                title = "主题制作器",
                icon = Icons.Rounded.Build,
                sub = "三套预设 · 选一套即生成",
                showChevron = true,
                onClick = { go("theme-maker") }
            )
        }
    }
}

// =====================================================================
//  主题制作器
// =====================================================================

/** 与手表版同一组预设：两套界面给出的选择必须一致，否则"换界面"会变成换产品。 */
private data class APreset(
    val name: String,
    val background: Color,
    val surface: Color,
    val primary: Color,
    val onSurface: Color
)

private val A_PRESETS = listOf(
    APreset("预设·晨雾", Color(0xFFF2F3F5), Color(0xB3FFFFFF), Color(0xFF3482FF), Color(0xFF0F0F10)),
    APreset("预设·暖砂", Color(0xFFF7E7D6), Color(0xB3FFF7EE), Color(0xFFE08B3C), Color(0xFF3A2A18)),
    APreset("预设·松墨", Color(0xFF14171D), Color(0xB3262B33), Color(0xFF6EA8FF), Color(0xFFE8EEF6))
)

@Composable
internal fun AThemeMaker(a: MainActivity, back: () -> Unit) {
    var msg by remember { mutableStateOf("") }
    var ver by remember { mutableStateOf(0) }
    val currentName = remember(ver) { ThemeCenter.current(a).name }

    WPage("主题制作器", "选一套预设 · 点一下即生成并应用", onBack = back) {
        A_PRESETS.forEach { p ->
            AThemeRow(
                name = p.name,
                sub = "点击生成并应用",
                primary = p.primary,
                background = p.background,
                current = currentName == p.name
            ) {
                // 同名主题已存在就直接选，不重复生成
                val exist = ThemeCenter.all(a).firstOrNull { it.name == p.name }
                if (exist != null) {
                    ThemeCenter.select(a, exist.id)
                } else {
                    val t = ThemeCenter.saveCustom(
                        a, p.name, p.background, p.surface, p.primary, p.onSurface, radius = 18
                    )
                    ThemeCenter.select(a, t.id)
                }
                ver++
                msg = "已应用「${p.name}」"
            }
            Spacer(Modifier.height(6.dp))
        }
        if (msg.isNotBlank()) WHint(msg)
        WHint("字体、圆角、间距和背景图在 MIMUX 的主题制作器里调；这块表上只做选择，不做输入。")
    }
}

// =====================================================================
//  共用：主题行 / 文件浏览器
// =====================================================================

/** 主题行：左边双色圆点预览配色，右边名字 + 来源，当前主题标出来。 */
@Composable
private fun AThemeRow(
    name: String,
    sub: String,
    primary: Color,
    background: Color,
    current: Boolean,
    onClick: () -> Unit
) {
    WCard {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(background),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(15.dp).clip(CircleShape).background(primary))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = name,
                    style = TextStyle(fontSize = 15.sp, color = WC.text),
                    maxLines = 1
                )
                BasicText(
                    text = sub,
                    style = TextStyle(fontSize = 12.sp, color = WC.sub),
                    maxLines = 1
                )
            }
            if (current) {
                BasicText(text = "当前", style = TextStyle(fontSize = 12.5.sp, color = WC.accent))
            } else {
                AiCapsule("应用", Modifier.width(58.dp), primary = false) { onClick() }
            }
        }
    }
}

/** 内置文件浏览器（AI 版）：只列当前目录里能用的项，目录可继续往下钻。 */
@Composable
private fun AFilePicker(
    title: String,
    accept: (String) -> Boolean,
    onBack: () -> Unit,
    onPick: (String) -> Unit
) {
    var dir by remember { mutableStateOf(FileBrowser.startDir()) }
    val entries = remember(dir) { FileBrowser.list(dir) }
    val parent = remember(dir) { FileBrowser.parent(dir) }
    val usable = entries.filter { it.dir || accept(it.name) }

    WPage(title, dir, onBack = onBack) {
        WCard {
            WRow(
                title = "上一级",
                sub = if (parent == dir) "已经是根目录" else parent,
                showChevron = parent != dir,
                onClick = { if (parent != dir) dir = parent }
            )
        }
        Spacer(Modifier.height(6.dp))

        if (usable.isEmpty()) {
            WCard {
                WRow(title = "这里没有可用的文件", sub = "换一个目录再找", onClick = { })
            }
        }
        usable.forEach { e ->
            WCard {
                WRow(
                    title = e.name,
                    sub = if (e.dir) "目录" else FileBrowser.sizeText(e.size),
                    showChevron = e.dir,
                    onClick = { if (e.dir) dir = e.path else onPick(e.path) }
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
