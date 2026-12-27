package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import com.mimu.ui.pro.ui.design.HxSectionTitle
import com.mimu.ui.pro.ui.design.MxButton
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.core.Root

/**
 * RootConsoleScreen —— Root 控制台（2026-11-29）。
 *
 * ★ 为什么要有这一页：
 *   之前所有 root 能力都是"写死在功能里"的（写属性、调 sysfs）。
 *   一旦 su 没授权，界面只会"点了没反应"——没有地方能看看到底怎么了，
 *   也没法执行任意命令排查。这一页把 su 变成可见、可测、可用的东西。
 *
 * ★ 关于"什么命令都能执行"：
 *   这里就是原样把输入交给 `su -c`，不做白名单。
 *   App 本身不是提权工具，它只是把 su 的输出原样显示出来；
 *   能做什么取决于 su 本身，和这里无关。
 */
@Composable
fun RootConsoleScreen(a: Context) {
    val ctx = a
    val c = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    // ★ 2026-12-18 恢复官方控件：命令输入从 BasicTextField 换回 miuix 官方 TextField，
    //   状态用 TextFieldState 管理（等宽字体只是它的 textStyle，不影响官方外壳）。
    val cmdState = rememberTextFieldState("id")
    var out by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var rooted by remember { mutableStateOf<Boolean?>(null) }
    var rootInfo by remember { mutableStateOf("") }

    fun run(text: String) {
        if (busy) return
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                // 一次执行就把结果带回来：命令本身 + 退出状态（su 失败通常是权限）
                val o = Root.execAndWait(text)
                o.ifBlank { "(无输出)" }
            }
            out = r
            val probe = withContext(Dispatchers.IO) { Root.probe() }
            rooted = probe.ok
            rootInfo = buildString {
                if (probe.suPath.isNotBlank()) append("su: ").append(probe.suPath).append(" · ")
                append(probe.reason)
            }
            busy = false
        }
    }

    // 进页面先探一次 root 状态，省得用户点半天才发现没授权
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val probe = withContext(Dispatchers.IO) { Root.probe() }
        rooted = probe.ok
        rootInfo = buildString {
            if (probe.suPath.isNotBlank()) append("su: ").append(probe.suPath).append(" · ")
            append(probe.reason)
        }
    }

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxWidth()) {
            item { HxSectionTitle("状态") }
            item {
                LiquidCard(Modifier.fillMaxWidth()) {
                    Text(
                        text = when (rooted) {
                            true -> "Root 已授权"
                            false -> "Root 未授权：下面的命令会失败，点「申请授权」触发系统弹窗"
                            null -> "检测中…"
                        },
                        modifier = Modifier.padding(16.dp),
                        style = TextStyle(fontSize = 12.sp, color = c.onSurface)
                    )
                    if (rootInfo.isNotBlank()) {
                        Text(
                            text = rootInfo,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            style = TextStyle(fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                        )
                    }
                    if (rooted == false) {
                        HxDivider()
                        // ★ 2026-12-18 恢复官方控件：原来是手写可点 Text，改为官方 BasicComponent 行。
                        BasicComponent(
                            title = "申请授权",
                            summary = "会弹出 Root 管理器的授权确认",
                            onClick = {
                                // 在**前台**发起 su，系统弹窗才会显示
                                run("id")
                            }
                        )
                    }
                }
            }

            item { HxSectionTitle("命令") }
            item {
                LiquidCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        // ★ 2026-12-18 恢复官方控件：官方 TextField（等宽字走 textStyle）+ MxButton。
                        TextField(
                            state = cmdState,
                            modifier = Modifier.fillMaxWidth(),
                            label = "命令",
                            textStyle = TextStyle(
                                fontSize = 13.sp,
                                color = c.onSurface,
                                fontFamily = FontFamily.Monospace
                            )
                        )
                        Row(Modifier.padding(top = 8.dp)) {
                            MxButton(
                                text = if (busy) "执行中…" else "执行",
                                enabled = !busy,
                                onClick = { run(cmdState.text.toString()) }
                            )
                        }
                    }
                }
            }

            item { HxSectionTitle("常用") }
            item {
                LiquidCard(Modifier.fillMaxWidth()) {
                    listOf(
                        "id" to "查看当前 Root 授权身份",
                        "getprop persist.mimupro.sc.count" to "设置捷径：当前条目数",
                        "setprop persist.mimupro.sc.count 3" to "设置捷径：写入条目数（需 Root）",
                        "settings get secure enabled_accessibility_services" to "查看已启用的无障碍服务"
                    ).forEachIndexed { i, (command, tip) ->
                        if (i > 0) HxDivider()
                        // ★ 2026-12-18 恢复官方控件：原来手写可点 Column，改为官方 BasicComponent 列表行。
                        BasicComponent(
                            title = command,
                            summary = tip,
                            onClick = {
                                // 用官方 TextFieldState 回填命令再执行
                                cmdState.setTextAndPlaceCursorAtEnd(command)
                                run(command)
                            }
                        )
                    }
                }
            }

            item { HxSectionTitle("输出") }
            item {
                LiquidCard(Modifier.fillMaxWidth()) {
                    Text(
                        text = out.ifBlank { "还没有执行任何命令" },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 80.dp, max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = if (rooted == false) Color(0xFFD9342B) else c.onSurface,
                            fontFamily = FontFamily.Monospace
                        )
                    )
                }
            }
        }
    }
}
