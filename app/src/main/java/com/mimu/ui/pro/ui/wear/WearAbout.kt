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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.ui.AboutData
import com.mimu.ui.pro.ui.aboutCreditGroups
import com.mimu.ui.pro.ui.rememberRootState
import com.mimu.ui.pro.ui.rootText
import com.mimu.ui.pro.ui.watch.LocalWatchDark

/**
 * WearAbout —— 「关于」页的**手表适配版**（2026-11-28 按风格拆分）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么不再共用 MIMUX 的版式
 * ══════════════════════════════════════════════════════════════════════
 *  以前三套界面的关于页是同一份 MIMUX 版式、只换配色。用户 2026-11-28 要求
 *  「关于页面按不同的风格做不同的」—— 在手表版里打开一张 HyperOS 脸的卡片墙，
 *  确实一眼就出戏：圆角 18dp、行高 44dp、分组标题的排版全不是这套语言。
 *
 *  这一版按手表版的规矩重排：
 *    · 卡片 22dp 圆角、行内边距 14×9dp（和首页的 WNav 一致）；
 *    · 字号取 Wear typography（title3 / body1 / caption3），不手写 sp；
 *    · 版本号做成**居中的徽章条**，长按 0.6 秒进开发者选项
 *      （入口位置和三套界面完全一致，用户不用记"哪套界面从哪里进"）。
 *
 *  ★ 内容仍然来自 ui/AboutCommon.kt（AboutData）：三套界面说的是同一件事，
 *    只是画法不同。改版本、改作用域、改致谢统计，只改那一处。
 */
@Composable
fun WAboutContent(a: MainActivity, onDev: () -> Unit) {
    val rootOk = rememberRootState()

    WearPage(
        title = "关于",
        subtitle = AboutData.TAGLINE
    ) {
        // ── ① 头部：图标 + 名称 + 版本徽章（长按 → 开发者选项）──
        enter(0) { AboutHero(a, onDev) }

        // ── ② 构建信息 ──
        enter(1) {
            AboutSection("构建信息")
            AboutKvCard(AboutData.buildRows())
        }

        // ── ③ 运行状态 ──
        enter(2) {
            AboutSection("运行状态")
            AboutKvCard(
                listOf(
                    "界面风格" to a.uiStyleState.value.label,
                    "Root" to rootText(rootOk),
                    "作用域" to AboutData.SCOPE
                )
            )
        }
        item {
            Text(
                text = "没有 Root 时 App 可以正常浏览，但性能、灵动通知、" +
                        "无障碍守护会静默失败 —— 它们要写系统节点或注入系统进程。",
                style = MaterialTheme.typography.caption3,
                fontSize = 12.sp,
                color = AboutSub,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        // ── ④ 诊断：一个按钮，结果直接铺在下面 ──
        enter(3) {
            AboutSection("诊断")
            AboutDiag(a)
        }

        // ── ⑤ 致谢：分组标题 + 每条一行 ──
        item {
            AboutSection("开源致谢")
            Text(
                text = AboutData.creditsSummary(),
                style = MaterialTheme.typography.caption3,
                color = AboutSub,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }
        var idx = 4
        aboutCreditGroups.forEach { group ->
            item {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.caption2,
                    color = AboutSub,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp)
                )
            }
            group.items.forEachIndexed { i, credit ->
                enter(idx++) {
                    AboutCreditRow(i + 1, credit.name, credit.license, credit.detail)
                }
            }
        }

        item {
            Text(
                text = "感谢以上所有开源项目",
                style = MaterialTheme.typography.caption3,
                color = AboutSub,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 6.dp)
            )
        }
    }
}

// =====================================================================
//  配色（跟随 LocalWatchDark，和首页同一套规矩）
// =====================================================================

/** 卡片底：深色 #1B1F27 / 浅色纯白。 */
private val AboutCard: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFF1B1F27) else Color(0xFFFFFFFF)

private val AboutTitle: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFFF2F4F8) else Color(0xFF111114)

private val AboutSub: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xCC97A0B0) else Color(0xFF6B7280)

private val AboutAccent: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFF64A8FF) else Color(0xFF0A84FF)

// =====================================================================
//  组件
// =====================================================================

/**
 * 头部卡：渐变图标块 + 名称 + 设备 + 版本徽章。
 *
 * ★ 版本徽章整条可长按（0.6 秒）→ 开发者选项。
 *   这是全项目唯一的开发者入口，三套界面必须一模一样，
 *   所以这里和三套界面都用 `detectTapGestures(onLongPress)`，
 *   不用"连点 7 次"（手表屏小，连点很容易被识别成双击）。
 */
