package com.mimu.ui.pro.ui.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.ui.AboutData
import com.mimu.ui.pro.ui.aboutCreditGroups
import com.mimu.ui.pro.ui.rememberRootState
import com.mimu.ui.pro.ui.rootText

/**
 * AiAbout —— 「关于」页的**AI 自绘版**（2026-11-28 按风格拆分）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这一版为什么长这样
 * ══════════════════════════════════════════════════════════════════════
 *  AI 版整套界面的语言是：深色底 + 20dp 圆角卡片 + 彩色图标块 + 紫色强调。
 *  关于页以前直接套 MIMUX 的白卡片版式，切过来就像"进了另一个 App"。
 *
 *  这一版按 AI 版的语言重画：
 *    · 头部是**渐变光晕 + 大号 M**（不是方图标块），版本号是彩色胶囊；
 *    · 信息用「键在左、值在右」的紧凑行，行与行之间一条 1px 分隔；
 *    · 致谢每一条一枚**独立卡片**（不是一张大卡里塞十几行），
 *      因为这块屏上滚动时"一条一卡"的边界更清楚；
 *    · 配色全部取自 WC（跟随 AI 版的浅色开关，见 WearUi.kt 的 AiTheme）。
 *
 *  ★ 内容仍来自 ui/AboutCommon.kt，与另外两套完全一致。
 */
@Composable
fun AAboutContent(a: MainActivity, onDev: () -> Unit) {
    val rootOk = rememberRootState()

    WPage(title = "关于") {
        // ── 头部 ──
        AAiHero(a, onDev)
        Spacer(Modifier.height(12.dp))

        // ── 构建信息 ──
        AASection("构建信息")
        WCard {
            AboutData.buildRows().forEachIndexed { i, (k, v) ->
                if (i > 0) WDivider()
                AAiKv(k, v)
            }
        }

        // ── 运行状态 ──
        AASection("运行状态")
        WCard {
            AAiKv("界面风格", a.uiStyleState.value.label)
            WDivider()
            AAiKv("Root", rootText(rootOk))
            WDivider()
            AAiKv("作用域", AboutData.SCOPE)
        }
        WHint("本应用需要 Root 权限才能使用：启动时会自动检测，未获取或未授权时会弹窗拦截，请先在 Root 管理器中为 MIMU Pro 授权。")

        // ── 诊断 ──
        AASection("诊断")
        AAiDiag(a)

        // ── 致谢 ──
        AASection("开源致谢")
        WHint(AboutData.creditsSummary())
        aboutCreditGroups.forEach { group ->
            BasicText(
                text = group.title,
                style = TextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = WC.sub
                ),
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp)
            )
            group.items.forEachIndexed { i, credit ->
                AAiCredit(i + 1, credit.name, credit.license, credit.detail)
                Spacer(Modifier.height(6.dp))
            }
        }

        BasicText(
            text = "感谢以上所有开源项目",
            // ★ textAlign 必须写在 style 里：BasicText 没有这个参数，
            //   写成参数会编译不过（这一处踩过一次）
            style = TextStyle(
                fontSize = 11.sp,
                color = WC.sub,
                textAlign = TextAlign.Center
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 10.dp)
        )

        // ★ 2026-12-06：页脚注明设计出处（10sp · 次要色，见 AiButtons.AiIosNote）。
        //   这一版借的是 iOS 的**原则** —— 克制的圆角、克制的动效、清晰的层级，
        //   不是像素级复刻；写明一句，避免被当成"照着 iOS 抄外观"。
        AiIosNote()
    }
}

// =====================================================================
//  组件（沿用 AI 版的语言：20dp 圆角 / 12dp 内边距 / 紫色强调）
// =====================================================================

/** 头部：渐变光晕 + 大 M + 名称 + 设备 + 版本胶囊（长按进开发者选项）。 */
@Composable
private fun AAiHero(a: MainActivity, onDev: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(WC.card)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 大号 M：圆形渐变底，比"MIMU 字母块"更接近 AI 版的气质
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(WC.purple, WC.pink, WC.accent)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = "M",
                    style = TextStyle(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = "MIMU Pro",
                    style = TextStyle(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = WC.text
                    )
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = AboutData.DEVICE,
                    style = TextStyle(fontSize = 12.sp, color = WC.sub)
                )
                BasicText(
                    text = AboutData.TAGLINE,
                    style = TextStyle(fontSize = 12.sp, color = WC.sub)
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(WC.purple.copy(alpha = 0.18f))
                .pointerInput(Unit) { detectTapGestures(onLongPress = { onDev() }) }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BasicText(
                text = AboutData.versionLine,
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = WC.purple
                )
            )
            // ★ 2026-11-28 需求：去掉"长按进开发者选项"这句提示。
            //   长按入口保留（仍在版本条上），只是不再写在界面上。
            BasicText(
                text = "code ${AboutData.versionCode}",
                style = TextStyle(fontSize = 11.5.sp, color = WC.sub)
            )
        }
    }
}

/** 分组标题：小字、带一点左内缩和上方间距。 */
@Composable
private fun AASection(text: String) {
    BasicText(
        text = text,
        style = TextStyle(
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = WC.sub
        ),
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 5.dp)
    )
}

/** 键值行（卡片内）。 */
@Composable
private fun AAiKv(k: String, v: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BasicText(text = k, style = TextStyle(fontSize = 14.sp, color = WC.text))
        BasicText(
            text = v,
            style = TextStyle(fontSize = 12.sp, color = WC.sub),
            // 值右对齐：长值（作用域那行）会换行，靠右对齐才不会和键挤在一起
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 2
        )
    }
}

/** 诊断：一枚主按钮 + 结果文本。 */
@Composable
private fun AAiDiag(a: MainActivity) {
    var report by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    WCard {
        Column(Modifier.padding(12.dp)) {
            // ★ 2026-12-06：AI 版的按钮统一换成 AiCapsule（34dp 胶囊，见 AiButtons.kt）。
            //   采集过程中直接禁用，比"文字变成采集中…还能再点"更清楚。
            AiCapsule(
                text = if (busy) "采集中…" else "采集状态",
                primary = true,
                enabled = !busy
            ) {
                if (!busy) {
                    busy = true
                    report = "采集中…"
                    Root.exec(AboutData.diagCommand(), dedupKey = "ai:about-diag") { out ->
                        report = out.ifBlank { "(没有输出)" }
                        busy = false
                    }
                }
            }
            if (report.isNotEmpty() && report != "采集中…") {
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = report.take(1200),
                    style = TextStyle(fontSize = 11.5.sp, color = WC.sub)
                )
            }
        }
    }
}

/** 致谢一条：独立小卡（序号方块 + 名称 + 许可证 + 说明）。 */
@Composable
private fun AAiCredit(index: Int, name: String, license: String, detail: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(WC.card)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(WC.purple.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            BasicText(
                text = "$index",
                style = TextStyle(fontSize = 11.sp, color = WC.purple)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = name,
                style = TextStyle(fontSize = 13.5.sp, color = WC.text)
            )
            val showLicense = license.isNotEmpty() && license != "模型服务" && license != "子代理"
            if (showLicense) {
                BasicText(
                    text = license,
                    style = TextStyle(fontSize = 11.sp, color = WC.purple)
                )
            }
            if (detail.isNotEmpty()) {
                BasicText(
                    text = detail,
                    style = TextStyle(fontSize = 11.5.sp, color = WC.sub)
                )
            }
        }
    }
}
