package com.mimu.ui.pro.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.core.UpdateChecker

/**
 * CriticalUpdateGate —— 强制更新锁（2026-12-04）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么是一整块遮罩、而不是一个"可以点掉的对话框"
 * ══════════════════════════════════════════════════════════════════════
 *  使用者要的是"重要更新必须装，不装就用不了"。所以这里：
 *    · 没有关闭按钮、没有"稍后"、也没有能被点掉的空白；
 *    · 全屏不透明压在内容之上，底下任何入口都点不到；
 *    · 唯一的出口是「下载并安装」——装完之后 BuildConfig 版本号变了，
 *      CriticalUpdate.blocked() 返回 false，这层自动消失。
 *
 *  视觉上只用红色做强调（这是唯一一个"不给你选择"的界面），
 *  版式保持克制：徽标 + 标题 + 版本卡 + 一个按钮。
 *  这种页面上任何"设计感"都会被读成幸灾乐祸，所以不做装饰性动效。
 */
@Composable
fun CriticalUpdateGate(
    release: UpdateChecker.Release,
    downloading: Boolean,
    progress: Int,
    message: String,
    onInstall: () -> Unit
) {
    val red = Color(0xFFFF453A)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF121317))
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(red.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                BasicText(
                    text = "重要更新",
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = red
                    )
                )
            }

            Spacer(Modifier.height(14.dp))
            BasicText(
                text = "需要先安装新版",
                style = TextStyle(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = "本版本包含必须落地的修复，旧版本将无法继续使用。安装后应用会自动恢复。",
                style = TextStyle(
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = Color(0xFF9A9AA0)
                )
            )

            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1C1D22))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        text = "新版本 " + release.tag.ifBlank { release.name },
                        style = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        )
                    )
                    val size = release.apkSize / 1024 / 1024
                    BasicText(
                        text = if (release.apkName.isNotBlank())
                            release.apkName + " · " + size + " MB"
                        else "该发行版未附带安装包",
                        style = TextStyle(fontSize = 11.sp, color = Color(0xFF7C7C82))
                    )
                    BasicText(
                        text = release.notes.trim().ifBlank { "未填写更新说明" },
                        style = TextStyle(
                            fontSize = 11.sp,
                            lineHeight = 17.sp,
                            color = Color(0xFFB0B0B6)
                        )
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            if (downloading) {
                BasicText(
                    text = "正在下载 " + progress + "%",
                    style = TextStyle(fontSize = 12.sp, color = Color(0xFF9A9AA0))
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF2A2B31))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress / 100f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(red)
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(red)
                        .clickable { onInstall() }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = "下载并安装",
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    )
                }
            }

            if (message.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                BasicText(
                    text = message,
                    style = TextStyle(fontSize = 11.sp, color = Color(0xFF8A8A90))
                )
            }
        }
    }
}

/**
 * 强制更新的宿主：接住下载与安装，把状态喂给 [CriticalUpdateGate]。
 *
 * 单独拆出来是因为 [CriticalUpdateGate] 只该负责"长什么样"，
 * 下载/安装这些副作用放这里，主界面调用时不必再写一遍线程和状态。
 */
@Composable
fun CriticalLockHost(a: android.content.Context, release: UpdateChecker.Release) {
    var downloading by remember {
        mutableStateOf(false)
    }
    var progress by remember {
        mutableIntStateOf(0)
    }
    var message by remember {
        mutableStateOf("")
    }

    CriticalUpdateGate(
        release = release,
        downloading = downloading,
        progress = progress,
        message = message,
        onInstall = {
            if (release.apkUrl.isBlank()) {
                message = "这个发行版没有附带安装包，请联系维护者"
            } else if (!downloading) {
                downloading = true
                progress = 0
                message = ""
                com.mimu.ui.pro.core.UpdateDownloader.download(
                    ctx = a,
                    url = release.apkUrl,
                    fileName = release.apkName.ifBlank { "mimu-" + release.tag + ".apk" },
                    onProgress = { p -> progress = p },
                    onDone = { file, err ->
                        downloading = false
                        if (file != null) {
                            message = "下载完成，正在安装…"
                            // install 会起一次 su + pm install，必须离开主线程
                            Thread {
                                val e = com.mimu.ui.pro.core.UpdateDownloader.install(a, file)
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    message = if (e == null) {
                                        "安装完成，请重新打开应用"
                                    } else {
                                        "安装失败：" + e
                                    }
                                }
                            }.start()
                        } else {
                            message = "下载失败：" + (err ?: "未知原因")
                        }
                    }
                )
            }
        }
    )
}
