package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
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
import com.mimu.ui.pro.ui.design.HxSwitchRow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * SettingsShortcutScreen —— 「设置捷径」。
 *
 * 把应用挂到**系统设置首页**，和 MIMU Pro 自己那条并排。
 * 一个应用一行开关：打开＝加进去，关闭＝拿掉。
 *
 * ★ 2026-12-05 修「开关关不掉」：
 *   原来 checked 直接绑在"读回来的配置"上，而写入要过一次 root（几十到几百毫秒）。
 *   这段时间开关不翻，写完之后读到的又是旧值，于是弹回去 —— 用起来就是"点了没反应"。
 *   现在先在本地翻状态（跟手立即生效），写盘失败再回滚，最后以真实配置为准。
 */
@Composable
fun SettingsShortcutScreen(a: MainActivity) {
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 这一页的所有写入都要过 root（改系统属性）；没 root 时开关拨了也不会生效，
    // 所以进页面先测一次，直接摆在界面上，别让人一个个开关去试。
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        if (rootOk == null) {
            rootOk = withContext(Dispatchers.IO) { com.mimu.ui.pro.core.Root.available() }
        }
    }

    /** 哪些包已经挂上了 —— 界面只认这个，操作时先改它。 */
    var onSet by remember { mutableStateOf(SettingsShortcut.read().map { it.pkg }.toSet()) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { SettingsShortcut.candidates(a) }
        onSet = withContext(Dispatchers.IO) { SettingsShortcut.read().map { it.pkg }.toSet() }
    }

    fun syncFromDisk() {
        onSet = SettingsShortcut.read().map { it.pkg }.toSet()
    }

    fun toggle(pkg: String, label: String, want: Boolean) {
        if (pkg in busy) return
        // ① 先本地翻：开关必须立刻跟手，不能等 root 回来
        val prev = onSet
        onSet = if (want) onSet + pkg else onSet - pkg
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
            // ② 失败回滚，别让界面显示一个不存在的状态
            if (!ok) onSet = prev

            // ③ 以真实配置为准 —— 但要说清"为什么没生效"。
            //   这台机器上 setprop 可能没 root、或被 SELinux 拦；命令返回 0 不等于属性变了。
            //   以前只看返回码，于是开关会自己弹回去、也不给任何提示，
            //   用起来就是"点了没反应、加不上也关不掉"。
            val realAfter = withContext(Dispatchers.IO) {
                SettingsShortcut.read().map { it.pkg }.toSet()
            }
            onSet = realAfter
            val landed = if (want) pkg in realAfter else pkg !in realAfter
            msg = when {
                landed && want -> "已加入 $label"
                landed -> "已移出 $label"
                !ok -> "写入失败：没有 root 权限"
                else -> "没写进去：系统属性未变更（检查 root 授权或 SELinux）"
            }
            busy = busy - pkg
        }
    }

    PageShell {
        if (rootOk == false) {
            BasicText(
                text = "未获得 Root 权限，开关改动不会生效。请先在 Root 管理器中授权，再重开本页。",
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                style = TextStyle(fontSize = 11.sp, color = MiuixTheme.colorScheme.error)
            )
        }

        SectionTitle("应用（已加入 ${onSet.size} 个）")
        if (apps.isEmpty()) {
            InfoCard("没找到能添加的应用。")
        } else {
            LiquidCard(Modifier.fillMaxWidth()) {
                val ordered = remember(onSet, apps) {
                    apps.sortedWith(
                        compareByDescending<Pair<String, String>> { it.first in onSet }
                            .thenBy { it.second.lowercase() }
                    )
                }
                ordered.forEachIndexed { i, pair ->
                    if (i > 0) HxDivider()
                    val pkg = pair.first
                    val label = pair.second
                    // ★ 2026-12-18：统一走 HxSwitchRow（整行可点 + 配色走全应用同一份映射）。
                    HxSwitchRow(
                        title = label,
                        summary = when {
                            pkg in busy -> "正在写入…"
                            pkg in onSet -> "已在设置首页"
                            else -> ""
                        },
                        checked = pkg in onSet,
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
            text = "改完返回设置首页即可看到；如未出现，可在「开发者选项 → 重载设置」中重新加载。",
            style = TextStyle(fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        )
    }
}
