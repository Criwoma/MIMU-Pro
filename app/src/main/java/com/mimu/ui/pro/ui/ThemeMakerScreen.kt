package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.HxSectionTitle
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.Root
import java.io.File

/**
 * ThemeMakerScreen —— 主题制作器（2026-11-29）。
 *
 * 这是 App 的第一个「插件」形态的功能：从插件中心装上后在这里打开，
 * 用可视化的界面调一套配色，所见即所得地预览、保存、导出。
 *
 * 为什么是「调色板 + 主色 + 圆角」而不是放三原色滑块：
 *   · 手表屏只有 368×448，塞四个 HSV 取色器根本点不准；
 *   · 绝大多数主题的差别就是"底色深浅 + 一个主色"，用预设底板 + 换主色
 *     已经覆盖了绝大部分想要的效果，而且怎么点都不会做出看不清字的配色。
 *   · 真要细调，走「网页编辑」（同一套参数，浏览器里可以慢慢挑）。
 */
@Composable
fun ThemeMakerScreen(a: Context, onBack: (() -> Unit)? = null) {
    val ctx = a
    val c = MiuixTheme.colorScheme

    // 底板：底色 / 卡片 / 文字三件套。主色单独可换。
    data class Base(val name: String, val bg: Color, val surface: Color, val on: Color)

    val bases = remember {
        listOf(
            Base("雾白", Color(0xFFF2F3F5), Color(0xB3FFFFFF), Color(0xFF0F0F10)),
            Base("暖沙", Color(0xFFF7E7D6), Color(0xB3FFF7EE), Color(0xFF3A2A18)),
            Base("青瓷", Color(0xFFE4EDEC), Color(0xB3F2F8F7), Color(0xFF12211E)),
            Base("晨粉", Color(0xFFFFE3E7), Color(0xB3FFF2F4), Color(0xFF3A1E22)),
            Base("苔绿", Color(0xFFE2EFD8), Color(0xB3F4FAEE), Color(0xFF1B2A16)),
            Base("夜航", Color(0xFF14171D), Color(0xB3262B33), Color(0xFFE8EEF6)),
            Base("深海", Color(0xFF1E2A3A), Color(0xB3253245), Color(0xFFE6F0FA)),
            Base("酒红", Color(0xFF3A2228), Color(0xB34A2C33), Color(0xFFFBE9EC))
        )
    }
    val accents = remember {
        listOf(
            Color(0xFF3482FF), Color(0xFFFF8A3D), Color(0xFFE0556E), Color(0xFF4C9A3F),
            Color(0xFF1F8A70), Color(0xFF8E6BF2), Color(0xFFE0A21C), Color(0xFF3FA9F5)
        )
    }

    var baseIdx by remember { mutableIntStateOf(0) }
    var accentIdx by remember { mutableIntStateOf(0) }
    var radius by remember { mutableIntStateOf(18) }
    // ★ 2026-11-29：「透明的时候全局显示什么」这件事的两个旋钮。
    //   卡片不透明度 = surface 的 alpha；背景遮罩 = 给主题背景图盖一层底色的强度。
    //   两者合起来决定"背景能不能透出来、字还看不看得清"。
    var cardAlpha by remember { mutableIntStateOf(70) }   // 30–100
    var scrim by remember { mutableIntStateOf(0) }        // 0–60（百分比）
    // 2026-12-04 完整换皮：字号与尺寸（间距）倍率，百分比存放便于滑块用整数
    var fontPct by remember { mutableIntStateOf(100) }    // 85–130
    var densityPct by remember { mutableIntStateOf(100) } // 92–108
    // 上一次保存出来的主题 id：上传返回键图要往这个主题目录里写
    var lastSaved by remember { mutableStateOf<String?>(null) }

    // 选图 → 拷进缓存 → 写进主题目录（主题目录在 filesDir，content:// 的流不能久留）
    val pickBack = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val id = lastSaved ?: ThemeCenter.installed(ctx).lastOrNull()?.id
        if (id == null) {
            Toast.makeText(ctx, "先「保存并启用」，再换按钮图片", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        val ok = runCatching {
            val tmp = File(ctx.cacheDir, "btn_back_src.png")
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                tmp.outputStream().use { outs -> ins.copyTo(outs) }
            } ?: return@runCatching false
            ThemeCenter.setAsset(ctx, id, "back", tmp)
        }.getOrDefault(false)
        Toast.makeText(
            ctx,
            if (ok) "返回键图片已更新" else "这张图用不了，换一张（png/jpg）",
            Toast.LENGTH_SHORT
        ).show()
    }

    val base = bases[baseIdx]
    val primary = accents[accentIdx]

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxWidth()) {
            if (onBack != null) {
                item {
                    Text(
                        text = "‹ 返回",
                        modifier = Modifier
                            .clickable(onClick = onBack)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.primary)
                    )
                }
            }

            // ── 实时预览 ──────────────────────────────────────────────
            item { HxSectionTitle("预览") }
            item {
                Box(
                    Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(radius.dp))
                        .background(base.bg)
                        .padding(12.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(primary)
                            )
                            Text(
                                text = "示例标题",
                                modifier = Modifier.padding(start = 8.dp),
                                style = androidx.compose.ui.text.TextStyle(
                                    fontSize = 14.sp, color = base.on
                                )
                            )
                        }
                        Box(
                            Modifier
                                .padding(top = 8.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape((radius - 4).coerceAtLeast(8).dp))
                                .background(base.surface)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "卡片正文 · 圆角 ${radius}dp · 主色已应用",
                                style = androidx.compose.ui.text.TextStyle(
                                    fontSize = 11.sp, color = base.on
                                )
                            )
                        }
                    }
                }
            }

            // ── 底板 ─────────────────────────────────────────────────
            item { HxSectionTitle("底板") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    bases.forEachIndexed { i, b ->
                        if (i > 0) HxDivider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { baseIdx = i }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp, 22.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(1.dp, c.dividerLine, RoundedCornerShape(6.dp))
                                    .background(b.bg)
                            )
                            Text(
                                text = b.name,
                                modifier = Modifier.padding(start = 12.dp).weight(1f),
                                style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.onSurface)
                            )
                            if (i == baseIdx) Text(
                                text = "当前",
                                style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = primary)
                            )
                        }
                    }
                }
            }

            // ── 主色 ─────────────────────────────────────────────────
            item { HxSectionTitle("主色") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        accents.forEachIndexed { i, col ->
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(col)
                                    .border(
                                        width = if (i == accentIdx) 2.dp else 1.dp,
                                        color = if (i == accentIdx) c.onSurface else c.dividerLine,
                                        shape = RoundedCornerShape(50)
                                    )
                                    .clickable { accentIdx = i }
                            )
                        }
                    }
                }
            }

            // ── 圆角 ─────────────────────────────────────────────────
            item { HxSectionTitle("圆角") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Slider(
                            value = radius.toFloat(),
                            onValueChange = { radius = it.toInt() },
                            valueRange = 8f..32f,
                            steps = 23,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "当前 $radius dp",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                        )
                    }
                }
            }

            // ── 字号与尺寸（2026-12-04 完整换皮）─────────────────────────
            // ★ 这两个滑块改的是全局 LocalDensity：所有 fontSize 和 dp 一起缩放，
            //   不需要逐页调样式。手表屏只有 368x448，所以上限压得比较保守，
            //   放太大按钮会互相挤在一起。
            item { HxSectionTitle("字号与尺寸") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(
                            text = "字号 $fontPct%",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.onSurface)
                        )
                        Slider(
                            value = fontPct.toFloat(),
                            onValueChange = { fontPct = it.toInt().coerceIn(85, 130) },
                            valueRange = 85f..130f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = if (fontPct < 95) "偏小 · 一屏能多看几行"
                            else if (fontPct <= 105) "标准"
                            else "偏大 · 字更清楚，行数变少",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                        )
                        // ★ 2026-12-18：全应用分隔线统一用 HxDivider（1px 实线 + 内缩），
                        //   不再混用 miuix 自带的 HorizontalDivider。
                        Box(Modifier.padding(vertical = 10.dp)) { HxDivider(startIndent = 0.dp) }
                        Text(
                            text = "尺寸与间距 $densityPct%",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.onSurface)
                        )
                        Slider(
                            value = densityPct.toFloat(),
                            onValueChange = { densityPct = it.toInt().coerceIn(92, 108) },
                            valueRange = 92f..108f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "整体缩放：卡片高度、图标、留白一起变。太大会挤，太小会空",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                        )
                    }
                }
            }

            // ── 通透感 ───────────────────────────────────────────────
            // ★ 这一段是为「背景打开以后没法用」准备的：卡太透 + 图太亮 = 字看不清。
            //   两个滑杆让人自己找平衡点，而不是我们替他定死一个值。
            item { HxSectionTitle("通透感") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(
                            text = "卡片不透明度 $cardAlpha%",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.onSurface)
                        )
                        Slider(
                            value = cardAlpha.toFloat(),
                            onValueChange = { cardAlpha = it.toInt().coerceIn(30, 100) },
                            valueRange = 30f..100f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = if (cardAlpha >= 90) "实心卡片 · 不透出背景"
                            else if (cardAlpha >= 70) "均衡 · 能看出背后有东西"
                            else "很透 · 背景是主角，注意调遮罩",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                        )
                        // ★ 2026-12-18：全应用分隔线统一用 HxDivider（1px 实线 + 内缩），
                        //   不再混用 miuix 自带的 HorizontalDivider。
                        Box(Modifier.padding(vertical = 10.dp)) { HxDivider(startIndent = 0.dp) }
                        Text(
                            text = "背景遮罩 $scrim%",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = c.onSurface)
                        )
                        Slider(
                            value = scrim.toFloat(),
                            onValueChange = { scrim = it.toInt().coerceIn(0, 60) },
                            valueRange = 0f..60f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "装了背景图时，在图上面盖一层底色 —— 图越花越要调高，字才看得清",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                        )
                    }
                }
            }

            // ── 按钮图片 ─────────────────────────────────────────────
            item { HxSectionTitle("按钮图片") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    MakerRow("返回键图片", "选一张 png/jpg 替换界面里的返回箭头") {
                        pickBack.launch("image/*")
                    }
                    HxDivider()
                    Text(
                        text = "只影响本 App 的界面。系统导航栏/侧滑返回不在主题能力范围内（那要改系统层，主题包不该有这种权限）。",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        style = androidx.compose.ui.text.TextStyle(
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = c.onSurfaceVariantSummary
                        )
                    )
                }
            }

            // ── 操作 ─────────────────────────────────────────────────
            item { HxSectionTitle("保存与分享") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    MakerRow("保存并启用", "存成「我的主题」，立刻全局生效") {
                        val t = ThemeCenter.saveCustom(
                            ctx,
                            name = "我的主题 " + (ThemeCenter.installed(ctx).count { it.author == "本地制作" } + 1),
                            background = base.bg,
                            // 卡片不透明度：滑到 100 就是实心，滑到 30 背景透得更明显
                            surface = base.surface.copy(alpha = cardAlpha / 100f),
                            primary = primary,
                            onSurface = base.on,
                            radius = radius,
                fontScale = fontPct / 100f,
                densityScale = densityPct / 100f)
                        lastSaved = t.id
                        if (scrim > 0) ThemeCenter.setScrim(ctx, t.id, scrim / 100f)
                        ThemeCenter.select(ctx, t.id)
                        Toast.makeText(ctx, "已保存并启用「${t.name}」", Toast.LENGTH_SHORT).show()
                    }
                    HxDivider()
                    MakerRow("导出主题包", "生成 .mimu-theme 到「下载」，可分享或上架市场") {
                        // 保存 + 打包 + root 拷贝都是重 IO，全放后台线程；
                        // Toast 和 Compose 状态回写必须在主线程
                        Thread {
                            val theme = ThemeCenter.saveCustom(
                                ctx,
                                name = "我的主题 " + (ThemeCenter.installed(ctx).count { it.author == "本地制作" } + 1),
                                background = base.bg,
                                surface = base.surface.copy(alpha = cardAlpha / 100f),
                                primary = primary,
                                onSurface = base.on,
                                radius = radius
                            )
                            if (scrim > 0) ThemeCenter.setScrim(ctx, theme.id, scrim / 100f)
                            val cache = File(ctx.cacheDir, "${theme.id}.mimu-theme")
                            val ok = ThemeCenter.export(ctx, theme, cache)
                            val msg = if (!ok) {
                                "导出失败"
                            } else {
                                // 写到「下载」需要 root：app 没有存储写权限，root 有
                                val dst = "/sdcard/Download/${theme.id}.mimu-theme"
                                Root.execAndWait(
                                    "cp '${cache.absolutePath}' '$dst' 2>/dev/null; " +
                                            "chmod 644 '$dst' 2>/dev/null"
                                )
                                "已导出到 $dst"
                            }
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                            }
                        }.start()
                    }
                    HxDivider()
                    // ★ 2026-12-04 移除「网页编辑」入口。
                    //   使用者要求主题全部在应用内完成，不再走浏览器：
                    //   手表上唤起 WebView 既慢又会盖住 App，参数还得靠 URL 传递，
                    //   体验反而不如这一页原生滑块。assets/web/theme_editor.html 已一并删除。
                }
            }

            item {
                Text(
                    text = "提示：主题会先落到本机，卸载 App 时一并删除；要长期保留请导出主题包。",
                    modifier = Modifier.padding(16.dp),
                    style = androidx.compose.ui.text.TextStyle(fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                )
            }
        }
    }
}

@Composable
private fun MakerRow(title: String, summary: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp)
    ) {
        Text(
            text = title,
            style = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
        )
        Text(
            text = summary,
            style = androidx.compose.ui.text.TextStyle(
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        )
    }
}
