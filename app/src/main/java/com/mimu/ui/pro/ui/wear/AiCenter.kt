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
import com.mimu.ui.pro.core.PluginManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AiCenter —— AI 自绘版的「插件中心 / 插件开发指南 / 主题中心 / 主题制作器」。
 *
 * 与手表适配版 [WPluginCenter] 那四页**功能一一对齐**，但它们各用自己那套组件：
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
//  插件中心
// =====================================================================

@Composable
internal fun APluginCenter(a: MainActivity, back: () -> Unit, go: (String) -> Unit) {
    var ver by remember { mutableStateOf(0) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (picking) {
        AFilePicker(
            title = "选择插件包",
            accept = { it.endsWith(".json", true) || it.endsWith(".zip", true) },
            onBack = { picking = false },
            onPick = { path ->
                picking = false
                val local = FileBrowser.copyToCache(
                    a, path,
                    if (path.endsWith(".zip", true)) "picked_plugin.zip" else "picked_plugin.json"
                )
                if (local == null) {
                    msg = "读不到这个文件"
                } else {
                    val name = PluginManager.installFromFile(a, local)
                    ver++
                    msg = if (name == null) "装不上：包里没有可用的 manifest.json" else "已安装：$name"
                }
            }
        )
        return
    }

    val list = remember(ver) { PluginManager.installed(a) }

    fun run(p: PluginManager.Plugin) {
        if (busy.isNotEmpty()) return      // 一条 su 队列，跑着的时候再点只会得到交错输出
        busy = p.name
        msg = "正在执行：${p.name}"
        scope.launch {
            val results = withContext(Dispatchers.IO) { PluginManager.run(a, p) }
            results.forEach { r ->
                PluginManager.pushHistory(a, "${p.name} ${if (r.ok) "✓" else "✗"}")
            }
            val ok = results.count { it.ok }
            busy = ""
            msg = if (results.isEmpty()) "「${p.name}」没有可执行动作" else "「${p.name}」$ok/${results.size} 条成功"
            ver++
        }
    }

    WPage(
        title = "插件",
        subtitle = when {
            busy.isNotEmpty() -> "执行中：$busy"
            list.isEmpty() -> "还没有插件"
            else -> "已装 ${list.size} 个"
        },
        onBack = back
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiCapsule("从文件安装", Modifier.weight(1f), primary = true) { picking = true }
            AiCapsule("装示例", Modifier.weight(1f), primary = false) {
                val n = PluginManager.installSamples(a)
                ver++
                msg = "已安装 $n 个示例插件"
            }
        }
        Spacer(Modifier.height(8.dp))

        if (list.isEmpty()) {
            WCard {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    BasicText(
                        text = "列表是空的",
                        style = TextStyle(fontSize = 15.sp, color = WC.text)
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        text = "先装一个示例，看看 manifest 长什么样；也可以从文件装。",
                        style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = WC.sub)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        list.forEach { p ->
            val on = PluginManager.isOn(a, p.id)
            WCard {
                WSwitchRow(
                    title = p.name,
                    icon = Icons.Rounded.Build,
                    tint = WC.accent,
                    sub = if (on) "已启用 · ${p.actions.size} 个动作" else "未启用 · v${p.version}",
                    checked = on
                ) { v ->
                    PluginManager.setOn(a, p.id, v)
                    ver++
                    msg = if (v) "已启用「${p.name}」" else "已停用「${p.name}」"
                }
                if (on) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiCapsule(
                            text = when {
                                busy == p.name -> "执行中…"
                                p.screen.isNotBlank() -> "打开页面"
                                else -> "执行一次"
                            },
                            modifier = Modifier.weight(1f),
                            primary = false,
                            enabled = busy.isEmpty()
                        ) {
                            if (p.screen.isNotBlank()) go(p.screen) else run(p)
                        }
                        AiCapsule("卸载", Modifier.weight(0.6f), primary = false, danger = true) {
                            if (PluginManager.remove(a, p)) {
                                ver++
                                msg = "已卸载「${p.name}」"
                            } else {
                                msg = "卸载失败：插件目录删不掉"
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (msg.isNotBlank()) {
            WHint(msg)
        }

        WCard {
            WRow(
                title = "插件开发指南",
                icon = Icons.Rounded.Info,
                sub = "字段、示例、能做什么、注意事项",
                showChevron = true,
                onClick = { go("plugin-guide") }
            )
        }
    }
}

// =====================================================================
//  插件开发指南
// =====================================================================

@Composable
internal fun APluginGuide(back: () -> Unit) {
    val sections = listOf(
        "插件是什么" to
                "一个 manifest.json。它只声明要做什么，执行时借用本应用已有的权限，" +
                "插件自己拿不到额外能力 —— 这是安全边界，也是它能跨版本稳定的原因。",
        "放在哪里" to
                "安装后落在应用私有目录 plugins/<id>/，manifest.json 要在根上。" +
                "带资源的插件打成 zip，manifest 允许在一层子目录里。",
        "最小示例" to
                "{\n" +
                "  \"id\": \"screen_on\",\n" +
                "  \"name\": \"屏幕常亮\",\n" +
                "  \"version\": \"1.0\",\n" +
                "  \"actions\": [\n" +
                "    {\"type\": \"settings\", \"ns\": \"system\",\n" +
                "     \"key\": \"screen_off_timeout\", \"value\": \"2147483647\"}\n" +
                "  ]\n" +
                "}",
        "动作类型" to
                "settings —— 系统设置项，执行完会读回真实值；\n" +
                "prop —— 写系统属性；\n" +
                "shell —— 原样执行一段命令，正确性由作者负责。",
        "写之前想清楚" to
                "只有声明在 actions 里的动作会被执行。改动系统状态的插件要能撤销，" +
                "否则使用者只能靠恢复出厂设置回原状。"
    )

    WPage("插件指南", "应用内阅读 · 不用联网", onBack = back) {
        sections.forEach { (head, body) ->
            WCard {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                    BasicText(
                        text = head,
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = WC.text)
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        text = body,
                        style = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp, color = WC.sub)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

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
