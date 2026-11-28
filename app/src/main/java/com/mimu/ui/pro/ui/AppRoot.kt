package com.mimu.ui.pro.ui

import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.onGloballyPositioned
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.BuildConfig
import com.mimu.ui.pro.core.PerfEngine
import com.mimu.ui.pro.core.ChargeInfo

import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.Sidebar
import com.mimu.ui.pro.core.TestNotiReceiver
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.animation.AnimatedContent
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.ui.watch.WatchThemeMode
import com.mimu.ui.pro.ui.watch.WatchThemePref
import com.mimu.ui.pro.ui.design.Hx
import com.mimu.ui.pro.ui.design.HxPage
import com.mimu.ui.pro.ui.design.HxRow
import com.mimu.ui.pro.ui.design.HxSwitch
import com.mimu.ui.pro.ui.watch.LocalWatch
import androidx.compose.ui.graphics.Brush

/**
 * AppRoot —— 整个界面唯一的 Compose 入口。
 *
 * 布局全部用 miuix 官方组件：TopAppBar（大标题）+ 内容 + NavigationBar。
 * 底栏三种形态（设置 → 底栏）：
 *   · 标准      NavigationBar（通栏 + 图标 + 文字）
 *   · 悬浮      FloatingNavigationBar（圆角胶囊 + 官方纯净图标）
 *   · 悬浮增强  同一官方容器，但 item 换成「图标 + 文字」
 *
 * 子页面用 route 字符串做一级路由，进入后顶栏出现返回箭头、底栏隐藏。
 *
 * ★ 2026-11-14 改版（按用户要求）：底栏从「主页 / 性能 / 设置」三个杂项，
 *   改成**按分类分页**——底栏就是 Catalog 的 5 个分类，一分类一页，
 *   分类页里才是功能列表，点功能进功能子页。
 *   · 不再有「主页」把 5 个分类全平铺：那是用户明确否掉的形态；
 *   · 性能、软件设置不再是 tab：性能在「系统增强」分类里，设置走顶栏齿轮。
 */
private val DOCK_HEIGHT = 52.dp
private val DOCK_RESERVE = 100.dp

private const val KEY_FLOAT_DOCK = "floating_dock"

private const val R_WEBVIEW = "webview"
private const val R_SPOOF = "spoof"
private const val R_CONSOLE = "console"
private const val R_ANIM = "anim"
private const val R_EYECARE = "eyecare"
private const val R_CAST = "cast"
private const val R_SIDEBAR = "sidebar"
private const val R_ABOUT = "about"
private const val R_ISLAND = "island"
private const val R_A11Y = "a11y"
private const val R_DIAG = "diag"
private const val R_MARKET = "market"

/**
 * 开发者选项。
 *
 * ★ 2026-11-20 用户要求：**只能从「关于与诊断 → 长按版本号」进入**。
 *   这个页面里才放「市场与后台」—— 正常路径（应用分类 / 底栏）里没有它的入口，
 *   也就打不开。这么做的原因：市场会装包、连蓝奏云，
 *   属于开发期工具，不该出现在日常界面里。
 */
private const val R_DEV = "dev"

/**
 * 开发者选项的密码门。
 *
 * ★ 2026-11-20 用户要求：开发者选项要用密码进，密码 **1120**。
 *   所以长按版本号不再直接进 dev，而是先进这个只有"一个输入框 + 一个按钮"的页面。
 *
 * 为什么不做成系统 AlertDialog：
 *   184dp 宽的表盘上，系统弹窗要把键盘顶上来，剩下的可视区只有一条缝，
 *   输入框会被遮住一半。整页做一个输入界面反而最稳。
 *
 * 密码是硬编码常量（见 [DEV_PASSWORD]），不做"可改密码" ——
 * 那需要额外的存储与找回流程，对一个个人工具是负担。
 */
private const val R_DEV_GATE = "devgate"

/** 开发者选项密码。改这里就改密码。 */
/**
 * 开发者选项密码的 **SHA256 哈希**（2026-11-27 开源前改动）。
 *
 * ★ 为什么改成哈希：
 *   原先是明文常量 "1120"，开源后任何人翻源码就能进开发者选项 —— 锁形同虚设。
 *   现在只存哈希，输入密码时算一次 SHA256 比对即可。
 *
 * ⚠️ SHA256 是单向哈希，**不可逆、不能"解密"**：
 *   不是"存密文再解出来比"，而是"输入 → 算哈希 → 和这里存的哈希比"。
 *   效果等价（密码错就进不去），但仓库里不再出现明文。
 *
 * 对应明文由项目维护者保管，不写进代码。
 */
/** 计算字符串的 SHA256 十六进制（小写），用于开发者密码校验。 */
private fun sha256Hex(input: String): String = try {
    val md = java.security.MessageDigest.getInstance("SHA-256")
    md.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
} catch (_: Throwable) {
    ""
}

private const val DEV_PASSWORD_SHA256 =
    "829f00a11ddfdebb51b67a913981eddb7937c3f8f01f4140415a24ff1cc29609"

/** 开发者选项的总开关状态（落盘，退出 App 不丢）。 */
private const val DEV_UNLOCKED = "dev_unlocked"

/** 设置里的两个新页面（2026-11-20）。 */
private const val R_SHORTCUT = "shortcut"
private const val R_MOOD = "mood"
private const val R_UPDATE = "update"

// —— 从 tab 降级成子页的两个入口 ——
private const val R_PERF = "perf"
private const val R_CHARGE = "chargeboost"
private const val R_IOSMOTION = "iosmotion"
private const val R_SETTINGS = "settings"

// —— 手表本机功能 ——
private const val R_WEATHER = "weather"
private const val R_TORCH = "torch"
private const val R_TIMER = "timer"

private fun routeTitle(r: String): String = when (r) {
    R_PERF -> "性能选择"
    R_CHARGE -> "快充加速"
    R_IOSMOTION -> "iOS 动效"
    R_SETTINGS -> "软件设置"
    R_WEBVIEW -> "WebView 锁定"
    R_SPOOF -> "系统伪装"
    R_CONSOLE -> "root 控制台"
    R_ANIM -> "加载动画"
    R_EYECARE -> "护眼模式"
    R_CAST -> "无线投屏"
    R_SIDEBAR -> "侧边栏"
    R_ABOUT -> "关于与诊断"
    R_ISLAND -> "灵动通知"
    R_A11Y -> "无障碍守护"
    R_DIAG -> "诊断与测试"
    R_MARKET -> "市场与后台"
    R_DEV -> "开发者选项"
    R_DEV_GATE -> "需要密码"
    R_SHORTCUT -> "设置捷径"
    R_MOOD -> "情绪测量"
    R_UPDATE -> "应用更新"
    R_WEATHER -> "天气"
    R_TORCH -> "手电筒"
    R_TIMER -> "计时"
    else -> ""
}

