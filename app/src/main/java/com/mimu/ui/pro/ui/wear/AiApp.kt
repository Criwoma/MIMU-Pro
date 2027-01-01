package com.mimu.ui.pro.ui.wear

import androidx.activity.compose.BackHandler
import com.mimu.ui.pro.ui.rememberAppNavigation
import com.mimu.ui.pro.ui.applyAiRoute
import com.mimu.ui.pro.ui.AnnouncementCenterScreen
import com.mimu.ui.pro.ui.MARKET_SUBMIT_ROUTE
import com.mimu.ui.pro.ui.MARKET_MINE_ROUTE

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
import com.mimu.ui.pro.ui.GlassState
import com.mimu.ui.pro.hook.glass.AppGlass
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
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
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
import com.mimu.ui.pro.core.AppIconMode
import com.mimu.ui.pro.core.AppearancePrefs
import com.mimu.ui.pro.core.EyeCare
import com.mimu.ui.pro.core.IconSwitcher
import com.mimu.ui.pro.core.IslandCfg
import com.mimu.ui.pro.core.IslandSettings
import com.mimu.ui.pro.core.PerfEngine
import com.mimu.ui.pro.core.PerfSafety
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.SettingsSearch
import com.mimu.ui.pro.core.Sidebar
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.TestNotiReceiver
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.core.Weather
import com.mimu.ui.pro.ui.design.LiquidLook
import com.mimu.ui.pro.ui.watch.WatchThemeMode
import com.mimu.ui.pro.ui.watch.WatchThemePref
import com.mimu.ui.pro.core.market.Lanzou
import com.mimu.ui.pro.core.market.Market
import com.mimu.ui.pro.core.market.MarketItem
import com.mimu.ui.pro.ui.MarketMineScreen
import com.mimu.ui.pro.ui.MarketSubmitScreen
import com.mimu.ui.pro.ui.ChargeBoostContent
import com.mimu.ui.pro.ui.SettingsSearchScreen
import com.mimu.ui.pro.ui.WalkStepsScreen
import com.mimu.ui.pro.ui.ExperimentalScreen
import com.mimu.ui.pro.ui.SystemUiEnhanceScreen
import com.mimu.ui.pro.ui.ROUTE_SYSTEMUI_ENHANCE
import com.mimu.ui.pro.ui.SafetyScreen
import com.mimu.ui.pro.ui.UiTransitions
import com.mimu.ui.pro.ui.UiMotion
import com.mimu.ui.pro.ui.AppIconPickerGrid
import com.mimu.ui.pro.ui.HardConfirmDialog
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.ui.design.qyinLiquidGlass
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
    // ★ 2026-12-06：AI 版改成**默认浅色**（深色仍可在「外观」里选，选项没删）。
    //   必须在读 AiTheme / aiBackground() 之前跑一次：这样第一帧就是浅色，
    //   不会出现"先黑一下再变白"的闪跳。它只处理"从来没设置过"的情况，
    //   用户明确选过的深色不会被它改回去（见 AiThemeDefault 的注释）。
    remember { AiThemeDefault.ensureLight(a) }
    val groups = Catalog.groups
    val navigation = rememberAppNavigation(initialRoute)
    val tab = navigation.tab
    val route = navigation.route
    val back: () -> Unit = { navigation.back() }
    BackHandler(route.isNotEmpty(), onBack = back)
    val cur = groups[tab.coerceIn(0, groups.lastIndex)]

    // ★ 2026-11-28：开发者选项浮层发来的跳转请求（它改不了这里的 route）。
    val navReq = a.navRequest.value
    LaunchedEffect(navReq) {
        val req = navReq ?: return@LaunchedEffect
        if (req.route.isNotEmpty()) applyAiRoute(navigation, req.route)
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
                    fromSub || toSub -> UiTransitions.page(navigation.forward)
                    // 2026-12-04：AI 版自己的 tab 转场（带轻微推拉），与其他两套区分开
                    else -> UiTransitions.tabBouncy()
                }
            },
            label = "aiNav",
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) { key ->
            if (key.startsWith("tab:")) {
                 val contentTab = key.removePrefix("tab:").toIntOrNull() ?: 0
                 val cur = groups[contentTab.coerceIn(0, groups.lastIndex)]
                // 外观分类直接进入完整外观页；其他分类按功能清单渲染
                if (cur.key == "look") WAppearance(a, {}) { navigation.open(it) }
                else AiCatPage(a, cur, showBadges = contentTab == 0) { navigation.open(it) }
            } else {
                when (key) {
                    "appearance" -> WAppearance(a, back) { navigation.open(it) }
                    "island" -> WIsland(a, back)
                    "perf" -> WPerf(a, back)
                    "sidebar" -> WSidebar(a, back)
                    "eyecare" -> WEyeCare(a, back)
                    "weather" -> WWeather(a, back)
                    "about" -> WAbout(a, back)
                    "diag" -> WDiag(a, back)
                    "market" -> AMarket(a, back) { navigation.open(it) }
                     MARKET_SUBMIT_ROUTE -> MiuixTheme(colors = aiColors()) { MarketSubmitScreen(a, back) }
                     MARKET_MINE_ROUTE -> MiuixTheme(colors = aiColors()) { MarketMineScreen(a, back) }
                    // 2026-11-20 新增：设置捷径 / 应用更新（复用 MIMUX 实现）
                    "shortcut" -> WShortcut(a, back)
                    "mood" -> WMood(a, back)
                    "announcements" -> AnnouncementCenterScreen(a)
                    // 补齐的六个（之前 AI 版直接落到 WTool 占位页）
// Shared screens use one restrained motion system.
                    //   （见文件末尾那两个包装），只是 `when` 里忘了接，
                    //   于是点进去落到 WTool 的"这个页面还没做"占位页 ——
                    //   功能在、路不通，是比功能缺失更难发现的一种残缺。
                    "chargeboost" -> AChargeBoost(a, back)
                    // ★ 2026-12-06：这三条以前都落到 WTool 占位页（只说明"需要表单输入，
                    //   切到 MIMUX 去用"）—— 入口留着、功能被拿走，是最容易被当成"残废版"的地方。
                    //   现在三条各自是真页面，全部按钮操作，不弹键盘：
                    //     console → 预置动作 + 可滚输出（AiTools.AConsole）
                    //     cast    → MediaRouter 路由 + WFD 设备，点连接/断开（AiTools.ACast）
                    //     timer   → 秒表 + 倒计时（AiTools.ATimer）
                    //   注意 Catalog 里这一项的路由名是 "root-console"（"console" 是旧名），
                    //   之前两个都没接住，于是点「Root 控制台」也掉进占位页 —— 一并接上。
                    "console", "root-console" -> AConsole(a, back)
                    "cast" -> ACast(a, back)
                    "torch" -> ATorch(a, back)
                    "timer" -> ATimer(a, back)
                    // ★ 2026-12-06：主题两页 + 使用向导。
                    //   插件入口已从功能清单撤下，路由一并撤掉：留着只会落到占位页，
                    //   看起来像"这个界面还没做"。
                    "theme-center" -> AThemeCenter(a, back) { navigation.open(it) }
                    "theme-maker" -> AThemeMaker(a, back)
                    // ★ 2026-12-20：安全性 → SystemUI 异常监控与三级保底
                    "safety" -> SafetyScreen(a)
                    // ★ 2026-12-18：设置 → 实验性 合集页（内含步数改写）
                    "experimental" -> ExperimentalScreen(a) { navigation.open(it) }
                    ROUTE_SYSTEMUI_ENHANCE -> SystemUiEnhanceScreen(a)
                    "walk-steps" -> WalkStepsScreen(a)
                    "settings-search" -> SettingsSearchScreen(a)
                    "perm-sheet" -> com.mimu.ui.pro.ui.PermSheetScreen(a)
                    "guide" -> GuideV2AiScreen(a) {
                        com.mimu.ui.pro.core.OnboardingV2.markDone(a)
                        navigation.root()
                    }
                    else -> WTool(key, back)
                }
            }
        }
        // 功能子页隐藏底栏，避免误触（和 MIMUX 的规则保持一致）
        if (route.isEmpty()) {
            AiDock(tab) { navigation.selectTab(it) }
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
    val ctx = LocalContext.current
    // 2026-12-31：悬浮底栏 / MIMUX 官方控件仅在 MIMUX 风格生效；AI 风格底栏保持自己的固定布局，不再读取悬浮底栏偏好。
    val liquid = remember(GlassState.version) { LiquidLook.isOn(ctx) }
    val isFloating = false
    // 底栏底色跟随明暗（浅色主题下写死白会"白底画白框"，底栏直接消失）
    val dockBg = if (AiTheme.light) Color(0xFFF1F4FA) else Color.White.copy(alpha = 0.06f)
    val dockBorder = if (AiTheme.light) Color(0x14202838) else Color.White.copy(alpha = 0.10f)

    Box(
        Modifier
            .fillMaxWidth()
            .padding(
                start = if (isFloating) 16.dp else 8.dp,
                end = if (isFloating) 16.dp else 8.dp,
                top = if (isFloating) 8.dp else 6.dp,
                bottom = if (isFloating) 8.dp else 6.dp
            )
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
                .shadow(
                    elevation = if (isFloating && !liquid) 8.dp else 0.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.12f),
                    spotColor = Color.Black.copy(alpha = 0.22f)
                )
                .clip(shape)
                .then(
                    if (liquid) {
                        Modifier.qyinLiquidGlass(dockBg, 0.24f, shape)
                    } else {
                        Modifier.background(dockBg).border(1.dp, dockBorder, shape)
                    }
                )
                .padding(horizontal = 4.dp, vertical = 5.dp)
        ) {
            val n = groups.size.coerceAtLeast(1)
            val segW = maxWidth / n

            // ★ 2026-12-04 Apple 风格重做：分段控件式指示器。
            //   原来是「每项自己一块淡底」，切换时各自淡入淡出 —— 读起来像 5 个独立开关，
// Shared screens use one restrained motion system.
            //   位移本身承载了"从哪到哪"的信息，所以这里改成单块 + 弹簧位移。
            //   damping 用 0.80：落位时有一点点回弹，正是分段控件的手感；
            //   用 SPRING_DAMPING_STILL(1.0) 会显得死板。
            val targetX = segW * tab
            val x by animateDpAsState(
                targetValue = targetX,
                animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.STANDARD_MS.toInt()),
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
            // 概览徽标：一眼看到「现在是性能档 X · 灵动岛开」
            val mode = remember { PerfEngine.readMode(a) }
            val island = remember { p.getBoolean("island_on", true) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WBadge(PerfEngine.MODE_NAME[mode], WC.green)
                if (island) WBadge("灵动岛", WC.accent)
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
            // ★ 2026-12-20：安全性入口（Catalog 未登记，AI 版在设置分类末尾补一行）
            if (g.key == "settings") {
                WDivider()
                WRow(
                    title = "异常监控",
                    icon = Icons.Rounded.Info,
                    tint = WC.accent,
                    sub = "系统界面异常时逐级保底 · 可一键恢复",
                    showChevron = true,
                    onClick = { go("safety") }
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

        if (showBadges) {
            // ★ 2026-12-06：秒表 / 倒计时在 11-29 从 Catalog 上撤下来了（当时它是占位页，
            //   留着等于"点进去看一句说明"）。现在它是真页面（AiTools.ATimer），
            //   但功能清单里没有它的位置 —— 不给入口就又变成"功能在、路不通"。
            //   所以在系统增强页尾部补一行，不占底栏格子。
            WSection("本机小工具")
            WCard {
                WRow(
                    title = "秒表 / 倒计时",
                    icon = Icons.Rounded.Timer,
                    tint = WC.orange,
                    sub = "开始 / 暂停 / 复位 · 1/3/5/10 分钟预设",
                    showChevron = true,
                    onClick = { go("timer") }
                )
            }
        }

// Shared screens use one restrained motion system.
        // 不是像素复制；写一行字说明出处，省掉一轮"你这是照抄吧"的解释。
        WM3Note("界面参考 iOS 设计原则")
    }
}

// =====================================================================
//  外观
// =====================================================================

@Composable
private fun WAppearance(a: MainActivity, back: () -> Unit, go: (String) -> Unit = {}) {
    val cur = a.uiStyleState.value
    var aiLight by remember { mutableStateOf(AiTheme.light) }
    var watchTheme by remember { mutableStateOf(WatchThemePref.read(a)) }
    var appIconMode by remember { mutableStateOf(IconSwitcher.mode(a)) }
    var showIconPicker by remember { mutableStateOf(false) }

    WPage(title = "外观", onBack = back) {
        WCard {
            UiStyle.values().forEachIndexed { i, style ->
                if (i > 0) WDivider()
                WSwitchRow(
                    title = style.label,
                    icon = when (style) {
                        UiStyle.WATCH -> Icons.Rounded.Settings
                        UiStyle.AI -> Icons.Rounded.PlayArrow
                        UiStyle.MIUIX -> Icons.Rounded.Palette
                    },
                    tint = when (style) {
                        UiStyle.WATCH -> WC.purple
                        UiStyle.AI -> WC.pink
                        UiStyle.MIUIX -> WC.accent
                    },
                    sub = style.blurb,
                    checked = cur == style
                ) { v ->
                    if (v) a.setUiStyle(style)
                }
            }
        }

        // 2026-12-31：液态外观已隐藏并移入开发者选项；悬浮底栏与 MIMUX 官方控件仅在 MIMUX 风格提供。
        WSection("应用图标")
        WCard {
            WRow(
                title = "应用图标",
                icon = Icons.Rounded.Settings,
                tint = WC.accent,
                sub = "当前：${appIconMode.label} · 点开选择（自动 / 三个风格图标）",
                showChevron = true,
                onClick = { showIconPicker = !showIconPicker }
            )
        }
        if (showIconPicker) {
            AppIconPickerGrid(
                current = appIconMode,
                currentStyle = cur,
                onPick = { m ->
                    appIconMode = m
                    IconSwitcher.setMode(a, m)
                },
                cardColor = WC.cardHi,
                textColor = WC.text,
                subColor = WC.sub,
                accent = WC.accent,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        if (cur == UiStyle.AI) {
            WSection("AI 版配色")
            WCard {
                WSwitchRow(
                    title = "浅色主题",
                    icon = Icons.Rounded.Visibility,
                    tint = WC.teal,
                    sub = if (aiLight) "浅色底 + 深色字（默认）" else "深色底",
                    checked = aiLight
                ) { v ->
                    aiLight = v
                    AiTheme.set(v)
                    AiThemeDefault.remember(a, v)
                }
            }
        }

        if (cur == UiStyle.WATCH) {
            WSection("手表版主题")
            WCard {
                WatchThemeMode.values().forEachIndexed { i, m ->
                    if (i > 0) WDivider()
                    WSwitchRow(
                        title = m.label,
                        icon = Icons.Rounded.Visibility,
                        tint = WC.purple,
                        sub = when (m) {
                            WatchThemeMode.SYSTEM -> "跟着系统的深色设置走"
                            WatchThemeMode.LIGHT -> "冷白底 · 白天/户外更清楚"
                            WatchThemeMode.DARK -> "OLED 真黑 · 手表默认，最省电"
                        },
                        checked = watchTheme == m
                    ) { v ->
                        if (v) {
                            watchTheme = m
                            WatchThemePref.write(a, m)
                        }
                    }
                }
            }
        }

        WSection("护眼")
        WCard {
            WRow(
                title = "护眼模式",
                icon = Icons.Rounded.Visibility,
                tint = WC.yellow,
                sub = "琥珀遮罩 · 降蓝光 · 可调强度",
                showChevron = true,
                onClick = { go("eyecare") }
            )
        }
    }
}

// =====================================================================
// =====================================================================
//  灵动岛
// =====================================================================

@Composable
private fun WIsland(a: MainActivity, back: () -> Unit) {
    val p = a.prefs()
    var on by remember { mutableStateOf(p.getBoolean("island_on", true)) }
    fun propOn(key: String, def: Boolean): Boolean = runCatching {
        val cl = Class.forName("android.os.SystemProperties")
        val raw = cl.getMethod("get", String::class.java, String::class.java)
            .invoke(null, key, if (def) "1" else "0") as? String
        (raw ?: if (def) "1" else "0") == "1"
    }.getOrDefault(def)
    var autoDismiss by remember {
        mutableStateOf(propOn("persist.mimupro.island_auto_dismiss", true))
    }
    var swipeDel by remember {
        mutableStateOf(propOn("persist.mimupro.island_swipe_delete", false))
    }
    var hideFg by remember { mutableStateOf(propOn(IslandCfg.P_HIDE_FG, true)) }
    var light by remember { mutableStateOf(propOn(IslandCfg.P_LIGHT, false)) }
    var qyin by remember { mutableStateOf(propOn(IslandCfg.P_QYIN, false)) }
    var excluded by remember { mutableStateOf(IslandSettings.excluded(a)) }
    val excludeApps = remember { IslandSettings.launchableApps(a) }

    fun saveIslandBool(prefKey: String, propKey: String, v: Boolean) {
        p.edit().putBoolean(prefKey, v).apply()
        Root.setProp(propKey, if (v) 1 else 0)
    }

    fun persist() {
        p.edit().putBoolean("island_on", on).apply()
        Root.setProp(IslandCfg.P_ON, if (on) 1 else 0)
    }

    WPage(title = "灵动岛", onBack = back, subtitle = if (on) "已启用" else "已关闭") {
        WCard {
            WSwitchRow("有通知 / 相机时弹出", Icons.Rounded.Notifications, WC.accent, checked = on) {
                on = it; persist()
            }
            WSwitchRow("打开普通通知后自动消失", Icons.Rounded.Notifications, WC.accent, checked = autoDismiss) {
                autoDismiss = it
                saveIslandBool("island_auto_dismiss", "persist.mimupro.island_auto_dismiss", it)
            }
            WSwitchRow("对应应用内不显示它的灵动岛", Icons.Rounded.Notifications, WC.accent, checked = hideFg) {
                hideFg = it
                saveIslandBool("island_hide_fg", IslandCfg.P_HIDE_FG, it)
            }
            WSwitchRow("灵动岛浅色", Icons.Rounded.Visibility, WC.accent, checked = light) {
                light = it
                saveIslandBool("island_light", IslandCfg.P_LIGHT, it)
            }
            WSwitchRow("青音液态玻璃", Icons.Rounded.Visibility, WC.accent, checked = qyin) {
                qyin = it
                saveIslandBool("island_qyin", IslandCfg.P_QYIN, it)
            }
            WSwitchRow("侧滑删除通知", Icons.Rounded.Notifications, WC.accent, checked = swipeDel) {
                swipeDel = it
                saveIslandBool("island_swipe_delete", "persist.mimupro.island_swipe_delete", it)
            }
        }
        WSection("应用排除")
        WHint("被勾选排除的应用永不显示灵动岛（通知 / 媒体 / 外部卡片）。")
        WCard {
            excludeApps.forEachIndexed { i, (pkg, label) ->
                if (i > 0) WDivider()
                WSwitchRow(label, Icons.Rounded.Notifications, WC.accent, sub = pkg, checked = excluded.contains(pkg)) { v ->
                    val next = if (v) excluded + pkg else excluded - pkg
                    excluded = next
                    IslandSettings.setExcluded(a, next)
                }
            }
        }
        WHint("灵动岛已整体重写：苹果形态、半透明实时模糊；有消息才弹出，相机调用时亮黄点。旧版外观自定义暂时隐藏。")

        WSection("验证")
        AiCapsule("发送 3 条通知") {
            repeat(3) { i ->
                a.sendBroadcast(
                    Intent(TestNotiReceiver.ACTION)
                        .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                        .putExtra("t", "灵动岛通知 ${i + 1}")
                        .putExtra("c", "第 ${i + 1} 条 · 灵动岛")
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        AiCapsule("清除通知", primary = false) {
            a.sendBroadcast(
                Intent(TestNotiReceiver.ACTION_CLEAR)
                    .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
            )
        }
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
    var alertOn by remember { mutableStateOf(PerfSafety.alertEnabled(a)) }
    var confirmAlertOff by remember { mutableStateOf(false) }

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
        WSection("安全")
        WCard {
            WSwitchRow(
                title = "安全提醒",
                icon = Icons.Rounded.Bolt,
                tint = WC.orange,
                sub = if (alertOn) "已开启 · 持续满 5 秒电流/电压大幅波动才提醒" else "已关闭 · 不再显示任何故障安全提醒",
                checked = alertOn
            ) { v ->
                if (v) {
                    alertOn = true
                    PerfSafety.setAlertEnabled(a, true)
                } else {
                    confirmAlertOff = true
                }
            }
        }
        WHint("高性能档允许 CPU 峰值 1.6 GHz，由 interactive 调度器按负载升降；节能 / 均衡档四核全程在线。")
    }

    if (confirmAlertOff) {
        HardConfirmDialog(
            title = "关闭安全提醒？",
            message = "关闭后，将不再显示电池电流/电压异常及「设备可能即将故障」等安全提醒。若设备持续处于异常状态，可能因过热、电压异常或硬件故障而损坏，相关风险需由你自行承担。",
            confirmLabel = "确认关闭",
            onCancel = { confirmAlertOff = false },
            onConfirm = {
                confirmAlertOff = false
                alertOn = false
                PerfSafety.setAlertEnabled(a, false)
            }
        )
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
        AiCapsule(if (loading) "刷新中…" else "刷新") {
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

    WPage(title = "诊断", onBack = back, subtitle = "Root · 运行状态") {
        AiCapsule("采集状态") {
            msg = "采集中…"
            Root.exec(
                "echo '--- root ---'; id; " +
                        "echo '--- 模块 ---'; pm path com.mimu.ui.pro; " +
                        "echo '--- 模块 ---'; logcat -d -t 6000 2>/dev/null | grep -aE 'MIMUPro|MIMUX2|Failed to instantiate' | tail -12",
                dedupKey = "wear:diag"
            ) { out ->
                report = out
                msg = "完成"
            }
        }
        if (msg.isNotBlank()) WHint(msg)
        if (report.isNotBlank()) WHint(report.take(1400))
        WHint("采集内容与命令行诊断脚本一致。")
    }
}

/**
 * 兜底页：只剩「清单里有、这个界面还没做」的路由（例如 plugin-center）。
 *
 * ★ 2026-12-06 之前这页还兼了 console / cast / timer 三条路由，文案是
 *   "这个功能需要表单或命令行输入，手表屏上不适合" —— 那等于把功能拿走了。
 *   三者现在都是真页面（AiTools.kt），所以这里也把那句不再成立的话删掉。
 */
@Composable
private fun WTool(route: String, back: () -> Unit) {
    WPage(title = aiTitleOf(route), onBack = back) {
        WHint("这一页在 AI 界面里还没接上；同一个功能在 MIMUX 界面里是完整的。")
        Spacer(Modifier.height(10.dp))
        AiCapsule("返回", primary = false) { back() }
    }
}
// =====================================================================
//  市场
// =====================================================================

@Composable
private fun AMarket(a: MainActivity, back: () -> Unit, onOpen: (String) -> Unit) {
    var source by remember { mutableStateOf(Market.source(a)) }
    var items by remember { mutableStateOf(Market.load(a)) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var activeId by remember { mutableStateOf("") }
    var pct by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf("全部") }
    var shownAll by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val srcName = when (source) {
        Market.SRC_CUSTOM -> "自定义地址"
        else -> "官方源 · Cloudflare"
    }

    fun refresh() {
        if (busy) return
        busy = true
        msg = "拉取中…"
        Market.refresh(a) { _, m, list ->
            busy = false
            msg = m
            items = list
        }
    }

    // 进页面自动拉一次：只读缓存的话，清单更新了也看不见
    LaunchedEffect(Unit) { refresh() }

    fun pickSource(s: Int) {
        source = s
        if (s == Market.SRC_CUSTOM && Market.remoteUrl(a).isBlank()) {
            msg = "自定义地址是空的，先到 MIMUX 的市场页里填一个地址"
        } else {
            Market.setSource(a, s, Market.remoteUrl(a))
            refresh()
        }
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

    val cats = remember(items) {
        listOf("全部") + items.map { it.category }.filter { it.isNotBlank() }.distinct().take(3)
    }
    val shown = if (filter == "全部") items else items.filter { it.category == filter }

    WPage("市场", "$srcName · ${items.size} 项", back) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiCapsule(
                text = if (busy) "刷新中…" else "刷新清单",
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !busy
            ) { refresh() }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiCapsule("提交到市场", Modifier.weight(1f), primary = true) { onOpen(MARKET_SUBMIT_ROUTE) }
            AiCapsule("我的投稿", Modifier.weight(1f), primary = false) { onOpen(MARKET_MINE_ROUTE) }
        }
        Spacer(Modifier.height(8.dp))

        if (cats.size > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                cats.forEach { c ->
                    AiCapsule(
                        text = c,
                        modifier = Modifier.weight(1f),
                        primary = filter == c
                    ) { filter = c }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (msg.isNotBlank()) WHint(msg)

        WSection("条目")
        if (shown.isEmpty() && !busy) {
            WHint("清单是空的。换个数据源，或点上面的刷新。")
        }
        (if (shownAll) shown else shown.take(40)).forEach { item ->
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
                    value = when {
                        activeId == item.id -> null
                        item.type == "apk" -> "安装"
                        else -> "打开"
                    },
                    onClick = { if (activeId.isBlank()) start(item) }
                )
            }
        }
        if (!shownAll && shown.size > 40) {
            AiCapsule("显示更多（还有 ${shown.size - 40} 项）", primary = false) { shownAll = true }
            Spacer(Modifier.height(8.dp))
        }

        WSection("数据源")
        listOf(
            // ★ 2026-12-18：市场改由 Cloudflare Worker + KV 承载，GitHub 镜像项已随源仓移除
            Triple(Market.SRC_GITHUB, "官方源 · Cloudflare", "Cloudflare + KV 托管，清单与安装包一体"),
            Triple(Market.SRC_CUSTOM, "自定义地址", Market.remoteUrl(a).ifBlank { "还没填地址" })
        ).forEach { (s, name, tip) ->
            WCard(Modifier.padding(bottom = 6.dp)) {
                WRow(
                    title = name,
                    icon = Icons.Rounded.Cloud,
                    tint = if (source == s) WC.accent else WC.sub,
                    sub = tip,
                    value = if (source == s) "当前" else null,
                    onClick = { pickSource(s) }
                )
            }
        }
        WHint("应用条目点一下直接下载并安装；网页条目交给浏览器打开。上传后会先进行审核，通过后才会出现在清单里。")
    }
}

/** 路由 → 静态标题：直接用 Catalog，分类页 / 功能页都能拿到名字。 */
private fun aiTitleOf(route: String): String =
    when (route) {
        "safety" -> "安全性"
        ROUTE_SYSTEMUI_ENHANCE -> "SystemUI 增强"
        else -> Catalog.titleOf(route)
    }


// =====================================================================
// Shared screens use one restrained motion system.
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

/** 动态壁纸已删除。 */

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
