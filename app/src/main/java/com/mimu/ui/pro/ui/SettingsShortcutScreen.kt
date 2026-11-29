package com.mimu.ui.pro.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.SettingsShortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.BasicText
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
 *  交互上的两个取舍
 * ══════════════════════════════════════════════════════════════════════
 *  · **点一下就是添加，不是勾选**：手表上最省事的模型是「点 = 动作」，
 *    没有复选框、没有确认弹窗（184dp 宽的屏幕上弹窗会盖掉半个界面）。
 *  · **移除也直接点**：已添加的行右侧一个 ×，点一下即移除。
 *    真要防误触就得加二次确认，那反而比误删更烦 —— 加回来只要再点一次。
 *
 * ── 为什么写完要提示「重启设置进程才生效」 ──
 *  注入发生在设置首页创建 adapter 的时候。设置进程如果已经活着，
 *  adapter 早建好了，只有下一次进设置首页（或进程被回收）才会重新读配置。
 *  这不是缺陷，是 hook 的固有节奏，写在界面上比让使用者以为「没生效」更好。
 */
@Composable
fun SettingsShortcutScreen(a: MainActivity) {
    val c = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf(SettingsShortcut.read()) }
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    // 枚举已安装应用要扫一遍 PackageManager，放 IO 上，别卡住首帧
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { SettingsShortcut.candidates(a) }
    }

    fun reload() {
        entries = SettingsShortcut.read()
    }

    PageShell {
        InfoCard(
            "把应用挂到系统设置首页，和 MIMU Pro 那条入口并排。\n" +
                    "点一下应用就是加进去；点右侧 × 就是移除。\n" +
                    "加完回到设置首页就能看到（没出现就进「开发者选项 → 重启设置进程」）。"
        )

        // ── 已添加 ──
        SectionTitle("已添加 ${entries.size} 个")
        if (entries.isEmpty()) {
            InfoCard("还没有。从下面挑一个应用试试。")
        } else {
            Card(Modifier.fillMaxWidth()) {
                entries.forEachIndexed { i, e ->
                    if (i > 0) HxDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                text = e.label,
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.onSurface
                                )
                            )
                            BasicText(
                                text = e.pkg,
                                style = TextStyle(fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                            )
                        }
                        // 移除：单独给一块 40dp 的触控区，别和整行点击抢手势
                        Box(
                            Modifier
                                .size(40.dp)
                                .tapNoRipple {
                                    if (busy) return@tapNoRipple
                                    busy = true
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            SettingsShortcut.remove(e.pkg)
                                        }
                                        msg = if (ok) "已移除 ${e.label}" else "移除失败（需要 Root）"
                                        reload()
                                        busy = false
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = rememberVectorPainter(Icons.Rounded.Close),
                                contentDescription = "移除",
                                colorFilter = ColorFilter.tint(c.onSurfaceVariantSummary),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = msg,
                style = TextStyle(fontSize = 11.sp, color = c.primary)
            )
        }

        // ── 可添加 ──
        SectionTitle("可添加的应用")
        if (apps.isEmpty()) {
            InfoCard("没找到能添加的应用。")
        } else {
            Card(Modifier.fillMaxWidth()) {
                apps.forEachIndexed { i, pair ->
                    if (i > 0) HxDivider()
                    val pkg = pair.first
                    val label = pair.second
                    val already = entries.any { it.pkg == pkg }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .tapNoRipple {
                                if (busy || already) return@tapNoRipple
                                busy = true
                                scope.launch {
                                    val entry = withContext(Dispatchers.IO) {
                                        SettingsShortcut.launcherEntry(a, pkg)
                                    }
                                    if (entry == null) {
                                        msg = "读取 $label 失败"
                                    } else {
                                        val ok = withContext(Dispatchers.IO) {
                                            SettingsShortcut.add(entry)
                                        }
                                        msg = if (ok) "已添加 $label" else "添加失败（需要 Root）"
                                        reload()
                                    }
                                    busy = false
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                text = label,
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    color = if (already) c.onSurfaceVariantSummary else c.onSurface
                                )
                            )
                            BasicText(
                                text = if (already) "已在设置里" else pkg,
                                style = TextStyle(
                                    fontSize = 10.sp,
                                    color = c.onSurfaceVariantSummary
                                )
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Image(
                            painter = rememberVectorPainter(Icons.Rounded.Add),
                            contentDescription = "添加",
                            colorFilter = ColorFilter.tint(
                                if (already) c.onSurfaceVariantSummary.copy(alpha = 0.35f) else c.primary
                            ),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        BasicText(
            text = "写入位置：/data/local/tmp/mimu_settings_entries.txt（需 Root）。\n" +
                    "注入只发生在「设置首页」，二级设置页不会出现这些条目。",
            style = TextStyle(
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = c.onSurfaceVariantSummary
            )
        )
    }
}

/**
 * 无涟漪点击。
 *
 * 手表上 ripple 的扩散半径比屏还大，看起来像整屏闪一下；
 * 这里用 detectTapGestures 直接吃点击，不产生任何 indication。
 */
private fun Modifier.tapNoRipple(onClick: () -> Unit): Modifier =
    this.pointerInput(Unit) {
        detectTapGestures { onClick() }
    }