/**
 * 根组件。
 *
 * ★ 2026-11-20：这里的加载层已经**搬走了**。
 *   原来 AppRoot 自己盖一层 1.1 秒的三环遮罩，造成三个问题：
 *     · 写死时长、而且不看 anim_on 开关（关了还是要等 1.1 秒）；
 *     · 只有 MIMUX 这棵树有，手表版 / AI 版冷启动直接白屏；
 *     · 无限循环的环 + 恰好 1.1 秒 = 永远看不到它转完，读起来像"卡住被掐掉"。
 *   现在统一由 `ui/LaunchGate.kt` 承担（MainActivity 里套在三棵树外面），
 *   AppRoot 只负责内容，不再叠任何遮罩。
 */
@Composable
fun AppRoot(a: MainActivity, initialRoute: String = "") {
    AppRootContent(a, initialRoute)
}

@Composable
private fun AppRootContent(a: MainActivity, initialRoute: String) {
    // 底栏 = Catalog 的分类（唯一事实来源）。tab 索引就是 groups 的下标。
    val groups = Catalog.groups
    var tab by remember { mutableStateOf(0) }
    var route by remember { mutableStateOf(initialRoute) }
    var floating by remember { mutableStateOf(a.prefs().getBoolean(KEY_FLOAT_DOCK, false)) }

    // ★ 2026-11-20：加了返回栈。
    //   以前只有一个 `route` 变量，返回一律 `route = ""` —— 深两层就丢路：
    //     设置 tab → 关于与诊断 → 开发者选项 → 返回 ⇒ 直接弹回设置 tab，
    //     关于页被吃掉了，用户得重新点一遍。
    //   现在 `route` 是当前页，栈里存「来路」，返回就是原路退一级。
    //   栈深只有 3~4（分类 / 功能 / 关于 / 开发者选项 / 市场），用 list 足够。
    val backStack = remember { mutableStateListOf<String>() }

    // ★ 开发者选项的解锁状态：**只在本次进程内有效**。
    //   刻意不落盘 —— App 冷启动后再进要重新输密码，
    //   否则"密码"就退化成了"第一次输一次，以后永远开着"，没有意义。
    // ★ 2026-11-22 用户要求：像 Android 一样，开发者选项一旦开启就**保持开启**，
    //   除非手动关掉。所以状态必须落盘，不能只放在 remember 里（那样退出 App 就重置）。
    var devUnlocked by remember {
        mutableStateOf(a.prefs().getBoolean(DEV_UNLOCKED, false))
    }

    fun navTo(target: String) {
        backStack.add(route)
        route = target
    }
    fun navBack() {
        route = if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex) else ""
    }

    val inSub = route.isNotEmpty()
    val cur = groups[tab.coerceIn(0, groups.lastIndex)]

    // ★ 覆盖式底栏：底栏不再是 Column 里的一项，而是浮在内容之上。
    //   只有这样，滚动内容才能从半透明玻璃底下穿过 —— 这才是「液态玻璃」的观感来源。
    //   各屏内容底部预留 DOCK_RESERVE，保证最后一项能完整滚出来。
    Box(
        Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background)
    ) {
    Column(Modifier.fillMaxSize()) {
        // ★ 标题栏：分类页显示分类名，子页显示功能名 + 返回箭头。
        // ★ 2026-11-20 用户要求：设置**回归底栏 tab**，
        //   所以右上角那个齿轮删掉了 —— 同一个目的地挂两个入口，
        //   用户会分不清「设置」和「分类页里的设置」有什么不一样。
        // ★ 手电筒页不画标题栏：整屏纯白才是灯，顶上留一条深色标题栏就废了。
        val showHeader = if (inSub) route != R_TORCH else true
        if (showHeader) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(LocalWatch.current.headerHeight)
                    // 圆角屏：左上角是弧面，标题必须往内收，否则贴角被裁
                    .padding(start = 30.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (inSub) {
                    Image(
                        painter = rememberVectorPainter(Icons.AutoMirrored.Filled.ArrowBack),
                        contentDescription = "返回",
                        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface),
                        modifier = Modifier
                            .size(30.dp)
                            .clickable { navBack() }
                            .padding(4.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                BasicText(
                    text = if (inSub) routeTitle(route) else cur.title,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                )
            }
        }

        Box(Modifier.weight(1f)) {
            val reduced = StylePref.reducedMotion(a)
            AnimatedContent(
                targetState = if (inSub) "sub:$route" else "tab:$tab",
                transitionSpec = {
                    val fromSub = initialState.startsWith("sub:")
                    val toSub = targetState.startsWith("sub:")
                    when {
                        !fromSub && toSub -> UiTransitions.page(true, reduced)
                        fromSub && !toSub -> UiTransitions.page(false, reduced)
                        else -> UiTransitions.tab(reduced)
                    }
                },
                modifier = Modifier.fillMaxSize(),
                label = "mimuxNav"
            ) { key ->
                    if (key.startsWith("sub:")) {
                        when (route) {
                        R_PERF -> PerfScreen(a)
                        R_CHARGE -> ChargeBoostScreen(a)
                        R_IOSMOTION -> IosMotionScreen(a)
                        R_SETTINGS -> SettingsScreen(
                            a = a,
                            floating = floating,
                            onFloatingChange = { v ->
                                floating = v
                                a.prefs().edit().putBoolean(KEY_FLOAT_DOCK, v).apply()
                            },
                            go = { navTo(it) }
                        )
                        R_WEBVIEW -> WebViewScreen(a)
                        R_SPOOF -> SpoofScreen(a)
                        R_CONSOLE -> ConsoleScreen(a)
                        R_ANIM -> LoadAnimScreen(a)
                        R_EYECARE -> EyeCareScreen(a)
                        R_CAST -> CastScreen(a)
                        R_SIDEBAR -> SidebarScreen(a)
                        R_ABOUT -> AboutScreen(a) {
                            // 长按版本条：已解锁就直接进，没解锁先过密码门
                            navTo(if (devUnlocked) R_DEV else R_DEV_GATE)
                        }
                        R_WEATHER -> WeatherScreen(a)
                        R_TORCH -> TorchScreen(a) { navBack() }
                        R_TIMER -> TimerScreen(a)
                        R_ISLAND -> IslandScreen(a)
                        R_A11Y -> A11yScreen(a)
                        R_DIAG -> DiagScreen(a)
                        R_MARKET -> MarketScreen(a)
                        // 开发者选项：长按版本号 → 密码门 → 才进得去
                        R_DEV_GATE -> DevUnlockScreen {
                            devUnlocked = true
                            a.prefs().edit().putBoolean(DEV_UNLOCKED, true).apply()
                            // 直接用 route 覆盖，不压栈 —— 解锁页不该留在返回路径里
                            route = R_DEV
                        }
                        R_DEV -> DevOptionsScreen(
                            a = a,
                            go = { navTo(it) },
                            onLock = {
                                // 手动关闭总开关：清掉落盘状态，并退回上一页。
                                // 下次想再进来必须重新输密码 —— 跟 Android 的行为一致。
                                devUnlocked = false
                                a.prefs().edit().putBoolean(DEV_UNLOCKED, false).apply()
                                navBack()
                            }
                        )
                        // 设置里的新页面
                        R_SHORTCUT -> SettingsShortcutScreen(a)
                        R_MOOD -> MoodScreen(a)
                        R_UPDATE -> UpdateScreen(a)
                        }
                    } else {
                        // ★ 2026-11-20：设置已经是一个独立 tab，但它不是「功能清单」，
                        //   所以不走 CategoryScreen，直接渲染完整设置页
                        //   （运行环境 / 外观 / 底栏 / 启动体验 / 关于与诊断 …）。
                        if (cur.key == "settings") {
                            SettingsScreen(
                                a = a,
                                floating = floating,
                                onFloatingChange = { v ->
                                    floating = v
                                    a.prefs().edit().putBoolean(KEY_FLOAT_DOCK, v).apply()
                                },
                                go = { navTo(it) }
                            )
                        } else {
                            CategoryScreen(
                                a = a,
                                group = cur,
                                // 状态卡只挂在第一个分类（系统增强）顶部：它是「本机现在怎么样」，
                                // 每个分类页都放一遍会把功能列表压到屏幕外。
                                showStatus = tab == 0,
                                go = { target ->
                                    when (target) {
                                        // 目录里叫 loadanim，MIMUX 这边的路由名历史遗留叫 anim
                                        "loadanim" -> navTo(R_ANIM)
                                        // 「界面风格」的实现在设置页里：不再开一个重复的子页，
                                        // 直接把底栏切到「设置」那一格
                                        "appearance" -> {
                                            val i = groups.indexOfFirst { it.key == "settings" }
                                            if (i >= 0) tab = i
                                        }
                                        // 其余功能一律按 route 原名进子页
                                        else -> navTo(target)
                                    }
                                }
                            )
                        }
                    }
                }
            // 手表版：内容滚到 Dock 前自然淡出（Wear / watchOS 的 scroll edge 处理）
            val fadeH = LocalWatch.current.edgeFade
            if (fadeH > 0.dp) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(fadeH)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, MiuixTheme.colorScheme.background)
                            )
                        )
                )
            }
        }

    }

    // 子页面隐藏底栏，避免误触
    if (!inSub) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            BottomBar(
                floating = floating,
                tab = tab,
                onTab = { tab = it }
            )
        }
    }
    }
}

