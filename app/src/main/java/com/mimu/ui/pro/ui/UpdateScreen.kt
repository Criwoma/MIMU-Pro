package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.BuildConfig
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.ui.design.MxButton
import com.mimu.ui.pro.core.UpdateChecker
import com.mimu.ui.pro.core.UpdateDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * UpdateScreen —— 「应用更新」（2026-11-28 按需求重写）。
 *
 * ── 这次改了什么 ──
 *  ① 隐藏更新源：不再让使用者填 owner/repo，仓库固定为官方仓库。
 *     想换仓库的在开发者选项里改（普通使用者不需要看到这个词）。
 *  ② 检查完弹窗：以前是把结果铺成一个列表塞在页面里，得往下翻才看见；
 *     现在直接弹窗，一眼就知道「有没有新版本 / 有多大 / 更新了什么」。
 *  ③ 应用内下载：以前只能「用浏览器打开」，跳出去还得手动找包；
 *     现在点一下就下，带进度，下完直接拉起系统安装器。
 */
@Composable
fun UpdateScreen(a: MainActivity) {
    val c = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()

    // 仓库固定为官方仓库；开发者选项里可以改，优先读配置
    val repo = a.prefs().getString(UpdateChecker.KEY_REPO, "")
        .orEmpty()
        .ifBlank { "Criwoma/MIMU-Pro" }

    var checking by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<UpdateChecker.Release?>(null) }
    var newer by remember { mutableStateOf(false) }
    var showDialog by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }

    fun check() {
        if (checking) return
        checking = true
        msg = ""
        release = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                UpdateChecker.checkAll(
                    repo,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                    com.mimu.ui.pro.core.AutoUpdate.installedAtMs(a)
                )
            }
            checking = false
            r.onSuccess { res ->
                val rel = res.candidate ?: res.latest
                if (rel == null) {
                    msg = "云端还没有发行版"
                    return@onSuccess
                }
                release = rel
                // candidate 已综合全部发行版（含紧急更新的版本名、内部版本号与发布日期）
                newer = res.candidate != null
                com.mimu.ui.pro.core.UpdateMismatch.evaluate(rel)
                showDialog = true          // ★ 检查完直接弹窗
            }.onFailure { e ->
                msg = e.message ?: "检查失败"
            }
        }
    }

    fun startDownload(rel: UpdateChecker.Release) {
        if (rel.apkUrl.isBlank()) {
            msg = "这个发行版没有附带安装包"
            return
        }
        if (downloading) return
        downloading = true
        progress = 0
        val name = rel.apkName.ifBlank { "mimu-" + rel.tag + ".apk" }
        UpdateDownloader.download(
            ctx = a,
            url = rel.apkUrl,
            fileName = name,
            onProgress = { p -> progress = p },
            onDone = { file, err ->
                downloading = false
                if (file != null) {
                    // ★ 2026-11-28：改成 Root 静默安装（见 UpdateDownloader.install）。
                    //   ★ 必须切到 IO 线程：install 里要起一次 su 执行 pm install，
                    //     在主线程上会卡住界面（几百毫秒到几秒，看设备负载）。
                    msg = "下载完成，正在安装…"
                    scope.launch {
                        val e = withContext(Dispatchers.IO) { UpdateDownloader.install(a, file) }
                        msg = if (e == null) "安装完成" else "安装失败：" + e
                    }
                } else {
                    msg = "下载失败：" + (err ?: "未知原因")
                }
            }
        )
    }

    PageShell {
        // ★ 2026-11-28 需求：**进页面就自动检测**，
        //   检测到新版本直接浮出窗口（更新日志 + 下载按钮），不用先点一下"检查更新"。
        //   只跑一次（LaunchedEffect(Unit)），返回再进来不会反复打接口。
        LaunchedEffect(Unit) { check() }


        Spacer(Modifier.height(10.dp))
        MxButton(text = if (checking) "检查中…" else "检查更新", onClick = { check() },
            modifier = Modifier.fillMaxWidth())

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = msg,
                style = TextStyle(fontSize = 11.5.sp, color = c.primary)
            )
        }

        // ── 下载进度 ──
        if (downloading) {
            Spacer(Modifier.height(12.dp))
            LiquidCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    BasicText(
                        text = "正在下载… " + progress + "%",
                        style = TextStyle(fontSize = 13.sp, color = c.onSurface)
                    )
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.foundation.Canvas(
                        Modifier.fillMaxWidth().height(6.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        drawRoundRect(
                            color = androidx.compose.ui.graphics.Color(0xFF3A3F4B),
                            size = androidx.compose.ui.geometry.Size(w, h),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                        )
                        drawRoundRect(
                            color = androidx.compose.ui.graphics.Color(0xFF6EA8FF),
                            size = androidx.compose.ui.geometry.Size(w * (progress / 100f), h),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                        )
                    }
                }
            }
        }

        // ── 上次结果（弹窗关掉后还能回看）──
        release?.let { rel ->
            Spacer(Modifier.height(12.dp))
            SectionTitle(if (newer) "有新版本" else "云端版本")
            LiquidCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    BasicText(
                        text = buildString {
                            append(rel.tag.ifBlank { rel.name })
                            rel.versionCode?.let { append(" · versionCode ").append(it) }
                        },
                        style = TextStyle(fontSize = 15.sp, color = c.primary)
                    )
                    // ★ 2026-12-04：重要更新的红色徽标。
                    //   这个版本不装就用不了，必须在更新页一眼看出来 ——
                    //   否则用户会以为是普通可选更新，点"稍后"之后被锁在外面，很突兀。
                    if (rel.critical) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Color(0x1AFF453A))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            BasicText(
                                text = "重要更新 · 必须安装",
                                style = TextStyle(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFFF453A)
                                )
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        text = if (rel.apkName.isNotBlank())
                            "安装包 " + rel.apkName + " · " + (rel.apkSize / 1024 / 1024) + " MB"
                        else "这个发行版没有安装包附件",
                        // ★ 2026-12-18 修复配色错位：这里原先把 secondary 当文字色用，
                        //   而 secondary 是「开关关闭态的轨道底色」（浅灰蓝 #DCE2EA），
                        //   压在白色卡片上几乎看不见；次要说明文字应该取 onSurfaceVariantSummary。
                        style = TextStyle(fontSize = 11.5.sp, color = c.onSurfaceVariantSummary)
                    )
                    // ★ 2026-11-28 需求：**应用内能看更新日志**。
                    //   以前只有检查完那一下的弹窗里能看到，关掉就没了；
                    //   现在页面里常驻一张「更新日志」卡 —— 想回头看随时能翻，
                    //   不用再点一次检查、也不用跳浏览器去 GitHub。
                    Spacer(Modifier.height(12.dp))
                    BasicText(
                        text = "更新日志",
                        style = TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.onSurface
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        text = rel.notes.trim().ifBlank { "这个发行版没有填写说明。" },
                        style = TextStyle(
                            fontSize = 11.sp,
                            lineHeight = 17.sp,
                            color = c.onSurfaceVariantSummary
                        )
                    )
                }
            }

            // 页面上也给一个下载入口：弹窗关掉之后照样能直接下（应用内下载）
            if (newer && rel.apkUrl.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                MxButton(text = if (downloading) "下载中 " + progress + "%" else "下载并安装", onClick = { startDownload(rel) },
                    modifier = Modifier.fillMaxWidth())
            }
        }
    }

    // ── 检查结果弹窗 ──
    if (showDialog) {
        val rel = release
        OverlayDialog(
            show = true,
            onDismissRequest = { showDialog = false },
            title = if (newer) "发现新版本" else "已是最新"
        ) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
                BasicText(
                    text = if (rel != null) {
                        (rel.tag.ifBlank { rel.name }) +
                                (if (rel.apkSize > 0) "\n" + (rel.apkSize / 1024 / 1024) + " MB" else "")
                    } else "",
                    style = TextStyle(
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium
                    )
                )
                if (rel != null && rel.notes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        // ★ 2026-11-28 需求「能在应用内看到更新日志」：
                        //   弹窗里不再截断到 400 字 —— 发行说明本来就该完整看到，
                        //   截断反而会让人以为"后面还有但没写"。
                        text = rel.notes.trim(),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            lineHeight = 18.sp
                        )
                    )
                }
                Spacer(Modifier.height(16.dp))
                if (newer && rel != null && rel.apkUrl.isNotBlank()) {
                    // ★ 2026-11-29：下载进度**留在弹窗里**显示。
                    //   以前一点就关弹窗、进度只在页面上，使用者会以为"点了没反应"。
                    if (downloading) {
                        Spacer(Modifier.height(4.dp))
                        androidx.compose.foundation.Canvas(
                            Modifier.fillMaxWidth().height(6.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            drawRoundRect(
                                color = androidx.compose.ui.graphics.Color(0x333A3F4B),
                                size = androidx.compose.ui.geometry.Size(w, h),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                            )
                            drawRoundRect(
                                color = androidx.compose.ui.graphics.Color(0xFF6EA8FF),
                                size = androidx.compose.ui.geometry.Size(w * (progress / 100f), h),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    MxButton(text = when {
                                downloading -> "下载中 " + progress + "%"
                                progress >= 100 -> "安装中…"
                                else -> "下载并安装"
                            }, onClick = {
                            // 下载中不关弹窗：进度就显示在这上面
                            if (!downloading) startDownload(rel)
                        },
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                }
                MxButton(text = "关闭", onClick = { showDialog = false },
                    modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
