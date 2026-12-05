package com.mimu.ui.pro.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.SettingsShortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.text.BasicText

/**
 * SettingsShortcutScreen —— 「设置捷径」。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  干什么
 * ══════════════════════════════════════════════════════════════════════
 *  把任意应用的入口挂到**系统设置首页**，和 MIMU Pro 自己那条并排。
 *  手表桌面就那么大，常开的应用塞进「本来就要进的设置页」，比划一屏找图标快。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  交互（2026-12-05 改版）
 * ══════════════════════════════════════════════════════════════════════
 *  · **一个应用一行开关**：打开 = 加进设置首页，关闭 = 拿掉。
 *    上一版是「点整行添加 + 右侧 × 移除」两种动作，一行里塞了两种语义，
 *    在小屏上既容易点错，也不符合"设置项"的直觉 —— 开关才是设置项的语言。
 *  · 开关状态就是真实状态：每次操作完重新读一遍配置，不靠本地猜。
 *
 * ── 为什么写完要提示「重启设置进程才生效」 ──
 *  注入发生在设置首页创建 adapter 的时候。设置进程如果已经活着，
 *  adapter 早建好了，只有下一次进设置首页（或进程被回收）才会重新读配置。
 *  这不是缺陷，是 hook 的固有节奏，写在界面上比让使用者以为「没生效」更好。
 */
@Composable
fun SettingsShortcutScreen(a: MainActivity) {
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf(SettingsShortcut.read()) }
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    // 正在写入的包名：防止连点两下同一个开关，两次写盘互相覆盖
    var busy by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 扫一遍 PackageManager 要时间，放 IO 上，别卡首帧
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { SettingsShortcut.candidates(a) }
    }

    fun reload() {
        entries = SettingsShortcut.read()
    }

    fun toggle(pkg: String, label: String, want: Boolean) {
        if (pkg in busy) return
        busy = busy + pkg
        scope.launch {
            val (ok, text) = withContext(Dispatchers.IO) {
                if (want) {
                    val entry = SettingsShortcut.launcherEntry(a, pkg)
                    if (entry == null) false to "读取 $label 失败"
                    else SettingsShortcut.add(entry) to "已加入 $label"
                } else {
                    SettingsShortcut.remove(pkg) to "已移出 $label"
                }
            }
            msg = if (ok) text else "操作失败（需要 Root）"
            reload()
            busy = busy - pkg
        }
    }

    PageShell {
        InfoCard(
            "打开开关＝把该应用挂到系统设置首页，关闭＝拿掉。\n" +
                    "改完回到设置首页就能看到；没出现就进「开发者选项 → 重启设置进程」。"
        )

        SectionTitle("应用（已加入 ${entries.size} 个）")
        if (apps.isEmpty()) {
            InfoCard("没找到能添加的应用。")
        } else {
            Card(Modifier.fillMaxWidth()) {
                // 已加入的排前面：打开这一页最想看的通常是"我现在挂了哪些"
                val ordered = remember(entries, apps) {
                    apps.sortedWith(
                        compareByDescending<Pair<String, String>> { pair ->
                            entries.any { it.pkg == pair.first }
                        }.thenBy { it.second.lowercase() }
                    )
                }
                ordered.forEachIndexed { i, pair ->
                    if (i > 0) HxDivider()
                    val pkg = pair.first
                    val label = pair.second
                    val on = entries.any { it.pkg == pkg }
                    SuperSwitch(
                        title = label,
                        summary = when {
                            pkg in busy -> "正在写入…"
                            on -> "已在设置首页"
                            else -> pkg
                        },
                        checked = on,
                        onCheckedChange = { want -> toggle(pkg, label, want) }
                    )
                }
            }
        }

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = msg,
                style = TextStyle(fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
            )
        }

        Spacer(Modifier.height(10.dp))
        BasicText(
            text = "写入位置：/data/local/tmp/mimu_settings_entries.txt（需 Root）。\n" +
                    "注入只发生在「设置首页」，二级设置页不会出现这些条目。",
            style = TextStyle(
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        )
    }
}