@Composable
private fun AboutHero(a: MainActivity, onDev: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(AboutCard)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(AboutAccent, AboutAccent.copy(alpha = 0.55f))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "M",
                    style = MaterialTheme.typography.title3,
                    color = Color.White
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "MIMU Pro",
                    style = MaterialTheme.typography.body1,
                    color = AboutTitle
                )
                Text(
                    text = AboutData.DEVICE,
                    style = MaterialTheme.typography.caption3,
                    // ★ 2026-11-28 用户反馈字体偏小：设备副标题 12sp
                    fontSize = 12.sp,
                    color = AboutSub
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        // 版本徽章（长按入口）
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AboutAccent.copy(alpha = 0.16f))
                .pointerInput(Unit) { detectTapGestures(onLongPress = { onDev() }) }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = AboutData.versionLine,
                style = MaterialTheme.typography.body1,
                fontSize = 17.sp,
                color = AboutAccent
            )
            Spacer(Modifier.width(8.dp))
            // ★ 2026-11-28 用户要求：**去掉这句提示**。
            //   长按仍然是进开发者选项的入口（功能没动），只是不再在界面上写出来。
            Text(
                text = "code ${AboutData.versionCode}",
                style = MaterialTheme.typography.caption3,
                fontSize = 12.sp,
                color = AboutSub
            )
        }
    }
}

/** 分组标题（小字 + 左侧内缩，跟内容对齐）。 */
@Composable
private fun AboutSection(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.caption2,
        fontSize = 12.5.sp,
        color = AboutSub,
        modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 3.dp)
    )
}

/** 键值卡片：一行一条，值右对齐。 */
@Composable
private fun AboutKvCard(rows: List<Pair<String, String>>) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(AboutCard)
    ) {
        rows.forEachIndexed { i, (k, v) ->
            if (i > 0) {
                // 1 物理像素的实线分隔（1dp 在 184dpi 上是 2px，会显脏）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp)
                        .height(0.5.dp)
                        .background(AboutSub.copy(alpha = 0.25f))
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = k,
                    style = MaterialTheme.typography.caption1,
                    // ★ 2026-11-28：键值行整体提一档（键 13.5 / 值 13）
                    fontSize = 13.5.sp,
                    color = AboutTitle
                )
                Text(
                    text = v,
                    style = MaterialTheme.typography.caption3,
                    fontSize = 13.sp,
                    color = AboutSub,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

/** 诊断：一个按钮 + 结果文本（结果自带滚动，不撑破卡片）。 */
@Composable
private fun AboutDiag(a: MainActivity) {
    var report by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(AboutCard)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        // ★ 2026-11-28：按钮换成 MD3 官方 Button（以前是手拼的 Box + 无涟漪点击）
        WM3Button(
            text = if (busy) "采集中…" else "采集状态",
            primary = true
        ) {
            if (!busy) {
                busy = true
                report = "采集中…"
                Root.exec(AboutData.diagCommand(), dedupKey = "wear:about-diag") { out ->
                    report = out.ifBlank { "(没有输出)" }
                    busy = false
                }
            }
        }
        if (report.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = report.take(1200),
                style = MaterialTheme.typography.caption3,
                color = AboutSub
            )
        }
    }
}

/** 致谢一条：序号 + 名称 + 许可证 + 说明。 */
@Composable
private fun AboutCreditRow(index: Int, name: String, license: String, detail: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(AboutCard)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(AboutAccent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "$index",
                style = MaterialTheme.typography.caption3,
                color = AboutAccent
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.caption1,
                fontSize = 13.sp,
                color = AboutTitle
            )
            val showLicense = license.isNotEmpty() && license != "模型服务" && license != "子代理"
            if (showLicense) {
                Text(
                    text = license,
                    style = MaterialTheme.typography.caption3,
                    fontSize = 11.5.sp,
                    color = AboutAccent
                )
            }
            if (detail.isNotEmpty()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.caption3,
                    fontSize = 11.5.sp,
                    color = AboutSub
                )
            }
        }
    }
}

/**
 * 无涟漪点击（Wear 的 Ripple 在深色卡上会闪一大片白光，这里用手写的按下反馈代替）。
 * 只做"能点"，按下态交给外层已有的 pressed 处理。
 */
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(Unit) {
            detectTapGestures(onTap = { onClick() })
        }
    )
