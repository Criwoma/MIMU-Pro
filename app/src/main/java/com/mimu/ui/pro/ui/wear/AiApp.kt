package com.mimu.ui.pro.ui.wear

import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.ui.watch.watchColors
import com.mimu.ui.pro.ui.Catalog
import com.mimu.ui.pro.ui.AboutContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.A11yCfg
import com.mimu.ui.pro.core.Credits
import com.mimu.ui.pro.core.EyeCare
import com.mimu.ui.pro.core.IslandCfg
import com.mimu.ui.pro.core.PerfEngine
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.Sidebar
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.TestNotiReceiver
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.core.Weather
import com.mimu.ui.pro.core.market.Lanzou
import com.mimu.ui.pro.core.market.Market
import com.mimu.ui.pro.core.market.MarketItem
import com.mimu.ui.pro.ui.ChargeBoostContent
import com.mimu.ui.pro.ui.UiTransitions
import com.mimu.ui.pro.ui.FeatureGroup
// —— 底栏（AiDock）用到的手绘原语 ——
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AiApp —— 「AI 自绘版」页面层（外观里可单独选）。
 *
 * 这一版不依赖任何 Wear/Material 组件，全部用 Compose Foundation 手绘：
 * 52dp 行、28dp 图标块、40×24 自绘开关、Canvas 滑块、3 列网格。
 * 定位是「另一种审美」而不是替代品，所以和 Wear 版并存。
 *
 * 设计取舍（都是为了在这块 368×448 / 展锐 8541E 上「能用」）：
 *   · 用普通 Column + 滚动，不做逐帧缩放（Wear 的 ScalingLazyColumn 会掉帧）
 *   · 每页 2–3 张卡片 + 一段说明，一屏看到重点，不用滑半天
 *   · 行高 52dp、图标块 28dp、开关 40×24dp —— 手指点得中
 *   · 数值就地可调，不做「点进二级再调」的多层跳转
 *   · 首页 3 列图标网格，一屏放完 9 个功能
 */
@Composable
fun AiAppRoot(a: MainActivity, initialRoute: String) {
    // ★ 2026-11-14 改版（按需求）：分类不再做成首页上的「几个选项」，
    //   改成底栏 —— 一分类一页，分类页里才是功能列表。
    //   原先首页是 3 列分类网格（还算能看，但本质仍是「把选项摆一屏」），使用者否掉了。
    val groups = Catalog.groups
    var tab by remember { mutableStateOf(0) }
    var route by remember { mutableStateOf(initialRoute) }
    val back: () -> Unit = { route = "" }
    val reduced = StylePref.reducedMotion(a)
    val cur = groups[tab.coerceIn(0, groups.lastIndex)]

    // ★ 2026-11-28：开发者选项浮层发来的跳转请求（它改不了这里的 route）。
    val navReq = a.navRequest.value
    LaunchedEffect(navReq) {
        val req = navReq ?: return@LaunchedEffect
        if (req.route.isNotEmpty()) route = req.route
    }

    Column(
        Modifier
            .fillMaxSize()
            // ★ 2026-11-27：原来写死深色渐变，现在跟随 ai_light 开关（浅色/深色）
            .background(aiBackground())
    ) {
        // ★ 顶栏固定：切页只动内容，标题淡入不横移
        AiHeader(
            if (route.isEmpty()) cur.title else aiTitleOf(route),
            if (route.isNotEmpty()) back else null
        )
        AnimatedContent(
            targetState = if (route.isEmpty()) "tab:$tab" else route,
            transitionSpec = {
                // 分类之间用 tab 转场，进出功能页用 page 转场（方向一致，才不会「跳」）
                val fromSub = !initialState.startsWith("tab:")
                val toSub = !targetState.startsWith("tab:")
                when {
                    !fromSub && toSub -> UiTransitions.page(true, reduced)
                    fromSub && !toSub -> UiTransitions.page(false, reduced)
                    // 2026-12-04：AI 版自己的 tab 转场（带轻微推拉），与其他两套区分开
                    else -> UiTransitions.tabBouncy(reduced)
                }
            },
            label = "aiNav",
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) { key ->
            if (key.startsWith("tab:")) {
                AiCatPage(a, cur, showBadges = tab == 0) { route = it }
            } else {
                when (route) {
                    "appearance" -> WAppearance(a, back)
                    "island" -> WIsland(a, back)
                    "a11y" -> WA11y(a, back)
                    "perf" -> WPerf(a, back)
                    "sidebar" -> WSidebar(a, back)
                    "eyecare" -> WEyeCare(a, back)
                    "weather" -> WWeather(a, back)
                    "about" -> WAbout(a, back)
                    "diag" -> WDiag(a, back)
                    "market" -> AMarket(a, back)
                    // 2026-11-20 新增：设置捷径 / 应用更新（复用 MIMUX 实现）
                    "shortcut" -> WShortcut(a, back)
                    "mood" -> WMood(a, back)
                    "update" -> WUpdate(a, back)
                    // 补齐的六个（之前 AI 版直接落到 WTool 占位页）
                    // ★ 2026-11-28：再补两个 —— 快充加速 / iOS 动效的页面其实早就写好了
                    //   （见文件末尾那两个包装），只是 `when` 里忘了接，
                    //   于是点进去落到 WTool 的"这个页面还没做"占位页 ——
                    //   功能在、路不通，是比功能缺失更难发现的一种残缺。
                    "chargeboost" -> AChargeBoost(a, back)
                    "console" -> AConsole(a, back)
                    "cast" -> ACast(a, back)
                    "torch" -> ATorch(a, back)
                    "timer" -> ATimer(a, back)
                    else -> WTool(route, back)
                }
            }
        }
        // 功能子页隐藏底栏，避免误触（和 MIMUX 的规则保持一致）
        if (route.isEmpty()) {
            AiDock(tab) { tab = it }
        }
    }
}

