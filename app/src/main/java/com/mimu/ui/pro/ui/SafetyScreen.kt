package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.SystemUiGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * SafetyScreen —— 设置里的「安全性」页面（SystemUI 异常监控与三级保底）。
 *
 * 展示内容：
 *  · 监控总开关（默认开启，持久化到 guard_on）；
 *  · 当前保底级别 / 最近正常时间 / 连续异常次数 / 已被取消的修改；
 *  · 「立即检测」手动跑一轮状态机；保底触发后提供「一键恢复」逐项还原。
 *
 * 页面本身不做 Hook / Root 动作，全部委托 [SystemUiGuard]；
 * 正在运行的 SystemUI 要到下次启动才重新挂上 Hook，恢复后页面会注明这一点。
 */
@Composable
fun SafetyScreen(a: Context) {
    val theme = remember { ThemeCenter.current(a) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(SystemUiGuard.state(a)) }

    fun refresh() {
        state = SystemUiGuard.state(a)
    }

    // ★ 根层不画不透明背景：保持与 AppRoot 顶部玻璃背景一致，避免上蓝下白割裂。
    Box(
        Modifier
            .fillMaxSize()
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(12.dp))

            BasicText(
                text = "持续监控系统界面的启动状态与崩溃情况；若长时间未能启动或反复崩溃，" +
                    "会逐级关闭本软件的修改，避免界面一直无法恢复。",
                style = TextStyle(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = theme.onSurface.copy(alpha = 0.8f)
                )
            )

            Spacer(Modifier.height(12.dp))

            // ── 监控总开关 ──
            SafetyToggle(
                title = "异常监控",
                summary = if (state.on) {
                    "已开启 · 定时检测系统界面状态，异常时逐级保底"
                } else {
                    "已关闭 · 不再自动检测与保底（已触发的保底保持原样）"
                },
                checked = state.on,
                theme = theme
            ) { next ->
                a.getSharedPreferences("mimu_settings", 0)
                    .edit().putBoolean("guard_on", next).apply()
                if (next) {
                    SystemUiGuard.ensureScheduled(a)
                    scope.launch(Dispatchers.IO) {
                        SystemUiGuard.check(a)
                        refresh()
                    }
                } else {
                    refresh()
                }
            }

            Spacer(Modifier.height(12.dp))

            // ── 当前保底状态 ──
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(theme.surface)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Column {
                    BasicText(
                        text = "当前状态",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = theme.onSurface
                        )
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        text = levelLabel(state.level),
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = if (state.level == 0) theme.onSurface.copy(alpha = 0.7f)
                            else theme.primary
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        text = "最近正常：${SystemUiGuard.formatTime(state.lastOk)}" +
                            "　连续异常：${state.crash} 次",
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            color = theme.onSurface.copy(alpha = 0.6f)
                        )
                    )

                    if (state.actions.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        BasicText(
                            text = "已取消的修改：",
                            style = TextStyle(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = theme.onSurface.copy(alpha = 0.75f)
                            )
                        )
                        state.actions.forEach { action ->
                            BasicText(
                                text = "· $action",
                                style = TextStyle(
                                    fontSize = 11.5.sp,
                                    lineHeight = 17.sp,
                                    color = theme.onSurface.copy(alpha = 0.62f)
                                )
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ── 立即检测 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(theme.primary.copy(alpha = 0.12f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        scope.launch(Dispatchers.IO) {
                            SystemUiGuard.check(a)
                            refresh()
                        }
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = "立即检测",
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.primary
                    )
                )
            }

            // ── 一键恢复（仅有保底触发时出现）──
            if (state.level > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(theme.primary)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            scope.launch(Dispatchers.IO) {
                                SystemUiGuard.restore(a)
                                refresh()
                            }
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(
                        text = "一键恢复被停用的功能",
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        )
                    )
                }
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = "恢复后，相关功能会在系统界面或对应进程下次启动时重新生效。",
                    style = TextStyle(
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = theme.onSurface.copy(alpha = 0.6f)
                    )
                )
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

/**
 * GuardRestoreDialog —— 启动时若保底已触发（level > 0）弹出的告知窗。
 *
 * 列出本次被取消的修改；「一键恢复」逐项还原（见 SystemUiGuard.restore），
 * 「暂不恢复」关闭弹窗、保留当前保底状态。恢复后相关功能要到系统界面 / 对应进程
 * 下次启动才重新挂上 Hook，弹窗内注明这一点。
 */
@Composable
fun GuardRestoreDialog(
    actions: List<String>,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val theme = remember { ThemeCenter.current(ctx) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(theme.surface)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(theme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = "!",
                    style = TextStyle(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.primary
                    )
                )
            }
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = "系统界面异常，已自动保底",
                style = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.onSurface
                )
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = "检测到系统界面长时间未启动或反复崩溃，为避免界面一直无法恢复，" +
                    "已取消以下修改：",
                style = TextStyle(
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = theme.onSurface.copy(alpha = 0.72f)
                )
            )
            Spacer(Modifier.height(6.dp))
            actions.forEach { action ->
                BasicText(
                    text = "· $action",
                    style = TextStyle(
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = theme.onSurface.copy(alpha = 0.78f)
                    )
                )
            }
            Spacer(Modifier.height(10.dp))
            BasicText(
                text = "恢复后，相关功能会在系统界面或对应进程下次启动时重新生效。",
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = theme.onSurface.copy(alpha = 0.6f)
                )
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .weight(0.8f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(theme.onSurface.copy(alpha = 0.08f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "暂不恢复",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = theme.onSurface.copy(alpha = 0.78f)
                        ),
                        maxLines = 1
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(theme.primary)
                        .clickable(onClick = onRestore),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "一键恢复",
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** 保底级别 → 展示文案。 */
private fun levelLabel(level: Int): String = when (level) {
    1 -> "第一级 · 已关闭液态玻璃"
    2 -> "第二级 · 已停用系统界面 Hook"
    3 -> "第三级 · 已停用全部 Hook 与 Root 提权"
    else -> "正常运行"
}

/** 一枚带开关的安全项（样式与实验性页面一致，跟随主题）。 */
@Composable
private fun SafetyToggle(
    title: String,
    summary: String,
    checked: Boolean,
    theme: ThemeCenter.Theme,
    onToggle: (Boolean) -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(theme.surface)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onToggle(!checked) }
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = title,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = summary,
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = theme.onSurface.copy(alpha = 0.62f)
                    )
                )
            }
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier
                    .width(42.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (checked) theme.primary else theme.onSurface.copy(alpha = 0.18f)
                    )
                    .padding(3.dp),
                horizontalArrangement = if (checked) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(theme.surface)
                )
            }
        }
    }
}