/**
 * 底栏：**miuix 官方胶囊选项卡**（`TabRow`）。
 *
 * ★ 2026-11-15 重写（用户要求：「选项卡使用官方的胶囊选项卡」）：
 *   之前是自己拿 `NavigationBar` / `FloatingNavigationBar` 拼的「图标 + 文字」底栏 ——
 *   那是手机端导航栏的形态，在 184dp 宽的表盘上又挤又碎，和 HyperOS 的
 *   「分段控件」观感也对不上。现在直接用库里的 `TabRow`：
 *     · 一个圆角容器里排 N 个文字标签，选中项是一枚**会滑动的胶囊**（组件自带位移动画）；
 *     · 只放文字（Catalog 的 short 短名：系统/应用/外观/工具/关于），不叠图标 ——
 *       HyperOS 的分段控件就是这个样子，五个分类在 184dp 上也刚好排得开。
 *
 * ★ 两个形态（设置 → 底栏）保留，但含义改成「贴底 / 悬浮」：
 *   · 贴底：容器铺满、底色用 surface，顶部一条 1px 分隔线；
 *   · 悬浮：外面包一层 GlassSurface（28dp 圆角 + 半透明玻璃），四周内缩。
 *   `enhanced`（悬浮时给图标加文字）已经没有意义 —— TabRow 只吃文字标签，
 *   所以那个开关连同它的偏好键一起删掉了，不留一个点了没反应的死开关。
 */
@Composable
private fun BottomBar(
    floating: Boolean,
    tab: Int,
    onTab: (Int) -> Unit
) {
    // 标签取自 Catalog 的 short 短名：加分类只改 FeatureCatalog 一处，底栏自动跟着变
    val labels = Catalog.groups.map { it.short }

    // 胶囊选项卡本体（两种形态共用同一份，只有外面那层壳不同）
    val row: @Composable () -> Unit = {
        // ★ 2026-11-28 用户要求：「选项卡要分开，不要连在一起」。
        //   原来用库的 TabRow —— 五个分类挤在一整条胶囊里，选中态只是其中一个
        //   色块，视觉上像「一个大开关」。手表屏幕小，分开的独立胶囊反而更好点。
        //   现在改成 Row + 每个标签一枚独立胶囊，间距 5dp。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            labels.forEachIndexed { i, label ->
                val on = i == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (on) MiuixTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else Color.Transparent
                        )
                        .clickable { onTab(i) },
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = label,
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                }
            }
        }
    }

    if (!floating) {
        // ★ 2026-11-28 用户反馈：贴底形态是通栏白底，看着贴边、也没有圆角，
        //   和悬浮形态割裂。改成同样内缩 + 圆角，只是圆角小一点、底色不透明，
        //   保留"贴底"的稳重感，但左右不再顶到屏幕边。
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                alpha = 0.94f
            ) {
                row()
            }
        }
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                alpha = 0.80f
            ) {
                row()
            }
        }
    }
}

// =====================================================================
//  公共部件
// =====================================================================

/**
 * 液态玻璃观感（Liquid Glass 的静态近似）。
 *
 * ★ 为什么不是真模糊：
 *   实时高斯模糊在 Android 上只有 RenderEffect（API 31+）或 RenderScript 能做到，
 *   这台设备是 API 27，两者都没有。任何「模糊背景」的库（Haze / Backdrop）
 *   在 31 以下都会自动降级成噪声+着色，效果还不如自己调。
 *
 *   所以这里用纯合成做观感：半透明白 + 顶部高光边 + 柔和外阴影，
 *   视觉上就是一块浮在内容之上的玻璃，且零依赖、零额外 GPU 开销。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    alpha: Float = 0.74f,
    content: @Composable () -> Unit
) {
    val actual = shape ?: RoundedCornerShape(LocalWatch.current.cardRadius)
    Box(
        modifier
            .clip(actual)
            .background(MiuixTheme.colorScheme.surface.copy(alpha = alpha))
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.65f),
                shape = actual
            )
    ) {
        content()
    }
}

/**
 * 独立的「长椭圆」选项卡片。
 *
 * MIMUX 的列表不是「一张大卡 + 分隔线」，而是**每项一枚圆角胶囊**、
 * 项与项之间留 8dp 空隙。这就是用户要的「长椭圆选项」。
 */
@Composable
private fun ItemCard(content: @Composable () -> Unit) {
    // ★ 圆角走 token：MIMUX 18dp（HyperOS 卡片的克制感），手表版 16dp。
    //   之前不传 cornerRadius，用库默认值，在 184dp 宽的屏幕上一眼就显得"胖"。
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = LocalWatch.current.cardRadius
    ) { content() }
    Spacer(Modifier.height(LocalWatch.current.itemGap))
}

