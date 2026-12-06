package com.mimu.ui.pro.ui.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Text
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.FileBrowser
import com.mimu.ui.pro.core.PluginManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WearCenter —— 手表适配版的「插件中心 / 插件开发指南 / 主题中心 / 主题制作器」。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么单独一个文件，而不是塞进 WearApp
 * ══════════════════════════════════════════════════════════════════════
 *  WearApp 已经是 1300 多行，再塞四页就没法快速定位了。这四页的共同点是
 *  **没有输入、只有选择**：手表屏上打字是一种折磨，而这几件事本质都是
 *  "从已有项里挑一个" —— 列表 + 开关 + 一键动作就够了。
 *
 *  ★ 这一页只做"选择"，完整的配色/字体/间距编辑仍在 MIMUX 的主题制作器里做。
 *    不是功能残缺：1.5 英寸屏上摆一排颜色选择器和输入框，点十次能错八次。
 *    手表上给三套**成型的预设**，点一下就能用，这是这块屏能承载的合理范围。
 *
 *  ★ 文件选择走内置浏览器（[FileBrowser]），不用系统选择器：
 *    这块表上装的文件管理器很少，系统选择器拉起来常常是空的、直接弹回原页，
 *    看起来就是"点了没反应"。列目录虽然朴素，但每次都能正常工作。
 */
// =====================================================================
//  插件中心
// =====================================================================

