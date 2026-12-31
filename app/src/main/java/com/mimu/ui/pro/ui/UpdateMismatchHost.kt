package com.mimu.ui.pro.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.core.UpdateDownloader
import com.mimu.ui.pro.core.UpdateMismatch
import com.mimu.ui.pro.ui.design.MxButton
import com.mimu.ui.pro.ui.wear.AiCapsule
import com.mimu.ui.pro.ui.wear.WC
import com.mimu.ui.pro.ui.watch.mimuxColors
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * UpdateMismatchHost —— 「版本名不一致但云端内部版本号更高」更新确认弹窗（2026-12-31）。
 *
 * 三个风格各用各自风格的控件：
 *   · MIMUX：Miuix 官方 OverlayDialog + 官方 Button（MxButton 封装）
 *   · 手表版：Wear Compose Material3 官方 AlertDialog + Button
 *   · AI 风格：AI 自绘卡片 + AiCapsule
 * 初始只提供「否 / 是」；点「是」后开始下载并通过 Root 安装。
 */
@Composable
fun UpdateMismatchHost(ctx: Context, style: UiStyle) {
    val rel = UpdateMismatch.pending.value ?: return
    var busy by remember(rel) { mutableStateOf(false) }
    var progressText by remember(rel) { mutableStateOf("") }

    val onNo: () -> Unit = {
        if (!busy) UpdateMismatch.dismiss()
    }
    val onYes: () -> Unit = {
        if (!busy) {
            if (rel.apkUrl.isBlank()) {
                progressText = "该版本未提供安装包"
            } else {
                busy = true
                progressText = "正在下载 0%"
                val app = ctx.applicationContext
                UpdateDownloader.download(
                    ctx = app,
                    url = rel.apkUrl,
                    fileName = rel.apkName.ifBlank { "mimu-${rel.tag}.apk" },
                    onProgress = { p -> progressText = "正在下载 $p%" },
                    onDone = { file, err ->
                        if (file == null) {
                            busy = false
                            progressText = "下载失败：" + (err ?: "未知原因")
                        } else {
                            progressText = "下载完成，正在安装…"
                            Thread {
                                val e = UpdateDownloader.install(app, file)
                                Handler(Looper.getMainLooper()).post {
                                    if (e == null) {
                                        busy = false
                                        progressText = ""
                                        UpdateMismatch.dismiss()
                                    } else {
                                        busy = false
                                        progressText = "安装失败：$e"
                                    }
                                }
                            }.start()
                        }
                    }
                )
            }
        }
    }

    val message = UpdateMismatch.promptText(rel)
    when (style) {
        UiStyle.MIUIX -> MimuxMismatchDialog(message, progressText, busy, onNo, onYes)
        UiStyle.WATCH -> WearMismatchDialog(message, progressText, busy, onNo, onYes)
        UiStyle.AI -> AiMismatchDialog(message, progressText, busy, onNo, onYes)
    }
}

@Composable
private fun MimuxMismatchDialog(
    message: String,
    progressText: String,
    busy: Boolean,
    onNo: () -> Unit,
    onYes: () -> Unit
) {
    MiuixTheme(colors = mimuxColors()) {
        OverlayDialog(
            show = true,
            title = "发现更新",
            onDismissRequest = { if (!busy) onNo() }
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                BasicText(
                    text = message,
                    style = TextStyle(
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
                if (progressText.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        text = progressText,
                        style = TextStyle(fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MxButton(
                        text = "否",
                        modifier = Modifier.weight(1f).height(42.dp),
                        primary = false,
                        enabled = !busy,
                        onClick = onNo
                    )
                    MxButton(
                        text = "是",
                        modifier = Modifier.weight(1f).height(42.dp),
                        primary = true,
                        enabled = !busy,
                        onClick = onYes
                    )
                }
            }
        }
    }
}

@Composable
private fun WearMismatchDialog(
    message: String,
    progressText: String,
    busy: Boolean,
    onNo: () -> Unit,
    onYes: () -> Unit
) {
    androidx.wear.compose.material3.AlertDialog(
        visible = true,
        onDismissRequest = { if (!busy) onNo() },
        confirmButton = {
            androidx.wear.compose.material3.Button(
                onClick = onYes,
                enabled = !busy
            ) {
                androidx.wear.compose.material3.Text(
                    text = "是",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        },
        dismissButton = {
            androidx.wear.compose.material3.Button(
                onClick = onNo,
                enabled = !busy
            ) {
                androidx.wear.compose.material3.Text(
                    text = "否",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        },
        title = {
            androidx.wear.compose.material3.Text(
                text = "发现更新",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.wear.compose.material3.Text(
                    text = message,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center
                )
                if (progressText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    androidx.wear.compose.material3.Text(
                        text = progressText,
                        fontSize = 10.5.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    )
}

@Composable
private fun AiMismatchDialog(
    message: String,
    progressText: String,
    busy: Boolean,
    onNo: () -> Unit,
    onYes: () -> Unit
) {
    Dialog(onDismissRequest = { if (!busy) onNo() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(WC.card)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(
                text = "发现更新",
                style = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = WC.text,
                    textAlign = TextAlign.Center
                )
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = message,
                style = TextStyle(
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = WC.sub,
                    textAlign = TextAlign.Center
                )
            )
            if (progressText.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = progressText,
                    style = TextStyle(
                        fontSize = 10.5.sp,
                        color = WC.accent,
                        textAlign = TextAlign.Center
                    )
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiCapsule(
                    text = "否",
                    modifier = Modifier.weight(1f),
                    primary = false,
                    enabled = !busy,
                    onClick = onNo
                )
                AiCapsule(
                    text = "是",
                    modifier = Modifier.weight(1f),
                    primary = true,
                    enabled = !busy,
                    onClick = onYes
                )
            }
        }
    }
}