@Composable
private fun SectionTitleMx(text: String) {
    // ★ 2026-11-28 UI 收口：原来用 BasicText 手拼字号/字重/颜色，
    //   现在改用 miuix 官方的 SmallTitle —— 分组标题的排版交给库管，
    //   跟系统设置页的分组标题自动保持一致（16 处调用点同步受益）。
    SmallTitle(
        text = text,
        modifier = Modifier.padding(start = 4.dp, top = Hx.sectionGap, bottom = Hx.titleGap)
    )
}

private fun readLiveLine(): String =
    // ★ 不再显示「上限」：scaling_max_freq 被 SELinux 锁着，普通应用读不到，
    //   原来那一格永远显示 "-- GHz"，看着像坏了。上限值是固定的三档，写在下面对应项里。
    "实时 ${PerfEngine.currentFreqGhz()} GHz · ${PerfEngine.onlineCores()} 核在线"

private fun readStatusSnap(a: MainActivity): String {
    // ★ 不再读 /sys/class/thermal：
    //   thermal 节点对普通应用是 SELinux 拒绝的（avc denied），每 2 秒刷一条审计日志，
    //   温度还永远是空 —— 既不准又白白拖 logd。只保留能真正读到的实时量。
    //
    // ★ 2026-11-28 补电池：用户反馈「电池信息读不到」。
    //   电量 / 充电状态 / 电压走 BatteryManager + ACTION_BATTERY_CHANGED（sticky），
    //   普通应用就能读，不需要 root，也不会有 SELinux 拒绝。
    val perf = PerfEngine.MODE_NAME[PerfEngine.readMode(a)] + " · " +
            PerfEngine.currentFreqGhz() + "GHz · " + PerfEngine.onlineCores() + " 核在线"

    val bat = readBattery(a)
    return if (bat.isBlank()) perf else perf + "\n" + bat
}

/** 电量 / 充电状态 / 电压 / 温度。读不到的部分自动省略，不会显示占位符。 */
private fun readBattery(a: MainActivity): String {
    return try {
        val bm = a.getSystemService(android.content.Context.BATTERY_SERVICE)
                as? android.os.BatteryManager ?: return ""
        val pct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (pct < 0) return ""

        // sticky 广播：拿充电状态与电压（getIntProperty 拿不到这两项）
        val it = a.registerReceiver(
            null,
            android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
        )
        val status = it?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
        val mv = it?.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, 0) ?: 0

        val charging = when (status) {
            android.os.BatteryManager.BATTERY_STATUS_CHARGING -> "充电中"
            android.os.BatteryManager.BATTERY_STATUS_FULL -> "已充满"
            android.os.BatteryManager.BATTERY_STATUS_DISCHARGING -> "使用中"
            else -> ""
        }

        val sb = StringBuilder()
        sb.append(pct).append('%')
        if (charging.isNotBlank()) sb.append(" · ").append(charging)
        if (mv > 0) sb.append(" · ").append(String.format("%.2f", mv / 1000f)).append("V")
        sb.toString()
    } catch (t: Throwable) {
        android.util.Log.w("MIMUPro/Status", "battery fail: ${t.message}")
        ""
    }
}

/** 卡片右下角的「心跳时间」，用来证明数据是活的（每 2 秒跳一次）。 */
private fun nowHms(): String =
    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

/**
 * 运行环境快照：一次 su 同时拿到 root / LSPosed / 模块启用三件事。
 *
 * ★ 为什么合并成一条命令：
 *   原来 Root.available() / hasLsposed() / hasMimuModuleEnabled() 各起一个 su，
 *   刷新一次要 fork 三个 su 进程 —— 现在这个卡片是 3 秒一刷，那样会非常贵。
 *   改成一条 sh 打印 R/L/M 三行数字，本地解析。
 */
private fun readEnvSnapshot(): String {
    val raw = Root.execAndWait(
        "echo R=\$(id -u 2>/dev/null);" +
                "echo L=\$(ls -d /data/adb/lspd /data/adb/modules/zygisk_lsposed 2>/dev/null | wc -l);" +
                "echo M=\$(grep -l com.mimu.ui.pro /data/adb/lspd/config/*.db 2>/dev/null | wc -l)"
    )
    fun num(key: String): Int =
        Regex("$key=\\s*(\\d+)").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    val hasRoot = num("R") == 0
    val lsp = num("L") > 0
    val mod = num("M") > 0
    return if (!hasRoot) {
        "Root　　　✗ 未授权\n" +
                "LSPosed　─ 未检测（需要 root）\n" +
                "设置注入　✗ 不可用\n\n" +
                "没有 root：性能选择写不了 sysfs，LSPosed 起不来，" +
                "系统设置里不会出现 MIMU Pro 入口。"
    } else {
        "Root　　　✓ 已授权\n" +
                "LSPosed　" + (if (lsp) "✓ 已安装" else "✗ 未安装") + "\n" +
                "设置注入　" + when {
            !lsp -> "✗ 不可用"
            !mod -> "✗ 未在 LSPosed 启用"
            else -> "✓ 就绪（需重启设置进程）"
        }
    }
}

@Composable
private fun StatusCard(a: MainActivity) {
    Card(Modifier.fillMaxWidth()) {
        // ★ 2026-11-28 用户反馈：卡片太挤，内边距 16/14 撑到 20/18
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = "MIMU Pro",
                    style = TextStyle(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                )
                Spacer(Modifier.width(8.dp))
                // ★ 版本号跟着标题往左放，右上角刻意留空：
                //   这个 ROM 的悬浮球（com.hsc.floatmultitask，窗口 "g"）
                //   固定浮在屏幕右上角 [308,0]-[368,60]，放那儿会被整个盖住。
                // ★ 版本号改成读 BuildConfig：原来写死 "2.0.0"，和真实版本差了三个大版本，
                //   属于「界面上的描述和实现不符」，用户会当成 bug。
                BasicText(
                    text = BuildConfig.VERSION_NAME,
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.primary
                    )
                )
            }
            Spacer(Modifier.height(8.dp))
            // ★ 实时刷新：每 2 秒读一次 sysfs。
            //   之前用 remember 只读一次，切了模式 / 频率变了界面永远停在进页面那一刻。
            //   2 秒一次读几个字节，功耗可忽略；页面离开后协程自动取消。
            // ★ 首帧不读 sysfs：原来 `remember { mutableStateOf(readStatusSnap(a)) }`
            //   会在**组合阶段**同步读 4 个 sysfs 节点（cpufreq / online×3），
            //   等于把 I/O 塞进首帧关键路径。现在给个占位，第一轮在 IO 上读。
            var snap by remember { mutableStateOf("读取中…") }
            var stamp by remember { mutableStateOf(nowHms()) }
            LaunchedEffect(Unit) {
                while (true) {
                    val line = withContext(Dispatchers.IO) { readStatusSnap(a) }
                    snap = line
                    stamp = nowHms()
                    delay(MotionSpec.UI_HEARTBEAT_MS)
                }
            }
            // 充电功率：power_supply 节点对普通应用不可读（SELinux），必须走 su，
            // 开销量级比 sysfs 直读大，所以 5 秒一次、并且放在 IO 线程。
            var charge by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                while (true) {
                    charge = withContext(Dispatchers.IO) {
                        ChargeInfo.line(ChargeInfo.read())
                    }
                    delay(5_000L)
                }
            }
            BasicText(
                text = snap,
                style = TextStyle(
                    fontSize = 15.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
            if (charge.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = charge,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                    BasicText(
                        text = stamp,
                        style = TextStyle(
                            fontSize = 12.5.sp,
                            color = MiuixTheme.colorScheme.primary
                        )
                    )
                }
            } else {
                // ★ 2026-11-28 用户要求去掉「更新 HH:mm:ss」——它只是证明数据在跳，
                //   但占了一行位置，手表屏上更值钱的是信息本身。
            }
        }
    }
}

