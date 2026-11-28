package com.mimu.ui.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.IosMotionModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card

/**
 * IosMotionContent —— 「MIMU iOS 动效」模块的**安装 / 卸载**界面。
 *
 * ★ 为什么是 App 内安装而不是让用户自己刷 zip：
 *   用户装的是 MIMU Pro 这个 App，不是刷机玩家。模块本体（一个签好名的 RRO APK
 *   + module.prop + service.sh）已经打进 App 的 assets，App 用 root 写进
 *   /data/adb/modules/ 就行 —— 和「快充加速」是同一种体验。
 *   （代价是必须重启：静态 overlay 是开机时 OverlayManagerService 扫描启用的。）
 *
 * ★ 这一份内容三套风格共用（MIMUX / 手表版 / AI 版），只有配色不同 ——
 *   和关于页用同一套做法，避免三个地方各写一遍慢慢走样。
 */
@Composable
fun IosMotionContent(a: MainActivity) {
    var installed by remember { mutableStateOf(IosMotionModule.isInstalled()) }
    var overlayOn by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    // overlay 是否真的被系统启用：这是最终判据（文件在 ≠ 生效）
    LaunchedEffect(Unit) {
        while (true) {
            overlayOn = withContext(Dispatchers.IO) { IosMotionModule.isOverlayEnabled() }
            installed = IosMotionModule.isInstalled()
            delay(3000)
        }
    }

    fun doInstall() {
        if (busy) return
        busy = true
        msg = "正在写入模块…"
        IosMotionModule.install(a) { ok, text ->
            busy = false
            msg = text
            installed = IosMotionModule.isInstalled()
        }
    }

    fun doUninstall() {
        if (busy) return
        busy = true
        msg = "正在移除模块…"
        IosMotionModule.uninstall { ok, text ->
            busy = false
            msg = text
            installed = IosMotionModule.isInstalled()
            overlayOn = false
        }
    }

    SectionTitle("状态")
    Card(Modifier.fillMaxWidth()) {
        BasicComponent(
            title = "iOS 动效",
            summary = when {
                !installed -> "未安装"
                busy -> "处理中…"
                overlayOn -> "已安装 · 系统已启用"
                else -> "已安装 · 需要重启"
            }
        )
        HxDivider()
        BasicComponent(
            title = "系统 Overlay",
            summary = if (overlayOn) "com.mimu.iosmotion 已注册并启用" else "未在 overlay 列表中出现"
        )
    }

    SectionTitle("操作")
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { doInstall() },
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
            ) {
                BasicText(if (installed) "重新安装" else "安装模块")
            }
            if (installed) {
                Button(
                    onClick = { doUninstall() },
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    BasicText("卸载")
                }
            }
        }
        if (msg.isNotBlank()) {
            HxDivider()
            BasicComponent(title = "结果", summary = msg)
        }
    }

    SectionTitle("说明")
    InfoCard(
        "这个模块用 **RRO（运行时资源覆盖）** 换掉系统的窗口转场动画，" +
                "不改 system 分区任何文件，卸载即完全恢复。\n\n" +
                "· 覆盖 25 个转场动画：Activity / Task / 对话框 / Toast / 壁纸 / 锁屏 / 最近任务\n" +
                "· 覆盖 12 个**全局贝塞尔插值器**：系统所有动画的曲线一起变 iOS 手感\n" +
                "· 装完需要**重启**才生效（静态 overlay 开机时被系统扫描启用）\n\n" +
                "如果装了之后 overlay 列表里还是没出现，多半是签名或分区路径的问题，" +
                "这个模块在开发阶段已经踩过并修好了。"
    )
}


/**
 * IosMotionScreen —— MIMUX 版外壳（内容本身由 [IosMotionContent] 提供，
 * 手表版 / AI 版复用同一份内容，只换配色）。
 */
@Composable
fun IosMotionScreen(a: MainActivity) {
    PageShell { IosMotionContent(a) }
}