@Composable
internal fun WPluginCenter(a: MainActivity, back: () -> Unit, go: (String) -> Unit) {
    var ver by remember { mutableStateOf(0) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 选包：目录浏览 → 点文件即安装
    if (picking) {
        WFilePicker(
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

    /**
     * 执行一次插件。
     *
     * ★ 一次只跑一个：插件的命令排在同一条 su 队列上，连点三个只会得到
     *   三段交错输出，看起来像"乱码"。忙碌时直接忽略后续点击。
     */
    fun run(p: PluginManager.Plugin) {
        if (busy.isNotEmpty()) return
        busy = p.name
        msg = "正在执行：${p.name}"
        scope.launch {
            val results = withContext(Dispatchers.IO) { PluginManager.run(a, p) }
            results.forEach { r ->
                // 历史里只留一行摘要：手表屏一行放不下完整命令 + 读回值
                PluginManager.pushHistory(a, "${p.name} ${if (r.ok) "✓" else "✗"}")
            }
            val ok = results.count { it.ok }
            busy = ""
            msg = if (results.isEmpty()) "「${p.name}」没有可执行动作" else "「${p.name}」$ok/${results.size} 条成功"
            ver++
        }
    }

    WearPage(
        title = "插件",
        subtitle = when {
            busy.isNotEmpty() -> "执行中：$busy"
            list.isEmpty() -> "还没有插件"
            else -> "已装 ${list.size} 个"
        },
        onBack = back
    ) {
        enter(0) {
            WM3Button("从文件安装插件") { picking = true }
        }
        enter(1) {
            WM3Button("安装内置示例", primary = false) {
                val n = PluginManager.installSamples(a)
                ver++
                msg = "已安装 $n 个示例插件"
            }
        }

        if (list.isEmpty()) {
            enter(2) {
                WM3Row("列表是空的", "先装一个示例，看看 manifest 长什么样") { picking = true }
            }
        }

        list.forEachIndexed { i, p ->
            val on = PluginManager.isOn(a, p.id)
            enter(3 + i) {
                Column {
                    // 开关只负责"要不要让它跑"，具体执行放到下面的按钮上 ——
                    // 打开开关就顺手执行一次的话，停用再启用会变成一次误触发。
                    WToggle(
                        title = p.name,
                        summary = if (on) {
                            "已启用 · ${p.actions.size} 个动作"
                        } else {
                            (p.summary.ifBlank { "v${p.version}" }) + " · 未启用"
                        },
                        icon = Icons.Rounded.Build,
                        checked = on
                    ) { v ->
                        PluginManager.setOn(a, p.id, v)
                        ver++
                        msg = if (v) "已启用「${p.name}」" else "已停用「${p.name}」"
                    }
                    if (on) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(Modifier.weight(1f)) {
                                WM3Button(
                                    text = when {
                                        busy == p.name -> "执行中…"
                                        p.screen.isNotBlank() -> "打开页面"
                                        else -> "执行一次"
                                    },
                                    primary = false
                                ) {
                                    if (p.screen.isNotBlank()) go(p.screen) else run(p)
                                }
                            }
                            Box(Modifier.weight(0.62f)) {
                                WM3Button(text = "卸载", danger = true) {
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
                }
            }
        }

        if (msg.isNotBlank()) {
            item { WM3Note(msg) }
        }

        enter(3 + list.size) {
            WM3Row("插件开发指南", "字段、示例、能力边界", Icons.Rounded.Info) {
                go("plugin-guide")
            }
        }
    }
}

// =====================================================================
//  插件开发指南（纯阅读页）
// =====================================================================

@Composable
internal fun WPluginGuide(back: () -> Unit) {
    // ★ 自己排版，不复用 MIMUX 的说明页：
    //   那页是按手机宽度写的多列长文，直接搬过来会全是横向溢出。
    val sections = listOf(
        "插件是什么" to
                "一个 manifest.json。它只声明「要做什么」，执行时用的是本应用已经拿到的权限，" +
                "插件自己拿不到任何额外能力 —— 这是安全边界，也是它能跨版本稳定运行的原因。",
        "放在哪里" to
                "安装后落在应用私有目录 plugins/<id>/，manifest.json 必须在根上。" +
                "带资源的插件打成 zip，manifest 也可以在一层子目录里。",
        "最小示例" to
                "{\n" +
                "  \"id\": \"screen_on\",\n" +
                "  \"name\": \"屏幕常亮\",\n" +
                "  \"version\": \"1.0\",\n" +
                "  \"summary\": \"养成看表不熄屏\",\n" +
                "  \"actions\": [\n" +
                "    {\"type\": \"settings\", \"ns\": \"system\",\n" +
                "     \"key\": \"screen_off_timeout\", \"value\": \"2147483647\"}\n" +
                "  ]\n" +
                "}",
        "动作类型" to
                "settings —— 走系统设置项，执行完会读回真实值；\n" +
                "prop —— 写系统属性；\n" +
                "shell —— 原样执行一段命令，作者自己负责正确性。",
        "写之前想清楚" to
                "只有声明在 actions 里的动作会被执行；涉及系统状态的改动要能撤销，" +
                "否则使用者只能靠恢复出厂设置回到原状。"
    )

    WearPage("插件指南", "应用内阅读 · 不用联网", back) {
        sections.forEachIndexed { i, (head, body) ->
            enter(i) {
                // ★ 不要用 WCard：那是 AI 版的卡片（底色取 AI 的明暗），
                //   在手表版的浅色底上会变成"深卡 + 深字"，几乎读不出来（截图确认过）。
                //   这里直接按 MD3 卡片的形态拼一个：18dp 圆角 + 卡片底色。
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(WM3.card)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = head,
                        color = WM3.title,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.size(3.dp))
                    Text(
                        text = body,
                        color = WM3.sub,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}

// =====================================================================
//  主题中心
// =====================================================================

@Composable
internal fun WThemeCenter(a: MainActivity, back: () -> Unit, go: (String) -> Unit) {
    var msg by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    // 读一下版本号就等于订阅了：选完主题 / 装完包，这一页立刻重排
    val centerVer = ThemeCenter.version
    val currentId = ThemeCenter.currentId(a)
    val list = remember(centerVer) { ThemeCenter.all(a) }

    if (picking) {
        WFilePicker(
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

    WearPage("主题中心", "内置与已装共 ${list.size} 个 · 点一下即应用", back) {
        enter(0) {
            WM3Button("导入主题包") { picking = true }
        }
        list.forEachIndexed { i, t ->
            enter(1 + i) {
                WThemeRow(
                    name = t.name,
                    sub = if (t.custom) "第三方 · ${t.author.ifBlank { "未知作者" }}" else "内置",
                    primary = t.primary,
                    background = t.background,
                    current = t.id == currentId
                ) {
                    // 选主题会按既有约定重建任务（三棵界面树与壁纸层都缓存过旧配色，
                    // 只改偏好不重建会看到"改了但没变"），所以这里不做额外确认
                    ThemeCenter.select(a, t.id)
                }
            }
        }
        if (msg.isNotBlank()) {
            item { WM3Note(msg) }
        }
        enter(1 + list.size) {
            WM3Row("主题制作器", "三套预设 · 选一套即生成", Icons.Rounded.Build) {
                go("theme-maker")
            }
        }
    }
}

// =====================================================================
//  主题制作器（手表屏：只做预设选择）
// =====================================================================

/** 一套预设色板。字段与 [ThemeCenter.saveCustom] 需要的四项颜色一一对应。 */
private data class WPreset(
    val name: String,
    val background: Color,
    val surface: Color,
    val primary: Color,
    val onSurface: Color
)

// 三套预设取的是内置主题里最耐看的三组配色，深浅都有：
// 手表屏多是深色底，但白天户外又会切浅色，所以两种都留一套。
private val W_PRESETS = listOf(
    WPreset("预设·晨雾", Color(0xFFF2F3F5), Color(0xB3FFFFFF), Color(0xFF3482FF), Color(0xFF0F0F10)),
    WPreset("预设·暖砂", Color(0xFFF7E7D6), Color(0xB3FFF7EE), Color(0xFFE08B3C), Color(0xFF3A2A18)),
    WPreset("预设·松墨", Color(0xFF14171D), Color(0xB3262B33), Color(0xFF6EA8FF), Color(0xFFE8EEF6))
)

@Composable
internal fun WThemeMaker(a: MainActivity, back: () -> Unit) {
    var msg by remember { mutableStateOf("") }
    var ver by remember { mutableStateOf(0) }
    val currentName = remember(ver) { ThemeCenter.current(a).name }

    WearPage("主题制作器", "选一套预设 · 点一下即生成并应用", back) {
        W_PRESETS.forEachIndexed { i, p ->
            enter(i) {
                WThemeRow(
                    name = p.name,
                    sub = "点击生成并应用",
                    primary = p.primary,
                    background = p.background,
                    current = currentName == p.name
                ) {
                    // 同名主题已经存在就直接选它 —— 反复点同一套预设不该堆出十个一样的主题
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
            }
        }
        if (msg.isNotBlank()) {
            item { WM3Note(msg) }
        }
        item {
            WM3Note("字体、圆角、间距和背景图在 MIMUX 的主题制作器里调；这块表上只做选择，不做输入。")
        }
    }
}

// =====================================================================
//  共用：主题行 / 文件浏览器
// =====================================================================

/**
 * 主题行：左边一块双色圆点预览主题，右边名字 + 来源，当前主题标出来。
 *
 * ★ 为什么不用 WM3Row：它只接受 ImageVector 图标，画不出"这套主题什么颜色"。
 *   主题列表里颜色本身就是信息，用通用图标等于把最有用的那一条扔掉。
 */
@Composable
private fun WThemeRow(
    name: String,
    sub: String,
    primary: Color,
    background: Color,
    current: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(0.dp),
        colors = CardDefaults.cardColors(containerColor = WM3.card, contentColor = WM3.title)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(background),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(15.dp).clip(CircleShape).background(primary))
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = WM3.title,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sub,
                    color = WM3.sub,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (current) {
                Text(text = "当前", color = WM3.accent, fontSize = 14.sp)
            }
        }
    }
}

/**
 * 可选项卡片：标题 + 一行说明 + 右侧「当前」标记。
 *
 * ★ 为什么不用 WM3Row：它右侧固定画一个「›」，语义是"进去还有一层"。
 *   这里是**就地选择**（点一下就生效，页面不变），用箭头会误导。
 *   选中态用一个文字标记而不是对勾图标：这块屏上对勾只有 12px 高，看不清。
 */
@Composable
internal fun WSelectCard(
    title: String,
    sub: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(0.dp),
        colors = CardDefaults.cardColors(containerColor = WM3.card, contentColor = WM3.title)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = WM3.title,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sub,
                    color = WM3.sub,
                    fontSize = 13.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Text(text = "当前", color = WM3.accent, fontSize = 14.sp)
            }
        }
    }
}

/**
 * 内置文件浏览器（手表屏版本）。
 *
 * @param accept 判断一个文件能不能选。目录永远可选（用来往下钻）。
 *
 * ★ 只列当前目录、不显示隐藏文件：这块屏一页放五六行，
 *   把 /sdcard 下的 . 开头目录也列出来只会把"下载"挤出屏幕。
 */
@Composable
private fun WFilePicker(
    title: String,
    accept: (String) -> Boolean,
    onBack: () -> Unit,
    onPick: (String) -> Unit
) {
    var dir by remember { mutableStateOf(FileBrowser.startDir()) }
    val entries = remember(dir) { FileBrowser.list(dir) }
    val parent = remember(dir) { FileBrowser.parent(dir) }
    val usable = entries.filter { it.dir || accept(it.name) }

    WearPage(title, dir, onBack = onBack) {
        enter(0) {
            WM3Row("上一级", if (parent == dir) "已经是根目录" else parent) {
                if (parent != dir) dir = parent
            }
        }
        if (usable.isEmpty()) {
            enter(1) {
                WM3Row("这里没有可用的文件", "换一个目录再找") { }
            }
        }
        usable.forEachIndexed { i, e ->
            enter(1 + i) {
                WM3Row(
                    title = e.name,
                    summary = if (e.dir) "目录" else FileBrowser.sizeText(e.size)
                ) {
                    if (e.dir) dir = e.path else onPick(e.path)
                }
            }
        }
    }
}