// =====================================================================
//  ① 主页（概览：状态卡 + 分组入口）
// =====================================================================

/**
 * 分类页 —— 一个分类就是一页。
 *
 * ★ 这是 2026-11-14 改版的核心：用户明确要求「按分类分成几个页面，不是几个选项」，
 *   所以这里不再有「把 5 个分类全平铺在主页」的写法。底栏切分类 → 这一页只放
 *   本分类的功能；点功能进功能子页。
 *
 * 状态卡只挂在「系统增强」这一页顶部：它是「本机现在怎么样」，
 * 每个分类页都放一遍会把功能列表挤到屏幕外。
 */
@Composable
private fun CategoryScreen(
    a: MainActivity,
    group: FeatureGroup,
    showStatus: Boolean,
    go: (String) -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = LocalWatch.current.dockReserve)
            .padding(horizontal = LocalWatch.current.pageInset)
            .padding(top = 4.dp)
    ) {
        if (showStatus) StatusCard(a)

        // 分类说明：一行小字，说明这页是干什么的（不再需要「分组标题」——
        // 标题已经在顶栏上了，再写一遍就是重复信息）
        BasicText(
            text = group.summary,
            modifier = Modifier.padding(
                start = 4.dp,
                top = if (showStatus) 12.dp else 2.dp,
                bottom = 2.dp
            ),
            style = TextStyle(
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        )

        // ★ 2026-11-28 用户要求（参考 Apple Watch）：
        //   「卡片从大到小，慢慢变小」—— 每项独立成卡，按它离屏幕中心的位置缩放，
        //   越靠近中心越完整，滚到边缘时缩小并变淡。用 graphicsLayer 做，
        //   只影响绘制不影响布局，滚动时不会引起重排。
        val screenCenterPx = with(androidx.compose.ui.platform.LocalDensity.current) {
            // 手表屏约 184dp 高的一半；用固定值避免依赖窗口尺寸变化
            184.dp.toPx() / 2f
        }
        group.items.forEach { f ->
            var centerY by remember { mutableStateOf(-1f) }
            val target = if (centerY < 0f) 1f else {
                val d = kotlin.math.abs(centerY - screenCenterPx)
                // ★ 2026-11-28 收敛：上一版最低 0.86 + 透明度降到 62%，视觉上「缩没了」。
                //   现在只做轻微层次：中心 1.0，滑到远处最低 0.96（缩 4%），
                //   透明度最低 0.88 —— 有呼吸感但不影响阅读。
                (1f - d / (screenCenterPx * 6f)).coerceIn(0.96f, 1f)
            }
            // ★ 2026-11-28 用户要求：「慢慢缩小，而不是一下子缩小」。
            //   tween 是匀速逼近，看着生硬；spring 有阻尼，收尾会缓下来，像真的浮起来。
            val scale by animateFloatAsState(
                targetValue = target,
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.86f,          // 略欠阻尼，收尾微微一顿
                    stiffness = androidx.compose.animation.core.Spring.StiffnessVeryLow
                )
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 7.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        alpha = 0.88f + 0.12f * ((scale - 0.96f) / 0.04f).coerceIn(0f, 1f)
                    }
                    .onGloballyPositioned { centerY = it.boundsInRoot().center.y }
            ) {
                BasicComponent(
                    title = f.title,
                    summary = f.summary,
                    onClick = { go(f.route) }
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

// =====================================================================
//  ② 性能
// =====================================================================

@Composable
private fun PerfScreen(a: MainActivity) {
    // ★ 之前 mode 用 remember 只读一次，切档后标题不更新；
    //   「实时 xx GHz」也是组合时读一次，不重组就永远停在那一刻。
    //   现在统一每 2 秒同步一次。
    var mode by remember { mutableStateOf(PerfEngine.readMode(a)) }
    var live by remember { mutableStateOf(readLiveLine()) }
    LaunchedEffect(Unit) {
        while (true) {
            mode = PerfEngine.readMode(a)
            live = readLiveLine()
            delay(MotionSpec.UI_HEARTBEAT_MS)
        }
    }

    // ★ 2026-11-22 重构：页面骨架收到 HxPage 里。
    //   滚动、底部留白（避开悬浮导航栏）、左右边距三件事原来每个页面各写一遍，
    //   现在只在 design/Hx.kt 里维护一处。以后调页面边距不用再翻十几个文件。
    HxPage {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                BasicText(
                    text = PerfEngine.MODE_NAME[mode],
                    style = TextStyle(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = live,
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
            }
        }

        SectionTitleMx("调度档位")
        PerfEngine.MODE_NAME.forEachIndexed { i, name ->
            ItemCard {
                BasicComponent(
                    title = name,
                    summary = PerfEngine.MODE_DESC[i],
                    endActions = {
                        if (mode == i) {
                            BasicText(
                                text = "✓",
                                style = TextStyle(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MiuixTheme.colorScheme.primary
                                )
                            )
                        }
                    },
                    onClick = { PerfEngine.apply(i, a); mode = i }
                )
            }
        }

        SectionTitleMx("说明")
        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = "直接写 sysfs 与 /dev/cpuset，立即生效，无需重启。\n" +
                        "节能 / 均衡：四核全程在线，仅将后台任务限制在 2 核以内，CPU 频率上限分别为 1.1 GHz、1.3 GHz；\n" +
                        "高性能：允许峰值 1.6 GHz，由 interactive 调度器按负载升降，不锁定频率。",
                modifier = Modifier.padding(16.dp),
                style = TextStyle(
                    fontSize = 11.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    lineHeight = 17.sp
                )
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

// =====================================================================
//  ③ 设置
// =====================================================================

@Composable
private fun SettingsScreen(
    a: MainActivity,
    floating: Boolean,
    onFloatingChange: (Boolean) -> Unit,
    go: (String) -> Unit
) {
    var debug by remember {
        mutableStateOf(a.prefs().getBoolean("debug_log", false))
    }
    // ★ 2026-11-20：手表版（Wear MD3）的明暗模式。
    //   这里只是"MIMUX 里改手表版的配置"，真正生效在切到手表版时。
    var watchTheme by remember { mutableStateOf(WatchThemePref.read(a)) }

    // ★ 2026-11-22 重构：页面骨架收到 HxPage 里。
    //   滚动、底部留白（避开悬浮导航栏）、左右边距三件事原来每个页面各写一遍，
    //   现在只在 design/Hx.kt 里维护一处。以后调页面边距不用再翻十几个文件。
    HxPage {
        // ★ 2026-11-20 用户要求：「关于」和「诊断」合并成一页，并且**住在设置里**。
        //   放在最上面而不是最下面 —— 用户找版本号/致谢时第一眼就能看到，
        //   藏在设置页最底部要滚半天，等于没有。
        //
        // ★ 2026-11-20 二次修正：这里改成**按目录遍历**，不再手写单个条目。
        //   第一版是硬编码的「关于与诊断」一行，结果新加的「设置捷径」「应用更新」
        //   只进了 Catalog、没进界面 —— 关于页统计显示 19 项，设置页却只有 1 行。
        //   现在 Catalog 里加什么，这里就自动多一行，不会再漏。
        SectionTitleMx("关于")
        ItemCard {
            Catalog.group("settings")?.items?.forEachIndexed { i, f ->
                if (i > 0) HxDivider()
                BasicComponent(
                    title = f.title,
                    summary = f.summary,
                    onClick = { go(f.route) }
                )
            }
        }

        // ★ 运行环境：把 root / LSPosed 的真实状态摊开。
        //   之前这些功能失败是静默的，用户点了没反应会以为是 bug。
        //
        // ★ 现在是**实时**的（每 3 秒重测一次）：授权状态可能在 App 运行期间变化
        //   （Magisk/KSU 弹窗授权、LSPosed 里刚勾上模块），只测一次就会一直显示旧结论。
        SectionTitleMx("运行环境")
        var envText by remember { mutableStateOf("检测中…") }
        LaunchedEffect(Unit) {
            while (true) {
                envText = withContext(Dispatchers.IO) { readEnvSnapshot() }
                delay(3_000L)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = envText,
                modifier = Modifier.padding(16.dp),
                style = TextStyle(
                    fontSize = 12.sp,
                    lineHeight = 20.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }

        SectionTitleMx("外观")
        // ★ 2026-11-14 回归修复：切风格的开关原来住在旧「主页」上，主页按分类改版删掉后
        //   这个入口就没了 —— 从 MIMUX 里再也切不到手表版 / AI 版。现在放回设置页，
        //   并且做成「一行三选一」，比原来的两个开关更直白。
        ItemCard {
            // ★ 2026-11-20 用户要求：AI 自绘版和 MIMUX 太像，从日常设置里撤下。
            //   **代码完全保留**（AiApp.kt 没删），只是不给普通入口 ——
            //   想切过去在「开发者选项 → 实验」里，切回来同样在那里。
            //   所以这里 filter 掉 AI，三选一变两选一（手表适配版 / MIMUX）。
            UiStyle.values().forEach { style ->   // 2026-11-28: 三种风格全部可选
                if (style != UiStyle.values().first()) HxDivider()
                BasicComponent(
                    title = style.label,
                    summary = when (style) {
                        UiStyle.WATCH -> "官方 Wear Compose · 弧形滚动 · Chip 列表"
                        UiStyle.AI -> "Foundation 手绘 · 52dp 行 · 3 列网格"
                        UiStyle.MIUIX -> "miuix 官方组件 · 功能最全"
                    },
                    endActions = {
                        Switch(
                            checked = a.uiStyleState.value == style,
                            onCheckedChange = { v -> if (v) a.setUiStyle(style) }
                        )
                    },
                    onClick = { a.setUiStyle(style) }
                )
            }
        }
        // ★ 2026-11-27 用户要求：AI 风格保留并增加浅色。
        //   只有当前是 AI 风格时才显示这个开关（别的风格没有这个概念）。
        if (a.uiStyleState.value == UiStyle.AI) {
            var aiLight by remember { mutableStateOf(Root.prop("persist.mimupro.ai_light", "0") == "1") }
            HxSwitch(
                title = "浅色主题",
                summary = if (aiLight) "浅色背景 + 浅色卡片，适合白天" else "深色背景（默认）",
                checked = aiLight,
                onCheckedChange = { v ->
                    aiLight = v
                    Root.setProp("persist.mimupro.ai_light", if (v) 1 else 0)
                }
            )
        }

        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = if (a.uiStyleState.value == UiStyle.AI) {
                    // 已经切到 AI 版的人要能看见"我现在在哪"以及"怎么回去"
                    "当前是 AI 自绘版（实验风格）。切回上面任意一项即可退出；" +
                            "需要再切回来时，进「关于与诊断 → 长按版本号 → 开发者选项 → 实验」。"
                } else {
                    "AI 自绘版已收进开发者选项（实验风格，观感和 MIMUX 接近，不再占普通入口）。"
                },
                modifier = Modifier.padding(14.dp),
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }
        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = "当前配色　${if (a.uiStyleState.value == UiStyle.MIUIX) "内置纯蓝 #3482FF" else "systemBlue #0A84FF"}\n" +
                        "尺寸　　　${
                            when (a.uiStyleState.value) {
                                UiStyle.WATCH -> "Wear Compose · ScalingLazyColumn · Chip"
                                UiStyle.AI -> "Foundation 手绘 · 52dp 行 · 3 列网格"
                                UiStyle.MIUIX -> "miuix · 16dp 边距 · 胶囊圆角"
                            }
                        }",
                modifier = Modifier.padding(16.dp),
                style = TextStyle(
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    lineHeight = 19.sp
                )
            )
        }

        // ── 手表版明暗（Wear MD3）──
        // ★ 2026-11-20 用户要求：Wear MD3 支持深色/浅色互换。
        //   这三个选项只对「手表适配版」那套界面生效 —— 标题里写明，
        //   免得有人切完发现 MIMUX 没变、以为坏了。
        SectionTitleMx("手表版主题")
        ItemCard {
            WatchThemeMode.values().forEach { m ->
                if (m != WatchThemeMode.values().first()) HxDivider()
                BasicComponent(
                    title = m.label,
                    summary = when (m) {
                        WatchThemeMode.SYSTEM -> "跟着系统的深色设置走"
                        WatchThemeMode.LIGHT -> "冷白底 · 白天/户外更清楚"
                        WatchThemeMode.DARK -> "OLED 真黑 · 手表默认，最省电"
                    },
                    endActions = {
                        Switch(watchTheme == m, { v ->
                            if (v) {
                                watchTheme = m
                                WatchThemePref.write(a, m)
                            }
                        })
                    },
                    onClick = {
                        watchTheme = m
                        WatchThemePref.write(a, m)
                    }
                )
            }
        }
        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = "只影响「手表适配版」界面；MIMUX / AI 自绘版各有自己的配色。",
                modifier = Modifier.padding(14.dp),
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }

        // ── 保活 ──
        // ★ 2026-11-21 用户要求：加一个「保活通知」，保证侧边栏随时可用。
        //   这里把三件事摊开说清楚：
        //     ① 开关本身 = 前台 Service 的启停（关掉侧边栏就用不了）；
        //     ② 通知权限单独检测 —— 被系统屏蔽时保活通知发不出去，进程更容易被回收；
        //     ③ 为什么必须常驻：后台普通进程会被 LMK 优先回收，侧边栏就"唤不出来"了。
        SectionTitleMx("保活")
        var sidebarOn by remember { mutableStateOf(Sidebar.isOn(a)) }
        val notiOk = remember(sidebarOn) {
            androidx.core.app.NotificationManagerCompat.from(a).areNotificationsEnabled()
        }
        // ★ 2026-11-22 UI 重写：手拼 BasicComponent+Switch → 官方 SuperSwitch（经 HxSwitch）。
        //   SuperSwitch 自带整行点击切换，原来的 onClick 重复逻辑直接删掉。
        //   条件的"通知权限未开启"行从同一张卡里拆出来单独一张（官方 SuperArrow 跳转行），
        //   它本质是个跳转入口不是开关，塞在开关卡里语义是错的。
        HxSwitch(
            title = "侧边栏保活",
            summary = if (sidebarOn) {
                "前台服务 + 常驻通知，任何界面都能唤出侧边栏"
            } else {
                "已关闭 —— 侧边栏不会出现，进程也可能被回收"
            },
            checked = sidebarOn,
            onCheckedChange = { v ->
                sidebarOn = v
                Sidebar.set(a, v)
            }
        )
        if (!notiOk) {
            HxRow(
                title = "通知权限未开启",
                summary = "保活通知发不出去，进程更容易被系统回收 · 点这里去开启",
                onClick = {
                    runCatching {
                        a.startActivity(
                            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(
                                    android.provider.Settings.EXTRA_APP_PACKAGE,
                                    a.packageName
                                )
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
        }

        SectionTitleMx("底栏")
                HxSwitch(
            title = "悬浮底栏",
            summary = "底栏浮起为圆角玻璃容器（官方 TabRow 胶囊选项卡）",
            checked = floating,
            onCheckedChange = { onFloatingChange(it) }
        )

        SectionTitleMx("启动体验")
        // ★ 2026-11-27：单条跳转 → 官方 SuperArrow（经 HxRow 封装）
        HxRow(
            title = "加载动画",
            summary = "打开应用时的图标 + 转圈",
            onClick = { go(R_ANIM) }
        )

        SectionTitleMx("功能开关")
                HxSwitch(
            title = "调试日志",
            summary = "把内部状态写入 LSPosed 日志，排障用",
            checked = debug,
            onCheckedChange = { v ->
                debug = v
                a.prefs().edit().putBoolean("debug_log", v).apply()
                Root.setProp("persist.mimupro.debug", if (v) 1 else 0)
            }
        )

        // ★ 2026-11-20：这里原来挂着一张「版本」卡片，内容（版本名 / 技术栈）
        //   现在全部搬进「关于与诊断」页了 —— 同一个信息在两处重复，
        //   改一处忘另一处就会自相矛盾。设置页只留可以动手的开关。

        Spacer(Modifier.height(24.dp))
    }
}

// =====================================================================
//  ③-b 开发者选项的密码门
// =====================================================================

/**
 * DevUnlockScreen —— 进开发者选项前的一步验证。
 *
 * 只有一个输入框和一个按钮，不做多余装饰：
 * 这个页面的唯一任务是"把不该进来的人挡在外面"，越简单越不容易出错。
 *
 * 输对了直接 [onUnlock]（AppRoot 会把 route 直接换成 dev，不压栈）；
 * 输错了只提示、不锁、不清空 —— 手表上重新敲一遍很烦，
 * 保留已输入的字符更友好。
 */
@Composable
private fun DevUnlockScreen(onUnlock: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val state = rememberTextFieldState("")
    var err by remember { mutableStateOf("") }

    fun tryUnlock() {
        if (sha256Hex(state.text.toString().trim()) == DEV_PASSWORD_SHA256) {
            err = ""
            onUnlock()
        } else {
            err = "密码不对，再试一次"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            // ★ 必须可滚动：184×224dp 的表盘减去 46dp 顶栏只剩 138dp，
            //   说明卡 + 输入框 + 按钮加起来约 190dp —— 不滚动的话
            //   「解锁」按钮会被挤到屏幕外面，等于没法解锁（自查时发现的）。
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LocalWatch.current.pageInset)
    ) {
        // ★ 用户要求：进入时**只显示输入密码**，不要再解释这里有什么。
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            TextField(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                label = "密码"
            )
        }

        if (err.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = err,
                style = TextStyle(fontSize = 11.sp, color = c.error)
            )
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { tryUnlock() },
            modifier = Modifier.fillMaxWidth()
        ) {
            BasicText("解锁")
        }
    }
}

// =====================================================================
//  ④ 开发者选项（隐藏入口）
// =====================================================================

/**
 * DevOptionsScreen —— 开发者选项。
 *
 * ★ 2026-11-20 用户要求：「市场与后台」只在开发者选项里，
 *   正常路径（应用分类、底栏、设置页）都点不到它。
 *
 * 进入方式（唯一）：
 *   底栏「设置」→「关于与诊断」→ **长按顶部的版本号** → 开发者选项
 *
 * 为什么把市场藏起来：它会起本地 HTTP 后台、往 /sdcard 装包、连蓝奏云，
 * 属于开发期工具。放在日常界面里既占位置，也容易让普通使用误触安装来源。
 */
@Composable
private fun DevOptionsScreen(
    a: MainActivity,
    go: (String) -> Unit,
    onLock: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    // ── 调试区要用的状态 ──
    var debug by remember { mutableStateOf(a.prefs().getBoolean("debug_log", false)) }
    var showPref by remember { mutableStateOf(false) }
    var prefText by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun setDebug(v: Boolean) {
        debug = v
        a.prefs().edit().putBoolean("debug_log", v).apply()
        Root.setProp("persist.mimupro.debug", if (v) 1 else 0)
    }

    fun loadPref() {
        prefText = try {
            val f = java.io.File(
                "/data/data/com.mimu.ui.pro/shared_prefs/mimu_settings.xml"
            )
            if (f.exists()) f.readText() else "(没有偏好文件)"
        } catch (t: Throwable) {
            "读取失败：${t.message}"
        }
        showPref = true
    }

    // ★ 2026-11-22 重构：页面骨架收到 HxPage 里。
    //   滚动、底部留白（避开悬浮导航栏）、左右边距三件事原来每个页面各写一遍，
    //   现在只在 design/Hx.kt 里维护一处。以后调页面边距不用再翻十几个文件。
    HxPage {
        // ── 总开关 ──
        // ★ 2026-11-22 按 Android 的行为重做：
        //   顶部一个「开发者选项」开关，关掉就等于退出这个模式，
        //   下次要进来必须重新输密码；不关就一直是开着的（状态落盘）。
        // ★ 2026-11-22 UI 重写：改用官方 SuperSwitch（经 HxSwitch）。
        HxSwitch(
            title = "开发者选项",
            summary = "已开启 · 退出本页后仍然保留，除非在这里关掉",
            // 这个是"总开关"，永远是 on 状态展示；拨一下就退出开发者选项。
            checked = true,
            onCheckedChange = { _ -> onLock() }
        )
        Spacer(Modifier.height(10.dp))

        SectionTitleMx("实验功能")
        // ★ 2026-11-27 用户要求：尚不成熟的功能收进开发者选项，不对外露出。
        HxRow(
            title = "灵动通知",
            summary = "通知胶囊悬浮窗（实验：稳定性与兼容性仍在验证）",
            onClick = { go(R_ISLAND) }
        )
        HxRow(
            title = "检查更新",
            summary = "GitHub Releases 版本检查（实验：待稳定后再放出）",
            onClick = { go(R_UPDATE) }
        )

        SectionTitleMx("工具")
        // ★ 2026-11-27 UI 重写：三条跳转行统一换成官方 SuperArrow（经 HxRow 封装）。
        //   改前是 ItemCard 里手拼三个 BasicComponent + 两条分隔线，
        //   SuperArrow 自带卡片、箭头与按压涟漪，视觉与交互都归官方管。
        HxRow(
            title = "市场与后台",
            summary = "GitHub 清单 · 下载安装 · 蓝奏云",
            onClick = { go(R_MARKET) }
        )
        // ★ 2026-11-20：设置捷径 / 应用更新在设置页也能进，
        //   这里再放一遍是给调试用的 —— 改完配置要马上看效果，
        //   不必从「设置 tab → 关于」绕一圈。
        HxRow(
            title = "设置捷径",
            summary = "把应用挂进系统设置首页",
            onClick = { go(R_SHORTCUT) }
        )
        // ★ 2026-11-27 用户要求：GitHub 检查更新尚不成熟，入口移到开发者选项
        //   （用户说"等一下我说移，你再移出来"，所以这里先撤下，不移除代码）

        SectionTitleMx("注入")
        // 只读展示：引擎与入口是启动时定死的，这里给个地方能一眼看到，
        // 不用每次都去 logcat 里 grep。
        // ★ 为什么不是直接问 hook 层要：引擎信息只活在**被注入的进程**里
        //   （system_server / systemui），App 自己的进程根本不知道。
        //   这里读的是 hook 层顺手落下的系统属性；没落下就如实写「见日志」，
        //   不编一个看起来很像的值。
        var hookText by remember { mutableStateOf("检测中…") }
        LaunchedEffect(Unit) {
            hookText = withContext(Dispatchers.IO) {
                val engine = Root.prop("persist.mimupro.engine")
                val entry = Root.prop("persist.mimupro.entry")
                buildString {
                    append("引擎　").append(engine.ifBlank { "见日志 MIMUPro" }).append('\n')
                    append("入口　").append(entry.ifBlank { "见日志 MIMUPro" }).append('\n')
                    append("作用域　systemui / settings / phone / system")
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = hookText,
                modifier = Modifier.padding(16.dp),
                style = TextStyle(
                    fontSize = 11.5.sp,
                    lineHeight = 18.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }

        // ─────────────────────────────────────────────────────────────
        //  调试
        // ─────────────────────────────────────────────────────────────
        //  ★ 2026-11-20 用户要求：调试类和不成熟的东西都收到这里，
        //    不要散落在日常设置页里 —— 那一页只留"用户需要且看得懂"的开关。
        SectionTitleMx("调试")
        ItemCard {
            BasicComponent(
                title = "调试日志",
                summary = "把内部状态写入日志，排障用",
                endActions = { Switch(debug, { setDebug(it) }) },
                onClick = { setDebug(!debug) }
            )
            HxDivider()
            BasicComponent(
                title = if (showPref) "收起偏好原文" else "查看偏好原文",
                summary = if (showPref) "点一下收起" else "读 mimu_settings.xml 的当前内容",
                onClick = { if (showPref) showPref = false else loadPref() }
            )
            HxDivider()
            BasicComponent(
                title = "重启设置进程",
                summary = "改完设置捷径后强制重新注入",
                onClick = {
                    Root.exec(
                        "am force-stop com.android.settings",
                        dedupKey = "dev:restart-settings"
                    ) {
                        msg = "已重启设置进程，下次进设置会重新注入"
                    }
                }
            )
            HxDivider()
            BasicComponent(
                title = "连发 3 条测试通知",
                summary = "验证灵动通知堆叠与去重",
                onClick = {
                    repeat(3) { i ->
                        a.sendBroadcast(
                            Intent(TestNotiReceiver.ACTION)
                                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                                .putExtra("t", "调试测试 ${i + 1}")
                                .putExtra("c", "第 ${i + 1} 条 · 堆叠检查")
                        )
                    }
                    msg = "已发 3 条测试通知"
                }
            )
        }

        if (showPref) {
            Spacer(Modifier.height(6.dp))
            Card(Modifier.fillMaxWidth()) {
                BasicText(
                    text = prefText,
                    modifier = Modifier.padding(12.dp),
                    style = TextStyle(
                        fontSize = 9.5.sp,
                        lineHeight = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
            }
        }

        // ─────────────────────────────────────────────────────────────
        //  实验（原来 AI 风格住在这里，2026-11-28 起已公开到「外观」页）
        // ─────────────────────────────────────────────────────────────
        // ★ 2026-11-28 用户要求：AI 风格不再藏在开发者选项里，
        //   改为在「外观」页与另外两套风格并列可选（三种全部可选）。
        //   这里原本的「AI 自绘版界面」开关已移除，避免两处重复入口。

        // ─────────────────────────────────────────────────────────────
        //  危险操作
        // ─────────────────────────────────────────────────────────────
        SectionTitleMx("危险操作")
        ItemCard {
            BasicComponent(
                // 手表上没有确认弹窗（184dp 弹窗会盖掉半个屏），
                // 所以用「点一次变文案、再点一次才执行」的二次确认。
                title = if (confirmClear) "再点一次确认清空" else "清空所有偏好",
                summary = "会重置外观、灵动通知、性能档、开机动画等全部设置",
                onClick = {
                    if (!confirmClear) {
                        confirmClear = true
                        msg = "再点一次才会真的清空"
                    } else {
                        confirmClear = false
                        a.prefs().edit().clear().apply()
                        msg = "已清空，重启 App 后生效"
                    }
                }
            )
        }

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = msg,
                style = TextStyle(fontSize = 11.sp, color = c.primary)
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}


