package com.mimu.ui.pro.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.ui.design.HxPage
import com.mimu.ui.pro.ui.design.HxSectionTitle
import com.mimu.ui.pro.ui.design.LiquidCard
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * ADB 调试（2027-01-01）：
 *   · 通过 `adb shell am start -n com.mimu.ui.pro/.MainActivity --es route <页面标识>` 打开/切换页面；
 *   · 三套界面的所有功能页、分类页、底栏标签都登记在 [AdbRoutes.entries]；
 *   · 开发者选项不支持通过 ADB 打开（resolve 直接返回 Forbidden）；
 *   · ADB 调试页本身位于开发者选项内部，也不在可打开列表里。
 */
object AdbRoutes {

    data class Entry(val id: String, val title: String, val group: String)

    sealed interface Hit {
        data class Ok(val route: String) : Hit
        object Forbidden : Hit
        object Unknown : Hit
    }

    private val EXCLUDED = setOf(
        "dev", "devgate", "developer", "developer-options", "developer_options",
        "adb", "adb-debug", "adb_debug", "adbdebug"
    )

    private val ALIASES = mapOf(
        "root" to "home",
        "system" to "tab:sys",
        "look" to "tab:look",
        "settings" to "tab:settings",
        "console" to "root-console"
    )

    private val EXTRA: List<Entry> = listOf(
        Entry("theme-center", "主题中心", "实验性"),
        Entry("theme-maker", "主题制作器", "主题中心"),
        Entry("walk-steps", "步数改写", "实验性"),
        Entry("systemui-enhance", "SystemUI 增强", "实验性"),
        Entry("safety", "安全性", "设置"),
        Entry("perm-sheet", "权限窗", "系统增强"),
        Entry("weather", "天气", "其他页面"),
        Entry("mood", "情绪测量", "设置"),
        Entry("diag", "诊断与测试", "设置"),
        Entry("torch", "手电筒", "工具"),
        Entry("timer", "计时", "工具"),
        Entry("market", "市场", "待完善"),
        Entry("market-submit", "提交到市场", "待完善"),
        Entry("market-mine", "我的投稿", "待完善")
    )

    /** 所有支持 ADB 打开的页面（不含开发者选项与 ADB 调试本身）。 */
    val entries: List<Entry> = buildList {
        add(Entry("home", "首页", "导航"))
        Catalog.groups.forEach { g ->
            add(Entry("tab:${g.key}", "${g.title}（底栏标签）", "导航"))
            add(Entry(Catalog.catRoute(g.key), "${g.title}（分类页）", "导航"))
            g.items.forEach { add(Entry(it.route, it.title, g.title)) }
        }
        addAll(EXTRA)
    }.distinctBy { it.id }

    fun command(route: String): String =
        "adb shell am start -n com.mimu.ui.pro/.MainActivity --es route $route"

    fun resolve(raw: String): Hit {
        val r = raw.trim()
        if (r.isEmpty()) return Hit.Unknown
        val lower = r.lowercase()
        if (lower in EXCLUDED || lower.startsWith("dev")) return Hit.Forbidden
        val mapped = ALIASES[lower] ?: r
        val canonical = entries.firstOrNull { it.id == mapped }
            ?: entries.firstOrNull { it.id.equals(mapped, ignoreCase = true) }
            ?: return Hit.Unknown
        return Hit.Ok(canonical.id)
    }

    fun isNavigationRoute(route: String): Boolean =
        route == "home" || route.startsWith("tab:") || route.startsWith("cat:")
}

@Composable
fun AdbDebugContent(a: MainActivity) {
    val c = MiuixTheme.colorScheme
    HxPage {
        LiquidCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                BasicText(
                    text = "ADB调试",
                    style = TextStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface
                    )
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "通过 ADB 命令直接打开或切换本应用的页面；应用运行中会复用当前实例并立即切页。",
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = c.onSurfaceVariantSummary
                    )
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = "命令格式\n" +
                        "adb shell am start -n com.mimu.ui.pro/.MainActivity --es route <页面标识>\n\n" +
                        "示例（切换到系统增强标签）\n" +
                        AdbRoutes.command("tab:sys"),
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp,
                        color = c.primary
                    )
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = "点击下方任意页面可复制对应的完整 ADB 命令；开发者选项不支持通过 ADB 打开。",
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp,
                        color = c.onSurfaceVariantSummary
                    )
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        HxSectionTitle("可切换页面（${AdbRoutes.entries.size}）")
        LiquidCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                AdbRoutes.entries.forEachIndexed { i, entry ->
                    if (i > 0) HxDivider()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                val cmd = AdbRoutes.command(entry.id)
                                try {
                                    val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("ADB route", cmd))
                                    Toast.makeText(a, "已复制：${entry.id}", Toast.LENGTH_SHORT).show()
                                } catch (_: Throwable) {
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        BasicText(
                            text = entry.title,
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.onSurface
                            )
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = "${entry.id} · ${entry.group}",
                            style = TextStyle(
                                fontSize = 10.5.sp,
                                color = c.onSurfaceVariantSummary
                            )
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}
