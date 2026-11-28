package com.mimu.ui.pro.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.BuildConfig
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Credits
import com.mimu.ui.pro.core.Root
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AboutContent —— 「关于」页（2026-11-22 UI 大重写）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  用户 2026-11-22 要求：关于页"一直做不好"，先去网上找优秀案例重写。
 * ══════════════════════════════════════════════════════════════════════
 *  参考的主流开源应用「关于页」结构（GitHub App / MIUI 设置 / Material 3 sample）：
 *
 *      ① 头部卡：图标 + 应用名 + 设备副标题 + 版本徽章（视觉锚点，不超过三行信息）
 *      ② 信息组：双列 KvRow 直排（包名 / SDK / 技术栈），官方 Card
 *      ③ 状态组：Root 实时检测（沿用旧版逻辑）
 *      ④ 致谢：官方 SmallTitle 分组 + Card 平铺 —— 不再折叠
 *
 *  与旧版的差异（为什么）：
 *    · 删手搓 FoldSection（自绘箭头 + AnimatedVisibility）→ 官方没有折叠组件，
 *      重写纪律是"官方组件全用"，所以直接平铺。信息本来就不过量，折叠是过度设计。
 *    · 删 StatTile 三格统计（"19 项功能 3 套界面"是自我陶醉，用户找的是版本号和致谢）
 *    · 删渐变描边英雄卡的外框 → 官方 Card + 顶部渐变只保留一点光感
 *    · 诊断工具保持内嵌（DiagContent），避免引入新的导航方式
 *
 *  **保留的交互**：长按版本条 0.6 秒 → 开发者选项（用户定的隐藏入口，绝不能丢）。
 *
 *  数据源不变：致谢读 core/Credits.kt（唯一数据源，已备份 CREDITS_BACKUP.txt）。
 *  本文件只做 UI，不动任何业务逻辑 —— 重写纪律。
 */