// =====================================================================
//  底栏（分类）
// =====================================================================

/**
 * AI 版底栏：5 个分类，选中项用主色淡底 + 主色图标。
 *
 * 全部手绘（Box/Row/BasicText），不引 NavigationBar —— 这一版的存在意义就是
 * 「不用现成组件也能好看」，所以底栏也自己画。高度约 52dp，圆角 20dp 胶囊，
 * 半透明白底 + 1dp 描边，和卡片是同一套语言。
 */
@Composable
private fun AiDock(tab: Int, onTab: (Int) -> Unit) {
    val groups = Catalog.groups
    val shape = RoundedCornerShape(20.dp)
    // 底栏底色跟随明暗（浅色主题下写死白会"白底画白框"，底栏直接消失）
    val dockBg = if (AiTheme.light) Color(0xFFF1F4FA) else Color.White.copy(alpha = 0.06f)
    val dockBorder = if (AiTheme.light) Color(0x14202838) else Color.White.copy(alpha = 0.10f)

    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                // ★ 2026-12-05 修复：这里必须给一个确定高度。
                //   下面那层指示器用的是 fillMaxHeight()，而 BoxWithConstraints 在
                //   没有高度约束时是 wrapContent —— 它能撑起来靠的是里面的 Row，
                //   可指示器**先于** Row 参与测量，那一刻父高度还是 0，
                //   于是它被算成 0 高，等于压根没画出来（切 tab 时看不到那块底色滑动）。
                //   给 46dp 之后，行内容与外层指示器都有了共同的基准线。
                .height(46.dp)
                .clip(shape)
                .background(dockBg)
                .border(1.dp, dockBorder, shape)
                .padding(horizontal = 4.dp, vertical = 5.dp)
        ) {
            val n = groups.size.coerceAtLeast(1)
            val segW = maxWidth / n

            // ★ 2026-12-04 Apple 风格重做：分段控件式指示器。
            //   原来是「每项自己一块淡底」，切换时各自淡入淡出 —— 读起来像 5 个独立开关，
            //   眼睛抓不住"现在在第几个"。iOS 的分段控件是**一块**指示器滑过去，
            //   位移本身承载了"从哪到哪"的信息，所以这里改成单块 + 弹簧位移。
            //   damping 用 0.80：落位时有一点点回弹，正是分段控件的手感；
            //   用 SPRING_DAMPING_STILL(1.0) 会显得死板。
            val targetX = segW * tab
            val x by animateDpAsState(
                targetValue = targetX,
                animationSpec = spring(
                    dampingRatio = MotionSpec.SPRING_DAMPING_DRAWER,
                    stiffness = MotionSpec.SPRING_STIFFNESS
                ),
                label = "aiDockIndicator"
            )
            Box(
                Modifier
                    .offset(x = x)
                    .width(segW)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(WC.accent.copy(alpha = 0.18f))
            )

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                groups.forEachIndexed { i, g ->
                    val on = tab == i
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onTab(i) }
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            painter = rememberVectorPainter(g.icon),
                            contentDescription = g.short,
                            colorFilter = ColorFilter.tint(if (on) WC.accent else WC.sub),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = g.short,
                            style = TextStyle(
                                fontSize = 9.sp,
                                color = if (on) WC.accent else WC.sub
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
//  分类页
// =====================================================================

/**
 * 分类页（AI 版）：一个分类一页，卡片列出该分类下的全部功能。
 * 和手表版 / MIMUX 共用 Catalog，条目顺序、文案完全一致。
 *
 * 顶栏已经显示分类名，所以这里不再重复标题；分类的「一句话说明」和状态徽标
 * 只出现在第一个分类（系统增强）上，避免每页顶部都堆一层说明。
 */
@Composable
private fun AiCatPage(
    a: MainActivity,
    g: FeatureGroup,
    showBadges: Boolean,
    go: (String) -> Unit
) {
    val p = a.prefs()
    WPage(title = g.title, subtitle = g.summary) {
        if (showBadges) {
            // 概览徽标：一眼看到「现在是性能档 X · 灵动通知开 · 守护中」
            val mode = remember { PerfEngine.readMode(a) }
            val island = remember { p.getBoolean("island_on", true) }
            val guard = remember { p.getBoolean("a11y_guard", true) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WBadge(PerfEngine.MODE_NAME[mode], WC.green)
                if (island) WBadge("灵动通知", WC.accent)
                if (guard) WBadge("守护中", WC.teal)
            }
            Spacer(Modifier.height(10.dp))
        }

        WCard {
            g.items.forEachIndexed { i, f ->
                if (i > 0) WDivider()
                WRow(
                    title = f.title,
                    icon = f.icon,
                    tint = WC.accent,
                    sub = f.summary,
                    showChevron = true,
                    onClick = { go(f.route) }
                )
            }
        }
        WHint(
            if (showBadges) {
                "${PerfEngine.currentFreqGhz()} GHz · ${PerfEngine.onlineCores()} 核在线 · " +
                        "直接写 sysfs，改完立即生效"
            } else {
                "${g.items.size} 项 · 点任意一行进入"
            }
        )
    }
}

// =====================================================================
//  外观
// =====================================================================

@Composable
private fun WAppearance(a: MainActivity, back: () -> Unit) {
    val p = a.prefs()
    val cur = a.uiStyleState.value
    var reduced by remember { mutableStateOf(p.getBoolean("reduced_motion", false)) }
    // ★ 2026-11-28：AI 版自己的深浅色开关搬到这里（以前只在 MIMUX 的设置页里，
    //   切到 AI 版之后就找不到"怎么变浅"了）。三套界面的外观页现在一一对齐。
    var aiLight by remember { mutableStateOf(AiTheme.light) }

    WPage(title = "外观", onBack = back) {
        WCard {
            // ★ 三套界面全部可选（以前只有「手表适配版」一个开关，
            //   关掉就默认跳 MIMUX —— 等于在 AI 版里既回不到 AI，也选不了别的）。
            UiStyle.values().forEachIndexed { i, style ->
                if (i > 0) WDivider()
                WSwitchRow(
                    title = style.label,
                    icon = when (style) {
                        UiStyle.WATCH -> Icons.Rounded.Settings
                        UiStyle.AI -> Icons.Rounded.PlayArrow
                        UiStyle.MIUIX -> Icons.Rounded.Menu
                    },
                    tint = when (style) {
                        UiStyle.WATCH -> WC.purple
                        UiStyle.AI -> WC.pink
                        UiStyle.MIUIX -> WC.accent
                    },
                    // 描述只有一份（core/StylePref.kt 的 blurb），三套界面共用
                    sub = style.blurb,
                    checked = cur == style
                ) { v ->
                    // 取消勾选没有意义（总得有一套界面），所以只在勾选时切换
                    if (v) a.setUiStyle(style)
                }
            }
        }

        WSection("AI 版配色")
        WCard {
            WSwitchRow(
                title = "浅色主题",
                icon = Icons.Rounded.Visibility,
                tint = WC.teal,
                sub = if (aiLight) "浅色底 + 深色字" else "深色底（默认）",
                checked = aiLight
            ) { v ->
                aiLight = v
                // 写属性 + 改 Compose 状态（见 AiTheme：只写属性界面不会立刻变）
                AiTheme.set(v)
            }
            WDivider()
            WSwitchRow(
                title = "减少动态效果",
                icon = Icons.Rounded.Visibility,
                tint = WC.teal,
                sub = "只保留 180ms 交叉淡入",
                checked = reduced
            ) { v ->
                reduced = v
                p.edit().putBoolean("reduced_motion", v).apply()
                Root.setProp("persist.mimupro.reduced_motion", if (v) 1 else 0)
            }
        }
        WHint("三套界面彼此独立，切换即时生效，不用重启。")
    }
}

// =====================================================================
//  灵动通知
// =====================================================================

@Composable
private fun WIsland(a: MainActivity, back: () -> Unit) {
    val p = a.prefs()
    var on by remember { mutableStateOf(p.getBoolean("island_on", true)) }
    var media by remember { mutableStateOf(p.getBoolean("island_media", true)) }
    var ignoreSys by remember { mutableStateOf(p.getBoolean("island_ignore_sys", true)) }
    var max by remember { mutableStateOf(p.getInt("island_max", IslandCfg.DEF_MAX)) }
    var item by remember { mutableStateOf(p.getInt("island_item", IslandCfg.DEF_ITEM)) }
    var timeout by remember { mutableStateOf(p.getInt("island_timeout", IslandCfg.DEF_TIMEOUT)) }
    // ★ 2026-11-28 新增：宽度 / 透明度 / 自定义背景（三套界面对齐）
    var width by remember { mutableStateOf(p.getInt("island_width", IslandCfg.DEF_WIDTH)) }
    var alphaPct by remember { mutableStateOf(p.getInt("island_alpha", IslandCfg.DEF_ALPHA)) }
    var bgOn by remember { mutableStateOf(p.getBoolean("island_bg_on", false)) }
    var bgMode by remember { mutableStateOf(p.getInt("island_bg_mode", IslandCfg.DEF_BG_MODE)) }
    var hideFg by remember { mutableStateOf(p.getBoolean("island_hide_fg", false)) }
    var bgMsg by remember { mutableStateOf("") }
    val pickBg = com.mimu.ui.pro.ui.rememberIslandBgPicker(a) { ok, msg ->
        bgMsg = msg
        if (ok) {
            bgOn = true
            p.edit().putBoolean("island_bg_on", true).apply()
            Root.setProp(IslandCfg.P_BG_ON, 1)
        }
    }

    fun persist() {
        p.edit()
            .putBoolean("island_on", on)
            .putBoolean("island_media", media)
            .putBoolean("island_ignore_sys", ignoreSys)
            .putInt("island_max", max)
            .putInt("island_item", item)
            .putInt("island_timeout", timeout)
            .putInt("island_width", width)
            .putInt("island_alpha", alphaPct)
            .putBoolean("island_bg_on", bgOn)
            .putInt("island_bg_mode", bgMode)
            .putBoolean("island_hide_fg", hideFg)
            .apply()
        Root.setProp(IslandCfg.P_ON, if (on) 1 else 0)
        Root.setProp(IslandCfg.P_MEDIA, if (media) 1 else 0)
        Root.setProp(IslandCfg.P_IGNORE_SYS, if (ignoreSys) 1 else 0)
        Root.setProp(IslandCfg.P_MAX, max)
        Root.setProp(IslandCfg.P_ITEM, item)
        Root.setProp(IslandCfg.P_TIMEOUT, timeout)
        Root.setProp(IslandCfg.P_WIDTH, width)
        Root.setProp(IslandCfg.P_ALPHA, alphaPct)
        Root.setProp(IslandCfg.P_BG_ON, if (bgOn) 1 else 0)
        Root.setProp(IslandCfg.P_BG_MODE, bgMode)
        Root.setProp(IslandCfg.P_HIDE_FG, if (hideFg) 1 else 0)
    }

    WPage(title = "灵动通知", onBack = back, subtitle = if (on) "已启用" else "已关闭") {
        WCard {
            WSwitchRow("有通知就直接显示", Icons.Rounded.Notifications, WC.accent, checked = on) {
                on = it; persist()
            }
            WDivider()
            WSwitchRow(
                "音乐大卡片",
                Icons.Rounded.PlayArrow,
                WC.pink,
                sub = "封面 · 歌名 · 播放控制",
                checked = media
            ) { media = it; persist() }
            WDivider()
            WSwitchRow(
                "忽略系统提示",
                Icons.Rounded.BugReport,
                WC.red,
                sub = "USB 调试 / 开发者选项",
                checked = ignoreSys
            ) { ignoreSys = it; persist() }
            WDivider()
            // ★ 2026-11-29：应用在前台时不占岛（默认关闭）
            WSwitchRow(
                "前台应用不显示",
                Icons.Rounded.Visibility,
                WC.teal,
                sub = "正在用的应用不弹岛",
                checked = hideFg
            ) { hideFg = it; persist() }
        }

        WSection("堆叠")
        WCard {
            WSliderRow("最多显示", max, IslandCfg.MIN_MAX..IslandCfg.MAX_MAX, " 条") {
                max = it; persist()
            }
            WDivider()
            WSliderRow("卡片高度", item, IslandCfg.MIN_ITEM..IslandCfg.MAX_ITEM, " dp") {
                item = it; persist()
            }
            WDivider()
            WSliderRow("普通通知停留", timeout, IslandCfg.MIN_TIMEOUT..IslandCfg.MAX_TIMEOUT, " 秒") {
                timeout = it; persist()
            }
        }

        WSection("尺寸与外观")
        WCard {
            WSliderRow("卡片宽度", width, 0..IslandCfg.MAX_WIDTH, " dp") { width = it; persist() }
            WDivider()
            WSliderRow(
                "整体透明度", alphaPct,
                IslandCfg.MIN_ALPHA..IslandCfg.MAX_ALPHA, " %"
            ) { alphaPct = it; persist() }
        }
        WCard {
            WSwitchRow(
                "自定义背景",
                Icons.Rounded.Visibility,
                WC.purple,
                sub = if (bgOn) bgMsg.ifBlank { "已启用" } else "关闭时是纯色卡片",
                checked = bgOn
            ) { v ->
                bgOn = v
                if (!v) com.mimu.ui.pro.ui.IslandBg.clear(a) { _, m -> bgMsg = m }
                persist()
            }
            if (bgOn) {
                WDivider()
                WSwitchRow(
                    "半透明", Icons.Rounded.Visibility, WC.teal,
                    sub = "背景图 + 暗色蒙版（推荐）", checked = bgMode == 1
                ) { v -> bgMode = if (v) 1 else 0; persist() }
                WDivider()
                WSwitchRow(
                    "纯背景", Icons.Rounded.Visibility, WC.pink,
                    sub = "只用背景图，不加蒙版", checked = bgMode == 2
                ) { v -> bgMode = if (v) 2 else 1; persist() }
            }
        }
        if (bgOn) {
            WButton("选择背景图片") { pickBg() }
        }

        WSection("验证")
        WButton("连发 3 条测试通知") {
            repeat(3) { i ->
                a.sendBroadcast(
                    Intent(TestNotiReceiver.ACTION)
                        .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                        .putExtra("t", "灵动通知测试 ${i + 1}")
                        .putExtra("c", "第 ${i + 1} 条 · 堆叠")
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        WButton("清除测试通知", primary = false) {
            a.sendBroadcast(
                Intent(TestNotiReceiver.ACTION_CLEAR)
                    .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
            )
        }
        WHint("侧滑（左/右）只关卡片不动通知栏；点一下展开全部，展开后下滑选择。")
    }
}

// =====================================================================
//  无障碍守护
// =====================================================================

@Composable
private fun WA11y(a: MainActivity, back: () -> Unit) {
    val p = a.prefs()
    var on by remember { mutableStateOf(p.getBoolean("a11y_guard", true)) }
    var flag by remember { mutableStateOf("…") }
    var services by remember { mutableStateOf("读取中…") }
    var trace by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        // ★ 一次 su 拿全部（原来三个 execAndWait = fork 三个 su，
        //   这块表上进页面会明显顿一下）。按 @@ 标记切分，做法与 SubScreens 一致。
        val raw = Root.execAndWait(
            "echo @@F=" + "\$(settings get secure ${A11yCfg.K_ENABLED} 2>/dev/null);" +
                    "echo @@S=" + "\$(settings get secure ${A11yCfg.K_SERVICES} 2>/dev/null);" +
                    "echo @@T;" +
                    "cat ${A11yCfg.F_TRACE} 2>/dev/null"
        )
        fun field(key: String): String {
            val start = raw.indexOf("@@$key")
            if (start < 0) return ""
            val from = raw.indexOf('\n', start).let { if (it < 0) raw.length else it + 1 }
            val next = raw.indexOf("@@", from)
            val end = if (next < 0) raw.length else next
            return raw.substring(from, end).trim()
        }
        flag = field("F").ifEmpty { "?" }
        services = field("S").ifEmpty { "空" }
        trace = field("T")
    }
    LaunchedEffect(Unit) { refresh() }

    WPage(
        title = "无障碍守护",
        onBack = back,
        subtitle = if (on) "拦截中 · 系统关掉就写回" else "已关闭 · 不干预"
    ) {
        WCard {
            WSwitchRow("守护开关", Icons.Rounded.Accessibility, WC.green, checked = on) { v ->
                on = v
                p.edit().putBoolean("a11y_guard", v).apply()
                Root.setProp(A11yCfg.P_ON, if (v) 1 else 0)
            }
            WDivider()
            WRow(
                title = "当前状态",
                icon = Icons.Rounded.Info,
                tint = if (flag == "1") WC.green else WC.red,
                sub = if (flag == "1") "已开启 · $services" else "已关闭（$flag）",
                onClick = { scope.launch { refresh(); msg = "已刷新" } }
            )
        }

        WSection("操作")
        WButton("按快照立即恢复") {
            Root.exec(
                "S=\$(cat ${A11yCfg.F_SNAPSHOT} 2>/dev/null); " +
                        "if [ -n \"\$S\" ]; then settings put secure ${A11yCfg.K_SERVICES} \"\$S\"; " +
                        "settings put secure ${A11yCfg.K_ENABLED} 1; echo 已写回; else echo 没有快照; fi",
                dedupKey = "a11y:restore"
            ) { out -> msg = out.trim(); scope.launch { refresh() } }
        }
        Spacer(Modifier.height(8.dp))
        WButton("刷新状态", primary = false) { scope.launch { refresh(); msg = "已刷新" } }

        if (msg.isNotBlank()) WHint(msg)

        WSection("抓到的限制点")
        if (trace.isBlank()) {
            WHint("还没有拦截记录。把无障碍打开、退出本应用等十几秒，再点「刷新状态」。")
        } else {
            WHint(trace.take(900))
        }
        WHint("拦截点在 system_server 的两个 Settings.Secure 写入处，不依赖 ROM 定制类名。")
    }
}

// =====================================================================
//  性能
// =====================================================================

@Composable
private fun WPerf(a: MainActivity, back: () -> Unit) {
    var mode by remember { mutableStateOf(PerfEngine.readMode(a)) }
    var freq by remember { mutableStateOf(PerfEngine.currentFreqGhz()) }
    var temp by remember { mutableStateOf(PerfEngine.cpuTemp()) }

    LaunchedEffect(mode) {
        freq = PerfEngine.currentFreqGhz()
        temp = PerfEngine.cpuTemp()
    }

    WPage(title = "性能", onBack = back, subtitle = PerfEngine.MODE_DESC[mode]) {
        WBig(
            freq, "GHz",
            temp?.let { "SoC ${"%.1f".format(it)}°C · 直接写 sysfs" } ?: "直接写 sysfs"
        )

        WSection("档位")
        WCard {
            for (i in 0 until 3) {
                if (i > 0) WDivider()
                WRow(
                    title = PerfEngine.MODE_NAME[i],
                    icon = Icons.Rounded.Bolt,
                    tint = when (i) {
                        0 -> WC.teal
                        1 -> WC.green
                        else -> WC.orange
                    },
                    sub = PerfEngine.MODE_DESC[i],
                    value = if (mode == i) "当前" else null,
                    onClick = { mode = i; PerfEngine.apply(i, a) }
                )
            }
        }
        WHint("高性能档允许 CPU 峰值 1.6 GHz，由 interactive 调度器按负载升降；节能 / 均衡档四核全程在线。")
    }
}

// =====================================================================
//  侧边栏 / 护眼 / 启动动画
// =====================================================================

@Composable
private fun WSidebar(a: MainActivity, back: () -> Unit) {
    var on by remember { mutableStateOf(Sidebar.isOn(a)) }
    val count = remember { Sidebar.apps(a).size }
    val canDraw = remember { Sidebar.canDraw(a) }

    WPage(title = "侧边栏", onBack = back, subtitle = if (on) "已启用 · $count 个 · 两列" else "已关闭") {
        WCard {
            WSwitchRow("启用侧边栏", Icons.Rounded.Menu, WC.teal, sub = "右缘热区唤出", checked = on) { v ->
                on = v; Sidebar.set(a, v)
            }
            WDivider()
            WRow(
                title = "悬浮窗权限",
                icon = Icons.Rounded.Info,
                tint = if (canDraw) WC.green else WC.red,
                sub = if (canDraw) "已授予" else "未授予，点这里去授权",
                showChevron = !canDraw,
                onClick = {
                    if (!canDraw) {
                        try {
                            a.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    android.net.Uri.parse("package:${a.packageName}")
                                )
                            )
                        } catch (_: Throwable) {
                        }
                    }
                }
            )
        }
        WHint("两组应用，横向滑动翻组，圆点指示当前组。具体选哪些应用在 MIMUX 界面的侧边栏页里配。")
    }
}

@Composable
private fun WEyeCare(a: MainActivity, back: () -> Unit) {
    var on by remember { mutableStateOf(EyeCare.isOn(a)) }
    var alpha by remember { mutableStateOf(EyeCare.alphaPercent(a)) }

    WPage(title = "护眼", onBack = back, subtitle = if (on) "琥珀遮罩 $alpha%" else "已关闭") {
        WCard {
            WSwitchRow(
                "启用护眼",
                Icons.Rounded.Visibility,
                WC.yellow,
                sub = "全屏遮罩，不依赖 HAL",
                checked = on
            ) { it -> on = it; EyeCare.set(a, it, alpha) }
            WDivider()
            WSliderRow("浓度", alpha, 8..32, "%") { v ->
                alpha = v
                if (on) EyeCare.set(a, true, v)
            }
        }
        WHint("常用 8 / 12 / 16 / 20 / 26 / 32%。遮罩叠加在屏幕上，不改变系统色彩设置。")
    }
}

// =====================================================================
//  天气 / 关于 / 诊断 / 工具
// =====================================================================

@Composable
private fun WWeather(a: MainActivity, back: () -> Unit) {
    var w by remember { mutableStateOf(Weather.cached(a)) }
    var loading by remember { mutableStateOf(false) }
    val cur = w

    WPage(title = "天气", onBack = back, subtitle = cur?.city) {
        if (cur == null) {
            WHint("还没有缓存，点下面刷新（需要联网）。")
        } else {
            WBig("${cur.temp}", "°", "${Weather.desc(cur.code).first} · ${cur.hi}° / ${cur.lo}°")
            WHint("日出 ${cur.sunrise} · 日落 ${cur.sunset}")
        }
        Spacer(Modifier.height(10.dp))
        WButton(if (loading) "刷新中…" else "刷新") {
            loading = true
            Weather.refresh(a) { r ->
                // refresh 的回调在工作线程，回写 Compose 状态要回主线程
                a.runOnUiThread {
                    w = r
                    loading = false
                }
            }
        }
        WHint("ipapi 定位 + open-meteo 取温度，缓存 30 分钟，不常驻轮询。")
    }
}

@Composable
private fun WAbout(a: MainActivity, back: () -> Unit) {
    // ★ 2026-11-28：关于页改成 AI 版自己的版式（ui/wear/AiAbout.kt）——
    //   以前是把 MIMUX 的白卡片塞进 aiColors 里，和这套"深色 + 紫强调"的语言不搭。
    //   长按版本条 → a.openDev()。
    AAboutContent(a) { a.openDev() }
}

@Composable
private fun WDiag(a: MainActivity, back: () -> Unit) {
    var report by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    WPage(title = "诊断", onBack = back, subtitle = "注入 · 无障碍 · 状态") {
        WButton("采集状态") {
            msg = "采集中…"
            Root.exec(
                "echo '--- root ---'; id; " +
                        "echo '--- 模块 ---'; pm path com.mimu.ui.pro; " +
                        "echo '--- 注入 ---'; logcat -d -t 6000 2>/dev/null | grep -aE 'MIMUPro|MIMUX2|Failed to instantiate' | tail -12; " +
                        "echo '--- 无障碍 ---'; settings get secure ${A11yCfg.K_SERVICES}; " +
                        "settings get secure ${A11yCfg.K_ENABLED}; " +
                        "echo '--- 抓栈 ---'; cat ${A11yCfg.F_TRACE} 2>/dev/null",
                dedupKey = "wear:diag"
            ) { out ->
                report = out
                msg = "完成"
            }
        }
        if (msg.isNotBlank()) WHint(msg)
        if (report.isNotBlank()) WHint(report.take(1400))
        WHint("和命令行 tools/diag.sh 采的是同一批数据。")
    }
}

@Composable
private fun WTool(route: String, back: () -> Unit) {
    val title = when (route) {
        "console" -> "root 控制台"
        "cast" -> "无线投屏"
        "timer" -> "秒表 / 倒计时"
        else -> "功能"
    }
    WPage(title = title, onBack = back) {
        WHint("这个功能需要表单或命令行输入，手表屏上不适合；切到 MIMUX 界面使用完整版本。")
        Spacer(Modifier.height(10.dp))
        WButton("返回", primary = false) { back() }
    }
}
// =====================================================================
//  市场
// =====================================================================

@Composable
private fun AMarket(a: MainActivity, back: () -> Unit) {
    var items by remember { mutableStateOf(Market.load(a)) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var activeId by remember { mutableStateOf("") }
    var pct by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val srcName = when (Market.source(a)) {
        Market.SRC_GITHUB -> "GitHub 官方"
        Market.SRC_MIRROR -> "镜像加速"
        else -> "自定义"
    }

    fun download(it: MarketItem) {
        activeId = it.id
        pct = 0
        msg = "下载中…"
        Market.download(
            a, it,
            onProgress = { p -> pct = p },
            onDone = { file, err ->
                activeId = ""
                if (file == null) {
                    msg = err ?: "下载失败"
                } else {
                    msg = "安装中…"
                    Market.install(a, file) { ok, m -> msg = if (ok) "已安装：${it.name}" else m }
                }
            }
        )
    }

    fun start(item: MarketItem) {
        if (item.type != "apk") {
            try {
                a.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(item.url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (t: Throwable) {
                msg = "打不开：${t.message}"
            }
            return
        }
        if (item.url.isBlank()) {
            msg = "这一条没有下载地址"
            return
        }
        if (Lanzou.looksLikeLanzou(item.url)) {
            activeId = item.id
            msg = "解析蓝奏云直链…"
            scope.launch(Dispatchers.IO) {
                val r = Lanzou.resolve(item.url)
                withContext(Dispatchers.Main) {
                    if (!r.ok) {
                        activeId = ""
                        msg = "解析失败：${r.msg}"
                    } else {
                        download(item.copy(url = r.direct))
                    }
                }
            }
        } else {
            download(item)
        }
    }

    WPage("市场", "$srcName · ${items.size} 项", back) {
        WCard {
            WRow(
                title = "刷新清单",
                icon = Icons.Rounded.Cloud,
                tint = WC.accent,
                sub = if (busy) "拉取中…" else "从当前数据源重新拉取",
                onClick = {
                    busy = true
                    msg = "拉取中…"
                    Market.refresh(a) { _, m, list ->
                        busy = false
                        msg = m
                        items = list
                    }
                }
            )
        }
        if (msg.isNotBlank()) WHint(msg)

        WSection("条目")
        if (items.isEmpty()) {
            WHint("清单是空的。切到 MIMUX 界面的「市场」配好后台地址再来刷新。")
        }
        items.forEach { item ->
            WCard(Modifier.padding(bottom = 8.dp)) {
                WRow(
                    title = item.name,
                    icon = Icons.Rounded.Menu,
                    tint = WC.accent,
                    sub = when {
                        activeId == item.id -> "下载中 $pct%"
                        item.summary.isNotBlank() -> item.summary
                        else -> item.category
                    },
                    value = if (activeId == item.id) null else if (item.type == "apk") "安装" else "打开",
                    onClick = { if (activeId.isBlank()) start(item) }
                )
            }
        }
        WHint("数据源在市场页配置：GitHub 官方 / 镜像加速 / 自定义地址三选一。")
    }
}

/** 路由 → 静态标题：直接用 Catalog，分类页 / 功能页都能拿到名字。 */
private fun aiTitleOf(route: String): String = Catalog.titleOf(route)


// =====================================================================
//  复用 MIMUX 内容的页面（快充加速 / iOS 动效）
//  实现只有一份，这里套 AI 版的深色 + 紫色强调色。
// =====================================================================

/** 快充加速。 */
@Composable
private fun AChargeBoost(a: MainActivity, back: () -> Unit) {
    MiuixTheme(colors = aiColors()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp)
        ) {
            ChargeBoostContent(a)
        }
    }
}

/** iOS 动效模块的安装 / 卸载。 */


// ═════════════════════════════════════════════════════════════════════
//  AI 风格浅色主题支持（2026-11-27 新增）
// ═════════════════════════════════════════════════════════════════════
//
//  需求：AI 风格保留，并增加浅色。
//  原来 AI 风格写死了深色渐变 + watchColors(true)；
//  现在统一走下面两个函数，由 persist.mimupro.ai_light 决定。
//  开关入口在「设置 → 外观」。

/**
 * 读浅色开关。
 *
 * ★ 2026-11-28：改读 [AiTheme.light] ——
 *   以前这里是直接反射读系统属性，**不是 Compose 状态**：
 *   拨开关时界面不会重组，要等别的原因触发重组才变色（"拨了没反应"）。
 *   AiTheme 里既有属性落盘、又有 mutableState，读它就自动订阅。
 */
private fun aiLightOn(): Boolean = AiTheme.light

/** AI 风格的配色：深色用 watchColors(true)，浅色用 watchColorsLight()，强调色统一紫色。 */
@Composable
private fun aiColors(): top.yukonga.miuix.kmp.theme.Colors =
    if (aiLightOn()) {
        com.mimu.ui.pro.ui.watch.watchColorsLight().copy(primary = Color(0xFFBF5AF2))
    } else {
        com.mimu.ui.pro.ui.watch.watchColors(true).copy(primary = Color(0xFFBF5AF2))
    }

/** AI 风格的背景渐变：深色深蓝→黑，浅色近白→浅灰蓝。 */
@Composable
private fun aiBackground(): Brush =
    if (aiLightOn()) {
        Brush.verticalGradient(
            0f to Color(0xFFF7F9FC),
            0.35f to Color(0xFFEFF3FA),
            1f to Color(0xFFE8EEF7)
        )
    } else {
        Brush.verticalGradient(
            0f to Color(0xFF0D1526),
            0.35f to Color(0xFF070B13),
            1f to Color(0xFF000000)
        )
    }
