package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import com.mimu.ui.pro.ui.design.HxSectionTitle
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import com.mimu.ui.pro.core.Links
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
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * AboutContent —— 「关于」页（2026-11-22 UI 大重写）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  使用者 2026-11-22 要求：关于页"一直做不好"，先去网上找优秀案例重写。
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
 *    · 删 StatTile 三格统计（"19 项功能 3 套界面"是自我陶醉，使用者找的是版本号和致谢）
 *    · 删渐变描边英雄卡的外框 → 官方 Card + 顶部渐变只保留一点光感
 *    · 诊断工具保持内嵌（DiagContent），避免引入新的导航方式
 *
 *  **保留的交互**：长按版本条 0.6 秒 → 开发者选项（使用者定的隐藏入口，绝不能丢）。
 *
 *  数据源不变：致谢读 core/Credits.kt（唯一数据源，已备份 CREDITS_BACKUP.txt）。
 *  本文件只做 UI，不动任何业务逻辑 —— 重写纪律。
 */
@Composable
fun AboutContent(a: MainActivity, onDev: () -> Unit = {}) {
    val c = MiuixTheme.colorScheme

    // ── ① 头部卡：图标块 + 名称 + 副标题 + 版本徽章 ──
    LiquidCard(Modifier.fillMaxWidth()) {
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
                        // ★ 2026-11-28：品牌按系统属性（M53 / sc8541e）写，
                        //   旧文案里的 "DW99 · SL8541E" 是早期误记的机型名。
                        text = AboutData.DEVICE,
                        style = TextStyle(
                            fontSize = 10.5.sp,
                            color = c.onSurfaceVariantSummary
                        )
                    )
                    Text(
                        // ★ 不写框架名（铁律 5）：说"系统模块"就够了
                        text = AboutData.TAGLINE,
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
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { com.mimu.ui.pro.core.UpdateQuickCheck.start(a) },
                            onLongPress = { onDev() }
                        )
                    }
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
                        text = "构建 ${BuildConfig.VERSION_CODE}",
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
    HxSectionTitle("版本信息")
    Spacer(Modifier.height(6.dp))
    LiquidCard(Modifier.fillMaxWidth()) {
        // ★ 2026-11-28：行内容统一来自 AboutData.buildRows() ——
        //   以前这里写着「UI：系统原生组件」「Hook：libxposed 101 + 兼容层」，
        //   后半句是框架名（铁律 5 明令不许出现在界面），对使用者也毫无意义。
        //   现在三套关于页说的是同一组事实。
        AboutData.buildRows().forEachIndexed { i, (k, v) ->
            if (i > 0) HxDivider()
            KvRow(k, v)
        }
    }

    // ── ③ 运行状态：Root 实时检测（沿用旧版异步逻辑）──
    Spacer(Modifier.height(14.dp))
    HxSectionTitle("运行状态")
    Spacer(Modifier.height(6.dp))
    // ★ 2026-11-28：Root 状态的读法收到 ui/AboutCommon.kt（rememberRootState / rootText），
    //   三套关于页共用，措辞也统一 —— 以前各写一份，"未授权 / 未检测"混着用。
    val rootOk = rememberRootState()
    LiquidCard(Modifier.fillMaxWidth()) {
        KvRow("界面风格", a.uiStyleState.value.label)
        HxDivider()
        KvRow("Root", rootText(rootOk))
    }
    // ── ③' 链接：个人主页、项目地址 ──
    Spacer(Modifier.height(14.dp))
    HxSectionTitle("链接")
    Spacer(Modifier.height(6.dp))
    LiquidCard(Modifier.fillMaxWidth()) {
        LinkRow("我的 GitHub", "github.com/Criwoma", "https://github.com/Criwoma")
        HxDivider()
        LinkRow("应用官网", "criwoma.github.io/MIMU-Pro", "https://criwoma.github.io/MIMU-Pro/")
        LinkRow("项目地址", "MIMU-Pro", "https://github.com/Criwoma/MIMU-Pro")
    }

    Spacer(Modifier.height(6.dp))
    Text(
        text = "本应用需要 Root 权限才能使用：启动时会自动检测，未获取 Root 或未授予本应用 Root 权限时，" +
                "会弹窗拦截并提示无法使用；请在 Root 管理器中为 MIMU Pro 授权后重新检测。",
        style = TextStyle(
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = c.onSurfaceVariantSummary
        )
    )

    // ★ 2026-12-04：诊断工具已从关于页移除（见 SubScreens 里的说明）。

    // ── ⑤ 致谢：官方 SmallTitle 分组 + Card 平铺（不再折叠）──
    Spacer(Modifier.height(14.dp))
    HxSectionTitle("开源致谢")
    Spacer(Modifier.height(6.dp))
    Text(
        // ★ 2026-11-28：统计口径与另外两套一致（AboutData.creditsSummary），
        //   并删掉"Hook 框架 / 编译工具链"那句 —— 那是实现细节，
        //   摆在关于页等于把技术栈摊给使用者看（铁律 5）。
        text = AboutData.creditsSummary(),
        style = TextStyle(
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = c.onSurfaceVariantSummary
        )
    )
    Spacer(Modifier.height(4.dp))
    Text(
        text = AboutData.KOTLIN_NOTE,
        style = TextStyle(
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = c.onSurfaceVariantSummary
        )
    )
    Credits.groups.forEach { group ->
        Spacer(Modifier.height(10.dp))
        HxSectionTitle(group.title)
        Spacer(Modifier.height(4.dp))
        // ★ 2026-12-05：一条一张卡，不再把所有条目塞进同一张卡再用分割线串起来。
        //   挤在一起时每一条的边界看不出来，像一坨列表；分开之后每条都是一个独立胶囊，
        //   点哪条、看哪条一目了然。
        group.items.forEachIndexed { i, credit ->
            if (i > 0) Spacer(Modifier.height(6.dp))
            LiquidCard(Modifier.fillMaxWidth()) {
                CreditRow(
                    index = i + 1,
                    title = credit.name,
                    detail = credit.detail,
                    license = credit.license,
                    url = credit.repoUrl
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
/**
 * 可点的链接行：点一下用系统浏览器打开。
 *
 * 为什么不直接复用 KvRow：那个是"只读信息"，这一行是动作，
 * 得给人能点的暗示（主色文字 + ↗）。
 */
@Composable
private fun LinkRow(label: String, value: String, url: String) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { Links.open(ctx, url) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = TextStyle(fontSize = 14.sp, color = c.onSurface))
        Spacer(Modifier.width(12.dp))
        Text(
            text = value + " ↗",
            modifier = Modifier.weight(1f),
            style = TextStyle(fontSize = 13.sp, color = c.primary),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun KvRow(label: String, value: String) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // ★ 2026-11-28 反馈字体偏小：键值行整体提一档
        Text(text = label, style = TextStyle(fontSize = 14.sp, color = c.onSurface))
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontSize = 13.sp, color = c.onSurfaceVariantSummary),
            textAlign = TextAlign.End
        )
    }
}

/** 致谢条目：序号 + 名称 + 许可证 + 说明（保留旧版交互）。 */
@Composable
private fun CreditRow(
    index: Int,
    title: String,
    detail: String,
    license: String,
    url: String = ""
) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current
    Row(
        Modifier
            .then(
                // 有仓库地址就整行可点：点一下用系统浏览器打开
                if (url.isNotBlank()) Modifier.clickable { Links.open(ctx, url) }
                else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 11.dp),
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
            // ★ 2026-11-14 需求：协议名放名字下面一行，长名字不被胶囊挤省略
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
            if (url.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(text = "点此打开 GitHub ↗", style = TextStyle(fontSize = 10.sp, color = c.primary))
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