@Composable
fun AboutContent(a: MainActivity, onDev: () -> Unit = {}) {
    val c = MiuixTheme.colorScheme

    // ── ① 头部卡：图标块 + 名称 + 副标题 + 版本徽章 ──
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 字母块：主色渐变底 + 白字 M。代码画而不是图标资源，保持零 drawable 依赖
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(c.primary, c.primary.copy(alpha = 0.62f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "M",
                        style = TextStyle(
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    )
                }
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "MIMU Pro",
                        style = TextStyle(
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.onSurface
                        )
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "DW99 · 展锐 SL8541E · Android 8.1",
                        style = TextStyle(
                            fontSize = 10.5.sp,
                            color = c.onSurfaceVariantSummary
                        )
                    )
                    Text(
                        text = "普通应用 + LSPosed 模块，一个 APK 两种身份",
                        style = TextStyle(
                            fontSize = 10.5.sp,
                            color = c.onSurfaceVariantSummary
                        )
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // 版本徽章：主色浅底圆角条。整条可长按 → 开发者选项（0.6 秒）
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.primary.copy(alpha = 0.09f))
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { onDev() }) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        style = TextStyle(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.primary
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "code ${BuildConfig.VERSION_CODE}",
                        style = TextStyle(
                            fontSize = 10.sp,
                            color = c.onSurfaceVariantSummary
                        )
                    )
                }
            }
        }
    }

    // ── ② 构建信息：官方 Card + KvRow 直排 ──
    Spacer(Modifier.height(14.dp))
    SmallTitle(text = "构建信息")
    Spacer(Modifier.height(6.dp))
    Card(Modifier.fillMaxWidth()) {
        KvRow("包名", "com.mimu.ui.pro")
        HxDivider()
        KvRow("版本", "${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}")
        HxDivider()
        KvRow("SDK", "minSdk 25 / targetSdk 36")
        HxDivider()
        KvRow("UI", "Compose + miuix 官方组件")
        HxDivider()
        KvRow("Hook", "libxposed 101 + 兼容层")
    }

    // ── ③ 运行状态：Root 实时检测（沿用旧版异步逻辑）──
    Spacer(Modifier.height(14.dp))
    SmallTitle(text = "运行状态")
    Spacer(Modifier.height(6.dp))
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        rootOk = withContext(Dispatchers.IO) {
            runCatching { Root.available() }.getOrDefault(false)
        }
    }
    Card(Modifier.fillMaxWidth()) {
        KvRow("界面风格", a.uiStyleState.value.label)
        HxDivider()
        KvRow("Root", when (rootOk) {
            null -> "检测中…"
            true -> "已授权"
            false -> "未授权"
        })
        HxDivider()
        KvRow("注入作用域", "systemui / settings / phone / system")
    }
    Spacer(Modifier.height(6.dp))
    Text(
        text = "没有 Root 时 App 本体可以正常浏览，但性能选择、灵动通知、无障碍守护、" +
                "设置里的入口卡片会置灰或静默失败 —— 它们都要写系统节点或注入系统进程。",
        style = TextStyle(
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = c.onSurfaceVariantSummary
        )
    )

    // ── ④ 诊断工具：保持内嵌（DiagContent 原样）──
    Spacer(Modifier.height(14.dp))
    SmallTitle(text = "诊断工具")
    Spacer(Modifier.height(6.dp))
    DiagContent(a)

    // ── ⑤ 致谢：官方 SmallTitle 分组 + Card 平铺（不再折叠）──
    Spacer(Modifier.height(14.dp))
    SmallTitle(text = "开源致谢")
    Spacer(Modifier.height(6.dp))
    Text(
        text = "第三方开源组件与工具 ${Credits.openSourceCount} 项 · " +
                "设计参考 ${Credits.designCount} 项 · 开发期 AI 模型 ${Credits.aiModelCount} 项。\n" +
                "覆盖运行时依赖、Hook 框架，以及从源码到已签名 APK 的完整编译工具链。",
        style = TextStyle(
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = c.onSurfaceVariantSummary
        )
    )
    Credits.groups.forEach { group ->
        Spacer(Modifier.height(10.dp))
        SmallTitle(text = group.title)
        Spacer(Modifier.height(4.dp))
        Card(Modifier.fillMaxWidth()) {
            group.items.forEachIndexed { i, credit ->
                if (i > 0) HxDivider()
                CreditRow(
                    index = i + 1,
                    title = credit.name,
                    detail = credit.detail,
                    license = credit.license
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = group.note,
            style = TextStyle(
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = c.onSurfaceVariantSummary
            )
        )
    }

    Spacer(Modifier.height(16.dp))
    Text(
        text = "感谢以上所有开源项目",
        modifier = Modifier.fillMaxWidth(),
        style = TextStyle(
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            color = c.onSurfaceVariantSummary
        )
    )
    Spacer(Modifier.height(18.dp))
}

/**
 * 信息行：左标签、右值。
 * 官方没有对应的两列组件，保留旧实现 —— 注释里的教训也要留：
 * 上一版曾把「包名　　　com.mimu.ui.pro」用全角空格对齐塞进一段文本，
 * 换字宽就错位，所以必须是真正的两列布局。
 */
@Composable
private fun KvRow(label: String, value: String) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = TextStyle(fontSize = 13.sp, color = c.onSurface))
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontSize = 12.sp, color = c.onSurfaceVariantSummary),
            textAlign = TextAlign.End
        )
    }
}

/** 致谢条目：序号 + 名称 + 许可证 + 说明（保留旧版交互）。 */
@Composable
private fun CreditRow(index: Int, title: String, detail: String, license: String) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "$index", style = TextStyle(fontSize = 10.sp, color = c.primary))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            // ★ 2026-11-14 用户要求：协议名放名字下面一行，长名字不被胶囊挤省略
            Text(
                text = title,
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.onSurface
                )
            )
            val showLicense = license.isNotEmpty() && license != "模型服务" && license != "子代理"
            if (showLicense) {
                Spacer(Modifier.height(3.dp))
                Text(text = "许可证：$license", style = TextStyle(fontSize = 10.sp, color = c.primary))
            }
            if (detail.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = detail,
                    style = TextStyle(
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = c.onSurfaceVariantSummary
                    )
                )
            }
        }
    }
}
