package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.BuildConfig
import com.mimu.ui.pro.core.PerfEngine
import com.mimu.ui.pro.core.ChargeInfo

import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.Sidebar
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.ui.watch.WatchThemeMode
import com.mimu.ui.pro.ui.watch.WatchThemePref
import com.mimu.ui.pro.ui.design.Hx
import com.mimu.ui.pro.ui.design.glassBackdrop
import com.mimu.ui.pro.ui.design.glassBlobs
import com.mimu.ui.pro.ui.design.frostedGlass
import com.mimu.ui.pro.ui.design.qyinGlass
import com.mimu.ui.pro.ui.design.qyinLiquidGlass
import com.mimu.ui.pro.ui.design.LiquidLook
import com.mimu.ui.pro.ui.design.LocalGlassAlpha
import com.mimu.ui.pro.ui.design.Glass
import com.mimu.ui.pro.ui.design.RealGlassSurface
import com.mimu.ui.pro.hook.glass.AppGlass
import com.mimu.ui.pro.ui.design.HxPage
import com.mimu.ui.pro.ui.design.HxRow
import com.mimu.ui.pro.ui.design.HxSectionTitle
import com.mimu.ui.pro.ui.design.HxSwitch
import com.mimu.ui.pro.ui.design.HxSwitchRow
import com.mimu.ui.pro.ui.watch.LocalWatch
import com.mimu.ui.pro.ui.wear.AiTheme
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
 * ★ 2026-11-14 改版（按需求）：底栏从「主页 / 性能 / 设置」三个杂项，
 *   改成**按分类分页**——底栏就是 Catalog 的 5 个分类，一分类一页，
 *   分类页里才是功能列表，点功能进功能子页。
 *   · 不再有「主页」把 5 个分类全平铺：那是使用者明确否掉的形态；
 *   · 性能、软件设置不再是 tab：性能在「系统增强」分类里，设置走顶栏齿轮。
 */
private val DOCK_RESERVE = 100.dp

private const val KEY_FLOAT_DOCK = "floating_dock"
/** 底栏是否用 MIMUX 官方导航组件（2026-12-04）。 */
private const val KEY_DOCK_OFFICIAL = "dock_official"

// 2026-12-04：R_WEBVIEW / R_SPOOF 已随功能下线删除
private const val R_CONSOLE = "console"
private const val R_EYECARE = "eyecare"
private const val R_CAST = "cast"
private const val R_SIDEBAR = "sidebar"
private const val R_ABOUT = "about"
private const val R_ISLAND = "island"
private const val R_A11Y = "a11y"
// 2026-12-04：R_DIAG 已随诊断工具下线删除

/** Root 控制台：任意命令 + 授权状态（2026-11-29）。 */
private const val R_ROOT = "root-console"
private const val R_MARKET = "market"
/** 毛玻璃浓度的版本号：拖动时自增，所有读取点跟着重组（Compose 状态）。 */
internal object GlassState {
    var version by androidx.compose.runtime.mutableIntStateOf(0)
}

const val R_THEME = "theme-center"

/** 动态壁纸（内置渐变 / 动态 / 自定义图片）。2026-12-20 从外观页收进「实验性」。 */
const val R_WALLPAPER = "wallpaper"

/** 主题制作器的目标页面（插件若声明这个路由名，也指向这里）。 */
const val R_THEME_MAKER = "theme-maker"

/** 使用向导（2026-12-06）。三套界面共用同一份页面实现。 */
const val R_GUIDE = "guide"

/** 实验性功能合集（2026-12-18）。设置里的「实验性」入口指向这里，内含步数改写等实验项。 */
const val R_EXPERIMENTAL = "experimental"

/** 计步步数改写（2026-12-06）。实验能力，三套界面共用同一份实现。 */
const val R_WALK_STEPS = "walk-steps"

/** 权限窗（2026-12-12）。权限确认页改为本应用的无障碍服务接管，这里是开启入口。 */
const val R_PERM = "perm-sheet"

/** 作用域说明与一键前往（2026-12-06）。 */
const val R_SCOPE = "scope"

/**
 * 「界面风格」的跳转路由（2026-12-04 补）。
 *
 * ★ 为什么需要它：
 *   手表版与 AI 版把「外观 / 界面风格」发成 `route = "appearance"`（见
 *   wear/WearApp.kt、wear/AiApp.kt 里的 `"appearance" -> WAppearance(...)`），
 *   但 **MIMUX 的路由表里一直没有这一项** —— 于是切到 MIMUX 风格后，
 *   这个路由落不到任何分支，界面直接掉到别处（表现为"点了外观却跳到关于，
 *   还要自己往下滑"）。这里给它一个正式的路由名，MIMUX 侧接住后切到外观 tab。
 */
const val R_APPEARANCE = "appearance"

/*
 * ★ 2026-11-28：开发者选项（含密码门）**已经不在这棵树里了**。
 *
 *   原来这里是两个路由 `dev` / `devgate`，加上 DEV_PASSWORD_SHA256 与
 *   DEV_UNLOCKED 两个常量 —— 结果只有 MIMUX 进得去：手表版 / AI 版的关于页
 *   长按版本条是个空回调，而"从这三套界面里切到另外两套"的入口也各缺一半。
 *
 *   现在它整体搬到 `ui/DevPanel.kt`，由 MainActivity 挂在**三棵树外面**
 *   （DevHost）：三套界面共用同一个密码门、同一份面板、同一个界面风格切换器。
 *   这里的关于页只需要调 `a.openDev()`，不关心具体长什么样。
 */

/** 设置里的两个新页面（2026-11-20）。 */
private const val R_SHORTCUT = "shortcut"
private const val R_MOOD = "mood"
private const val R_UPDATE = "update"

// —— 从 tab 降级成子页的两个入口 ——
private const val R_PERF = "perf"
private const val R_CHARGE = "chargeboost"
private const val R_SETTINGS = "settings"

// —— 安全性：SystemUI 异常监控与三级保底（core/SystemUiGuard.kt）——
private const val R_SAFETY = "safety"

// —— 手表本机功能 ——
private const val R_WEATHER = "weather"
private const val R_TORCH = "torch"
private const val R_TIMER = "timer"

private fun routeTitle(r: String): String = when (r) {
    R_PERF -> "性能选择"
    R_CHARGE -> "快充加速"
    R_SETTINGS -> "软件设置"
    R_CONSOLE -> "命令行"
    R_EYECARE -> "护眼模式"
    R_CAST -> "无线投屏"
    R_SIDEBAR -> "侧边栏"
    R_ABOUT -> "关于"
    R_ISLAND -> "灵动岛"
    R_A11Y -> "无障碍保活"
    R_ROOT -> "命令行"
    R_MARKET -> "市场"
    MARKET_SUBMIT_ROUTE -> "提交到市场"
    MARKET_MINE_ROUTE -> "我的投稿"
    R_THEME -> "主题中心"
    R_WALLPAPER -> "动态壁纸"
    R_THEME_MAKER -> "主题制作器"
    R_GUIDE -> "使用向导"
    R_EXPERIMENTAL -> "实验性"
    ROUTE_SYSTEMUI_ENHANCE -> "SystemUI 增强"
    R_WALK_STEPS -> "步数改写"
    R_PERM -> "权限窗"
    R_SCOPE -> "生效范围"
    R_SAFETY -> "安全性"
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
    val navigation = rememberAppNavigation(initialRoute)
    val tab = navigation.tab
    val route = navigation.route
    var floating by remember { mutableStateOf(a.prefs().getBoolean(KEY_FLOAT_DOCK, false)) }
    // ★ 2026-12-04 需求：底栏是否使用 MIMUX 官方控件。
    //   官方那套是 miuix 的 NavigationBar / FloatingNavigationBar ——
    //   带自己的选中指示器、图标+文字联动、"浮起"时的 DisplayMode 动画。
    //   默认关：现有手绘胶囊是调过的，不想让所有人被迫换掉；
    //   想用官方的在自己打开（且只在悬浮模式下提供这个选项，见外观页）。
    var dockOfficial by remember { mutableStateOf(a.prefs().getBoolean(KEY_DOCK_OFFICIAL, false)) }
    // 2026-12-27：外观 → 液态外观。开启后全应用卡片/顶栏切青音液态玻璃，底栏自动悬浮并重做。
    val liquidLook = remember(GlassState.version) { LiquidLook.isOn(a) }
    val dockFloating = floating || liquidLook

    // ★ 2026-11-20：加了返回栈。
    //   以前只有一个 `route` 变量，返回一律 `navigation.root()` —— 深两层就丢路：
    //     设置 tab → 关于 → 开发者选项 → 返回 ⇒ 直接弹回设置 tab，
    //     关于页被吃掉了，使用者得重新点一遍。
    //   现在 `route` 是当前页，栈里存「来路」，返回就是原路退一级。
    //   栈深只有 3~4（分类 / 功能 / 关于 / 开发者选项 / 市场），用 list 足够。


    // ★ 开发者选项的解锁状态**已经不在这一层了**（见 ui/DevPanel.kt + MainActivity）：
    //   它现在归属于 Activity，三套界面共用同一个「是否已解锁」。
    //   这里保留 no-op 说明，避免以后有人又在前台树里加一份状态导致两处不同步。

    fun navTo(target: String) = navigation.open(target)
    fun navBack() = navigation.back()
    BackHandler(route.isNotEmpty()) { navBack() }

    // ★ 2026-11-28：共享浮层（开发者选项）发来的跳转请求。
    //   浮层在三棵树外面，改不了这里的 route，只能"发请求"；这棵树收到后自己落地。
    //   走 navTo 而不是直接赋值 —— 这样从市场/捷径页返回时会回到关于页，不会莫名弹回 tab。
    val navReq = a.navRequest.value
    LaunchedEffect(navReq) {
        val req = navReq ?: return@LaunchedEffect
        if (req.route.isNotEmpty()) navTo(req.route)
    }

    val inSub = route.isNotEmpty()
    val cur = groups[tab.coerceIn(0, groups.lastIndex)]

    // ★ 覆盖式底栏：底栏不再是 Column 里的一项，而是浮在内容之上。
    //   只有这样，滚动内容才能从半透明玻璃底下穿过 —— 这才是「液态玻璃」的观感来源。
    //   各屏内容底部预留 DOCK_RESERVE，保证最后一项能完整滚出来。
    // ★ 2026-11-28 全局毛玻璃（第 1 步：给玻璃一块可以"透"的底）。
    //   原来这里是一块纯色底 —— 纯色底上的半透明卡片和实心卡片看起来一模一样，
    //   玻璃感根本立不住。换成同色系纵向渐变后，卡片/底栏/浮层的透明度才有意义。
    CompositionLocalProvider(LocalGlassAlpha provides Glass.read(a)) {
    // ★ 2026-12-05：底色也跟随毛玻璃总开关。
    //   关掉时不再铺"染色渐变 + 光斑"，否则壁纸层若在某次重组里没铺满，
    //   会从缝里透出一块淡紫 —— 那就不叫"实色"了。
    val glassOnNow = remember(GlassState.version) { Glass.isOn(a) }
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (glassOnNow || liquidLook) {
                    // 半透明卡片能透出什么，取决于背后有什么颜色（见 glassBackdrop 注释）
                    Modifier.background(glassBackdrop()).glassBlobs()
                } else {
                    Modifier.background(MiuixTheme.colorScheme.background)
                }
            )
    ) {
    // ★ 2026-11-29：**壁纸层**（外观 → 背景）。铺在最底下，
    //   玻璃卡片透过去看到的就是它 —— 没有这一层，通透只是"发灰"。
    com.mimu.ui.pro.ui.design.WallpaperLayer(
        ctx = androidx.compose.ui.platform.LocalContext.current
    )
    Column(Modifier.fillMaxSize()) {
        // ★ 标题栏：分类页显示分类名，子页显示功能名 + 返回箭头。
        // ★ 2026-11-20 需求：设置**回归底栏 tab**，
        //   所以右上角那个齿轮删掉了 —— 同一个目的地挂两个入口，
        //   使用者会分不清「设置」和「分类页里的设置」有什么不一样。
        // ★ 手电筒页不画标题栏：整屏纯白才是灯，顶上留一条深色标题栏就废了。
        // 使用向导自带顶部标题与底部按钮，不叠 AppRoot 的标题栏，否则 224dp 的表盘上会被挤乱。
        val showHeader = if (inSub) route != R_TORCH && route != R_GUIDE else true
        if (showHeader) {
            val headerMod = if (liquidLook) {
                Modifier
                    .fillMaxWidth()
                    .height(LocalWatch.current.headerHeight)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .qyinLiquidGlass(MiuixTheme.colorScheme.surface, 0.15f, RoundedCornerShape(20.dp))
                    .padding(start = 22.dp, end = 12.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .height(LocalWatch.current.headerHeight)
                    // 圆角屏：左上角是弧面，标题必须往内收，否则贴角被裁
                    .padding(start = 30.dp, end = 16.dp)
            }
            Row(
                headerMod,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (inSub) {
                    // ★ 2026-11-29：返回键可以被主题替换（主题包里的 assets.back）。
                    //   有自定义图就画图（不 tint —— 作者给的是彩色成品图）；
                    //   没有就还是官方矢量箭头。判据用 hasThemeArt，避免画个空白。
                    val customBack = com.mimu.ui.pro.ui.design.hasThemeArt("back")
                    // ★ 2026-12-05：返回键按压与 AI 版同款（缩到 0.90，比行更明显 ——
                    //   它是"动作"不是"选择"，反馈该重一点）。
                    val backPress = remember { MutableInteractionSource() }
                    val backPressed by backPress.collectIsPressedAsState()
                    val backSc by animateFloatAsState(
                        targetValue = if (backPressed) MotionSpec.PRESS_SCALE else 1f,
                        animationSpec = UiMotion.press(),
                        label = "mxBackPress"
                    )
                    Box(
                        Modifier
                            .size(30.dp)
                            .graphicsLayer { scaleX = backSc; scaleY = backSc }
                            .clickable(interactionSource = backPress, indication = null) { navBack() }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (customBack) {
                            com.mimu.ui.pro.ui.design.ThemeArtImage("back", Modifier.fillMaxSize())
                        } else {
                            Image(
                                painter = rememberVectorPainter(Icons.AutoMirrored.Filled.ArrowBack),
                                contentDescription = "返回",
                                colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                }
                // ★ 2026-12-05 需求：标题切换动效与 AI 版同款。
                //   原来是 BasicText 直接换字符串 —— 切页时标题"啪"地变了，
                //   而下方内容却在滑/淡入，两者不同步，读起来像画面断了一下。
                //   这里改成 AnimatedContent：标题只淡入 + 从 0.96 起，**不做任何位移**。
                //   为什么不横移：标题是"定位信息"，让它跟着页面滑会暗示"标题也翻页了"，
                //   而实际上它是固定的栏 —— AI 版就是这么处理的，两套统一。
                AnimatedContent(
                    targetState = if (inSub) routeTitle(route) else cur.title,
                    transitionSpec = {
                        val sp = UiMotion.out<Float>(MotionSpec.STANDARD_MS.toInt())
                        (fadeIn(sp) + scaleIn(initialScale = MotionSpec.ENTER_SCALE, animationSpec = sp)) togetherWith
                                fadeOut(sp)
                    },
                    label = "mxTitle",
                    modifier = Modifier.weight(1f)
                ) { t ->
                    BasicText(
                        text = t,
                        modifier = Modifier.fillMaxWidth(),
                        style = TextStyle(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    )
                }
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
                        fromSub || toSub -> UiTransitions.page(navigation.forward, reduced)
                        // ★ 2026-12-05 需求：MIMUX 的 tab 动效与 AI 版完全同款。
                    //   tab() 只是淡入 + 0.98 缩放，克制到几乎看不出在动；
                    //   tabBouncy() 是新页从 0.94 弹上来、damping 0.80 轻微回弹，
                    //   这就是 AI 版"活"的来源。两套界面动效统一，视觉仍各自独立。
                    else -> UiTransitions.tabBouncy(reduced)
                    }
                },
                modifier = Modifier.fillMaxSize(),
                label = "mimuxNav"
            ) { key ->
                    if (key.startsWith("sub:")) {
                        when (key.removePrefix("sub:")) {
                        R_PERF -> PerfScreen(a)
                        R_CHARGE -> ChargeBoostScreen(a)
                        R_SETTINGS -> SettingsScreen(
                            a = a,
                            floating = dockFloating,
                            onFloatingChange = { v ->
                                floating = v
                                a.prefs().edit().putBoolean(KEY_FLOAT_DOCK, v).apply()
                            },
                            go = { navTo(it) }
                        )
                        R_CONSOLE -> ConsoleScreen(a)
                        R_EYECARE -> EyeCareScreen(a)
                        R_CAST -> CastScreen(a)
                        R_SIDEBAR -> SidebarScreen(a)
                        R_ABOUT -> AboutScreen(a) {
                            // 长按版本条 → 开发者选项。
                            // ★ 2026-11-28：入口交给 Activity（a.openDev），
                            //   因为它要浮在三套界面之上 —— 自己 navTo 只会在 MIMUX 里生效，
                            //   手表版 / AI 版就永远进不去（这就是使用者说的"应该也得能进去"）。
                            a.openDev()
                        }
                        R_WEATHER -> WeatherScreen(a)
                        R_TORCH -> TorchScreen(a) { navBack() }
                        R_TIMER -> TimerScreen(a)
                        R_ISLAND -> IslandScreen(a)
                        R_A11Y -> A11yScreen(a)
                        R_ROOT -> RootConsoleScreen(a)
                        R_MARKET -> MarketScreen(a, ::navTo)
                         MARKET_SUBMIT_ROUTE -> MarketSubmitScreen(a, ::navBack)
                         MARKET_MINE_ROUTE -> MarketMineScreen(a, ::navBack)
                        // ★ Beta2.4：主题中心
                        R_THEME -> ThemeCenterScreen(a)
                        R_WALLPAPER -> WallpaperScreen(a)
                        R_THEME_MAKER -> ThemeMakerScreen(a) { navigation.root() }
                        // ★ 2026-12-06：使用向导。直接嵌在 MIMUX 的路由里，
                        //   首次启动由 MainActivity 用初始路由打开，之后从「设置」进。
                        R_SCOPE -> ScopeScreen(a)
                        R_SAFETY -> SafetyScreen(a)
                        // ★ 2026-12-18：设置 → 实验性 的落点页；里面再进步数改写等实验项。
                        R_EXPERIMENTAL -> ExperimentalScreen(a) { navTo(it) }
                        ROUTE_SYSTEMUI_ENHANCE -> SystemUiEnhanceScreen(a)
                        R_WALK_STEPS -> WalkStepsScreen(a)
                        R_PERM -> PermSheetScreen(a)
                        R_GUIDE -> GuideScreen(a) {
                            com.mimu.ui.pro.core.Onboarding.markDone(a)
                            navigation.root()
                        }
                        // ★ 2026-12-04 修复：接住「界面风格」这个路由。
                        //   手表版 / AI 版把外观发成 route="appearance"，MIMUX 原来没有这一项，
                        //   导致切到 MIMUX 后点了外观会掉到关于页、还得手动往下滑。
                        //   外观在 MIMUX 里是**独立 tab 不是子页**，所以切 tab 并清空 route。
                        R_APPEARANCE -> {
                            val lookIdx = Catalog.groups.indexOfFirst { it.key == "look" }
                            if (lookIdx >= 0) navigation.selectTab(lookIdx) else navigation.root()
                        }
                        // 设置里的新页面
                        R_SHORTCUT -> SettingsShortcutScreen(a)
                        R_MOOD -> MoodScreen(a)
                        R_UPDATE -> UpdateScreen(a)
                        }
                    } else {
                        // ★ 2026-11-20：设置已经是一个独立 tab，但它不是「功能清单」，
                        //   所以不走 CategoryScreen，直接渲染完整设置页
                        //   （运行环境 / 外观 / 底栏 / 启动体验 / 关于 …）。
                        // Keep the outgoing tab intact until its transition finishes.
                        val contentTab = key.removePrefix("tab:").toIntOrNull() ?: 0
                        val cur = groups[contentTab.coerceIn(0, groups.lastIndex)]
                        if (cur.key == "look") {
                            // 外观 tab = 独立排版页（风格 / 主题 / 背景 / 玻璃 / 底栏）
                            AppearanceScreen(
                                a = a,
                                floating = dockFloating,
                                liquidLook = liquidLook,
                                onFloatingChange = { v ->
                                    floating = v
                                    a.prefs().edit().putBoolean(KEY_FLOAT_DOCK, v).apply()
                                },
                                officialDock = dockOfficial,
                                onOfficialDockChange = { v ->
                                    dockOfficial = v
                                    a.prefs().edit().putBoolean(KEY_DOCK_OFFICIAL, v).apply()
                                },
                                go = { navTo(it) }
                            )
                        } else if (cur.direct == "market") {
                            // 市场这一格没有列表，点进来就是市场页本身
                            MarketScreen(a, ::navTo)
                        } else if (cur.key == "settings") {
                            SettingsScreen(
                                a = a,
                                floating = dockFloating,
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
                                showStatus = contentTab == 0,
                                go = { target ->
                                    when (target) {
                                        // 加载态已整体下线（连页面一起删了），这里不留死分支
                                        "loadanim" -> Unit
                                        // 「界面风格」现在住在外观 tab 里：不另开子页，直接切过去
                                        "appearance" -> {
                                            val i = groups.indexOfFirst { it.key == "look" }
                                            if (i >= 0) navigation.selectTab(i)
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
            if (fadeH > 0.dp && route != R_GUIDE) {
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
        // ★ 2026-11-28：底栏区域加一层渐隐。
        //
        //   底栏是半透明玻璃（贴底 0.94 / 悬浮 0.80），内容滚到它下面时会**透过胶囊显形**：
        //   真机截图里能清楚看到「运行环境」那张卡的灰字压在「系统 / 应用」上，
        //   读起来像两行文字叠在一起（使用者对这类"糊"是最敏感的）。
        //
        //   这里不改玻璃的透明度 —— 那是「液态玻璃」的观感来源，也是使用者要的 ——
        //   而是在它下面铺一条 background → transparent 的渐变，
        //   让内容滚到这一带先淡出，既保住观感，又不会出现两行字重叠。
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            // 液态外观同样保留底栏渐隐：内容滚到玻璃底栏前先淡入页面背景，
            // 否则卡片的文字会透进青音玻璃里，和底栏标签叠成两行字。
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(if (liquidLook) 104.dp else 88.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.42f to MiuixTheme.colorScheme.background.copy(alpha = 0.90f),
                            1f to MiuixTheme.colorScheme.background
                        )
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                BottomBar(
                    floating = dockFloating,
                    tab = tab,
                    onTab = { navigation.selectTab(it) },
                    official = dockOfficial,
                    liquid = liquidLook
                )
            }
        }
    }
    }
    }   // CompositionLocalProvider(LocalGlassAlpha)
}

/**
 * 底栏：**miuix 官方胶囊选项卡**（`TabRow`）。
 *
 * ★ 2026-11-15 重写（需求：「选项卡使用官方的胶囊选项卡」）：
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
    onTab: (Int) -> Unit,
    official: Boolean = false,
    liquid: Boolean = false
) {
    // 标签取自 Catalog 的 short 短名：加分类只改 FeatureCatalog 一处，底栏自动跟着变
    val labels = Catalog.groups.map { it.short }

    // ★ 2026-12-27：液态外观开启时，底栏强制走悬浮形态并用青音液态玻璃重做。
    //   官方悬浮/贴底控件不再覆盖它，避免旧不透明底把青音玻璃盖掉。
    if (liquid) {
        val shape = RoundedCornerShape(26.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.14f),
                    spotColor = Color.Black.copy(alpha = 0.24f)
                )
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .clip(shape)
                    .qyinLiquidGlass(MiuixTheme.colorScheme.surface, 0.58f, shape)
            ) {
                BoxWithConstraints(
                    Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 7.dp)
                ) {
                    val segmentW = maxWidth / labels.size.coerceAtLeast(1)
                    val indicator = remember { Animatable(0f) }
                    LaunchedEffect(tab) {
                        indicator.animateTo(tab.toFloat(), UiMotion.out(MotionSpec.STANDARD_MS.toInt()))
                    }
                    val selShape = RoundedCornerShape(18.dp)
                    Box(
                        Modifier.offset(x = segmentW * indicator.value)
                            .width(segmentW).fillMaxHeight()
                            .padding(horizontal = 2.dp)
                            .clip(selShape)
                            .qyinLiquidGlass(MiuixTheme.colorScheme.primary, 0.72f, selShape)
                    )
                    Row(Modifier.fillMaxSize()) {
                        labels.forEachIndexed { i, label ->
                            val on = i == tab
                            val pillPress = remember { MutableInteractionSource() }
                            val pillPressed by pillPress.collectIsPressedAsState()
                            val pillSc by animateFloatAsState(
                                targetValue = if (pillPressed) MotionSpec.PRESS_SCALE else if (on) 1f else 0.98f,
                                animationSpec = UiMotion.press(),
                                label = "liquidDockPress"
                            )
                            Box(
                                modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 2.5.dp)
                                    .graphicsLayer { scaleX = pillSc; scaleY = pillSc }
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable(interactionSource = pillPress, indication = null) { onTab(i) },
                                contentAlignment = Alignment.Center
                            ) {
                                BasicText(
                                    text = label,
                                    style = TextStyle(
                                        fontSize = 11.5.sp,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (on) Color.White
                                                else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // ★ 2026-12-04 需求：可选用 MIMUX 官方导航控件。
    //   官方那套在悬浮形态下就是 FloatingNavigationBar —— 它自带
    //   "浮起/贴合"的 DisplayMode 过渡、选中指示器、图标文字联动，
    //   比手绘胶囊更像一个"系统组件"。默认仍走手绘（那是调过的），
    //   想换的人在外观页打开。
    if (official) {
        val icons = Catalog.groups.map { it.icon }
        if (floating) {
            // ★ 2026-12-05 二轮修复（反馈「悬浮起来一大片、还是半透明」）：
            //   官方 FloatingNavigationBar 的默认外观就是"大块半透明浮层" ——
            //   它是给手机设计的，那层半透光晕在 368px 的表盘上会把整屏压花。
            //   两件事一起改：
            //     ① 传不透明的 surface 色，背景不再透上来；
            //     ② 高度压到 54dp、四周留白收到最小，只保留"一条栏"的体积。
            top.yukonga.miuix.kmp.basic.FloatingNavigationBar(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .height(54.dp),
                color = MiuixTheme.colorScheme.surface,
                cornerRadius = 18.dp
            ) {
                labels.forEachIndexed { i, label ->
                    FloatingNavigationBarItem(
                        selected = i == tab,
                        onClick = { onTab(i) },
                        icon = icons[i],
                        label = label
                    )
                }
            }
        } else {
            // 贴底形态的官方控件：NavigationBar 本身就是"贴着底边的一整条"，
            // 只压高度，不改配色（它默认就用 surface）。
            top.yukonga.miuix.kmp.basic.NavigationBar(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
            ) {
                labels.forEachIndexed { i, label ->
                    NavigationBarItem(
                        selected = i == tab,
                        onClick = { onTab(i) },
                        icon = icons[i],
                        label = label
                    )
                }
            }
        }
        return
    }

    // 胶囊选项卡本体（两种形态共用同一份，只有外面那层壳不同）
    val row: @Composable () -> Unit = {
        // ★ 2026-11-28 需求：「选项卡要分开，不要连在一起」。
        //   原来用库的 TabRow —— 五个分类挤在一整条胶囊里，选中态只是其中一个
        //   色块，视觉上像「一个大开关」。手表屏幕小，分开的独立胶囊反而更好点。
        //   现在改成 Row + 每个标签一枚独立胶囊，间距 5dp。
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).height(34.dp)
        ) {
            val segmentW = maxWidth / labels.size.coerceAtLeast(1)
            // BottomBar is removed while a page is open. Recreate the indicator at the first
            // slot, then let it travel back to the remembered tab as the page returns.
            val indicator = remember { Animatable(0f) }
            LaunchedEffect(tab) {
                indicator.animateTo(tab.toFloat(), UiMotion.out(MotionSpec.STANDARD_MS.toInt()))
            }
            Box(
                Modifier.offset(x = segmentW * indicator.value)
                    .width(segmentW).fillMaxHeight()
                    .clip(RoundedCornerShape(11.dp))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.16f))
            )
            Row(Modifier.fillMaxSize()) {
                labels.forEachIndexed { i, label ->
                    val on = i == tab
                    val pillPress = remember { MutableInteractionSource() }
                    val pillPressed by pillPress.collectIsPressedAsState()
                    val pillSc by animateFloatAsState(
                        targetValue = if (pillPressed) MotionSpec.PRESS_SCALE else if (on) 1f else 0.98f,
                        animationSpec = UiMotion.press(),
                        label = "mxDockPress"
                    )
                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 2.5.dp)
                            .graphicsLayer { scaleX = pillSc; scaleY = pillSc }
                            .clip(RoundedCornerShape(11.dp))
                            .clickable(interactionSource = pillPress, indication = null) { onTab(i) },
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
    }

    if (!floating) {
        // ★ 2026-12-27 修正：未开悬浮时底栏必须贴死屏幕底部。
        //   旧实现为了和悬浮形态统一，内缩 12dp/6dp 并包 22dp 圆角，看起来像悬浮；
        //   现在恢复通栏实色底 + 顶部细分隔线，完全落地。
        Column(
            Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            )
            row()
        }
    } else {
        // ★ 2026-12-04 修复「悬浮模式只改了高度、效果不足」：
        //   原来贴底和悬浮的差别只有 padding 12→14、圆角 22→28、alpha 0.72→0.80，
        //   实际观感几乎一样。现在悬浮形态补三件事，让它真的"浮"起来：
        //     ① 一层柔和外阴影（贴底形态没有，因为贴底本来就不该有影子）
        //     ② 左右内缩更大（20dp），四周留白把底栏和内容切开
        //     ③ 底部再多留 6dp，手势条区域不打架
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = RoundedCornerShape(28.dp),
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.18f)
                )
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
    // ★ 2026-11-28 需求「全量毛玻璃 + 透明度可调」：
    //   透明度统一从这里取（设置 → 外观 → 毛玻璃浓度）。默认 82%，
    //   比原来写死的 0.74~0.94 中间值更"玻璃"，但不会透到看不清字。
    //   各调用点传的 alpha 仍然作为「这一处的基准」，使用者设置只做整体缩放。
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // ★ 2026-11-29：原来 remember{} 不带 key，滑块拖完这一层不会重组，
    //   表现为"松手没反应，要退出重进"。现在跟随 GlassState.version 重新取值。
    val userPct = remember(GlassState.version) {
        ctx.getSharedPreferences("mimu_settings", 0).getInt("glass_alpha", 82)
    }
    // ★ 2026-12-05 需求：外观里新增「毛玻璃效果」总开关。
    //   关掉时整个程序不再有任何玻璃质感 —— 不走 frostedGlass（颗粒 + 高光 + 半透），
    //   直接用主题的 surface 实色铺满。这样"想清爽"的人一眼就看得见变化，
    //   而不是拖了滑杆还得猜有没有生效。
    val glassOn = remember(GlassState.version) {
        ctx.getSharedPreferences("mimu_settings", 0).getBoolean("glass_on", true)
    }
    // ★ 液态玻璃 2.0：外观开关打开且未被 SystemUiGuard 保底停用 → 走真实 GLSL
    //   模糊 + 折射玻璃层（复用 SystemUI 侧同一套 shader）；内容布局不变。
    if (AppGlass.active(ctx)) {
        RealGlassSurface(
            modifier = modifier,
            cornerDp = LocalWatch.current.cardRadius.value
        ) {
            content()
        }
        return
    }
    if (!glassOn) {
        // ★ 2026-12-05：实色形态。
        //   只铺 surface 的话，实色栏压在实色底上会「消失」——看不出这里有一层浮起来的东西。
        //   所以补一条 6% 的极细分隔线，既保持"实色"又保留这一层的边界。
        Box(
            modifier
                .clip(actual)
                .background(MiuixTheme.colorScheme.surface)
                .border(1.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f), actual)
        ) {
            content()
        }
        return
    }
    val eff = (alpha * (userPct / 82f)).coerceIn(0.35f, 0.99f)
    // ★ 2026-11-29：不再只是"半透明白 + 描边"，改成统一的磨砂玻璃：
    //   颗粒 + 顶部高光 + 底部沉降（见 design/Glass.kt 的 frostedGlass）。
    //   API 27 上没有真模糊，颗粒和高光是唯一能做出"材质"的手段。
    Box(modifier.qyinGlass(MiuixTheme.colorScheme.surface, eff, actual)) {
        content()
    }
}

/**
 * 独立的「长椭圆」选项卡片。
 *
 * MIMUX 的列表不是「一张大卡 + 分隔线」，而是**每项一枚圆角胶囊**、
 * 项与项之间留 8dp 空隙。这就是使用者要的「长椭圆选项」。
 */
@Composable
private fun ItemCard(content: @Composable () -> Unit) {
    // ★ 圆角走 token：MIMUX 18dp（HyperOS 卡片的克制感），手表版 16dp。
    //   之前不传 cornerRadius，用库默认值，在 184dp 宽的屏幕上一眼就显得"胖"。
    LiquidCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = LocalWatch.current.cardRadius
    ) { content() }
    Spacer(Modifier.height(LocalWatch.current.itemGap))
}

@Composable
private fun SectionTitleMx(text: String) {
    // ★ 2026-11-28 UI 收口：改用 miuix 官方的 SmallTitle —— 分组标题的排版交给库管。
    // ★ 2026-12-18 再收口：排版细节转由 design/Hx.kt 的 HxSectionTitle 统一维护，
    //   与 SubScreens 的 SectionTitle 共用同一份实现（两处原先 padding 不一致）。
    HxSectionTitle(text)
}

/**
 * 分类页的一行：标题 + 副标题。
 *
 * ★ 2026-12-18 恢复官方控件：之前因为旧版 BasicComponent 的 summary 单行裁切，
 *   这一行被改成手写 Row + BasicText + 自绘箭头（还自己做了缩放动画）。
 *   0.9.5 的官方 ArrowPreference 已能正常换行并自带完整按压反馈，
 *   现回归官方组件 —— 排版、右箭头、涟漪都与其余列表行一致。
 */
@Composable
private fun CategoryRow(title: String, summary: String, onClick: () -> Unit) {
    ArrowPreference(
        title = title,
        summary = summary,
        onClick = onClick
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
    // ★ 2026-11-28 补电池：反馈「电池信息读不到」。
    //   电量 / 充电状态 / 电压走 BatteryManager + ACTION_BATTERY_CHANGED（sticky），
    //   普通应用就能读，不需要 root，也不会有 SELinux 拒绝。
    // ★ 2026-12-04 精简：电池电量与电压不再进状态卡。
    //   这两项在下面的「充电」行里本来就有，重复显示把卡片撑到三行半，
    //   一屏里挤掉了近两个功能条目 —— 状态卡是"一眼看到现在怎么样"，
    //   不是仪表盘，多一行就多一份负担。电量想看可以去系统状态栏。
    return PerfEngine.MODE_NAME[PerfEngine.readMode(a)] + " · " +
            PerfEngine.currentFreqGhz() + " GHz · " + PerfEngine.onlineCores() + " 核在线"
}

/** 卡片右下角的「心跳时间」，用来证明数据是活的（每 2 秒跳一次）。 */
private fun nowHms(): String =
    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

/**
 * 运行环境快照：一次 su 同时拿到 root / Vector / 模块启用三件事。
 *
 * ★ 为什么合并成一条命令：
 *   原来 Root.available() / 框架检测 / 模块启用检测 各起一个 su，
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
                "模块环境　─ 未检测（需要 Root）\n" +
                "系统设置　✗ 不可用\n\n" +
                "没有 Root：性能选择写不了 sysfs，模块环境无法启动，" +
                "系统设置里不会出现 MIMU Pro 入口。"
    } else {
        "Root　　　✓ 已授权\n" +
                "模块环境　" + (if (lsp) "✓ 已安装" else "✗ 未安装") + "\n" +
                "系统设置　" + when {
            !lsp -> "✗ 不可用"
            !mod -> "✗ 未在管理器中启用"
            else -> "✓ 就绪（重新进入设置后生效）"
        }
    }
}

@Composable
private fun StatusCard(a: MainActivity) {
    LiquidCard(Modifier.fillMaxWidth()) {
        // ★ 2026-11-28 反馈：卡片太挤，内边距 16/14 撑到 20/18
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // ★ 2026-11-28 原话：「实时状态卡里面的 MIMU Pro 太小了，比其他的还小」。
                //   16sp → 19sp + SemiBold：它是这张卡的**标题**，本来就该比下面的读数重一档。
                BasicText(
                    text = "MIMU Pro",
                    style = TextStyle(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                )
                Spacer(Modifier.width(8.dp))
                // ★ 版本号跟着标题往左放，右上角刻意留空：
                //   这个 ROM 的悬浮球（com.hsc.floatmultitask，窗口 "g"）
                //   固定浮在屏幕右上角 [308,0]-[368,60]，放那儿会被整个盖住。
                // ★ 版本号改成读 BuildConfig：原来写死 "2.0.0"，和真实版本差了三个大版本，
                //   属于「界面上的描述和实现不符」，使用者会当成 bug。
                // 版本号：浅主色底的小胶囊，和标题拉开层次（以前是一串裸小字）
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    BasicText(
                        text = BuildConfig.VERSION_NAME,
                        style = TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary
                        )
                    )
                }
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
                // ★ 2026-11-28 需求去掉「更新 HH:mm:ss」——它只是证明数据在跳，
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
 * ★ 这是 2026-11-14 改版的核心：使用者明确要求「按分类分成几个页面，不是几个选项」，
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

        // ★ 2026-11-28 需求（参考 Apple Watch）：
        //   「卡片从大到小，慢慢变小」—— 每项独立成卡，按它离屏幕中心的位置缩放，
        //   越靠近中心越完整，滚到边缘时缩小并变淡。用 graphicsLayer 做，
        //   只影响绘制不影响布局，滚动时不会引起重排。
        group.items.forEach { f ->
            LiquidCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 7.dp)
            ) {
                CategoryRow(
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
//  ② 动态壁纸（2026-12-20 从外观页收进「实验性」）
// =====================================================================

@Composable
internal fun WallpaperScreen(a: MainActivity) {
    var bgVer by remember { mutableStateOf(0) }
    val bgCtx = androidx.compose.ui.platform.LocalContext.current
    var bgIdx by remember(bgVer) { mutableStateOf(com.mimu.ui.pro.ui.design.Wallpaper.index(bgCtx)) }
    var bgMotion by remember(bgVer) { mutableStateOf(com.mimu.ui.pro.ui.design.Wallpaper.motion(bgCtx)) }
    var bgFast by remember(bgVer) { mutableStateOf(com.mimu.ui.pro.ui.design.Wallpaper.motionFast(bgCtx)) }
    val pickWall = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            if (com.mimu.ui.pro.ui.design.Wallpaper.setCustom(bgCtx, uri)) {
                bgVer++
                android.widget.Toast.makeText(bgCtx, "自定义壁纸已应用", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                android.widget.Toast.makeText(bgCtx, "壁纸读取失败，请换一张图片", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    HxPage {
        SectionTitleMx("动态壁纸")
        ItemCard {
            BasicText(
                text = "内置壁纸",
                modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                style = TextStyle(fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurface)
            )
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(com.mimu.ui.pro.ui.design.Wallpaper.presets) { p ->
                    val i = com.mimu.ui.pro.ui.design.Wallpaper.presets.indexOf(p)
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.verticalGradient(listOf(p.top, p.bottom)))
                            .border(
                                width = if (i == bgIdx) 2.dp else 1.dp,
                                color = if (i == bgIdx) MiuixTheme.colorScheme.primary
                                else Color.White.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                bgIdx = i
                                com.mimu.ui.pro.ui.design.Wallpaper.setPreset(bgCtx, i, bgMotion, bgFast)
                                bgVer++
                                android.widget.Toast.makeText(bgCtx, "壁纸已切换：${p.name}", android.widget.Toast.LENGTH_SHORT).show()
                            }
                    )
                }
            }
            HxDivider()
            HxSwitchRow(
                title = "动态背景",
                summary = if (bgMotion) "缓慢流动（开销很小）" else "静止渐变",
                checked = bgMotion,
                onCheckedChange = { v ->
                    bgMotion = v
                    if (!v) bgFast = false
                    com.mimu.ui.pro.ui.design.Wallpaper.setPreset(bgCtx, bgIdx, v, fast = if (v) bgFast else false)
                    bgVer++
                    android.widget.Toast.makeText(bgCtx, if (v) "动态背景已开启" else "动态背景已关闭", android.widget.Toast.LENGTH_SHORT).show()
                }
            )
            HxDivider()
            HxSwitchRow(
                title = "激进动态",
                summary = if (bgFast) "1.4 秒一次往复 · 幅度更大" else "关闭（保持温和）",
                checked = bgFast,
                onCheckedChange = { v ->
                    bgFast = v
                    // 打开激进动态时同步打开动态背景，否则「激进动态」亮了却看不到任何变化。
                    if (v) bgMotion = true
                    com.mimu.ui.pro.ui.design.Wallpaper.setPreset(
                        bgCtx, bgIdx, bgMotion, fast = v
                    )
                    bgVer++
                    android.widget.Toast.makeText(bgCtx, if (v) "激进动态已开启" else "激进动态已关闭", android.widget.Toast.LENGTH_SHORT).show()
                }
            )
            HxDivider()
            BasicComponent(
                title = "自定义图片",
                summary = if (com.mimu.ui.pro.ui.design.Wallpaper.hasCustom(bgCtx)) "已选择 · 点此更换" else "从相册选一张",
                onClick = { pickWall.launch("image/*") }
            )
            HxDivider()
            BasicComponent(
                title = "恢复默认",
                summary = "回到雾蓝渐变",
                onClick = {
                    com.mimu.ui.pro.ui.design.Wallpaper.setPreset(bgCtx, 0, false, fast = false)
                    bgIdx = 0; bgMotion = false; bgFast = false; bgVer++
                    android.widget.Toast.makeText(bgCtx, "已恢复默认壁纸", android.widget.Toast.LENGTH_SHORT).show()
                }
            )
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
    // 3.1.1：激进模式默认折叠；当前正处在激进档位时自动展开，用户能看到当前选中项。
    var aggrOpen by remember { mutableStateOf(mode >= PerfEngine.MODE_AGGR_POWER) }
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
        // ★ 2026-12-20：状态卡与下面的选项卡统一圆角与间距（之前圆角用库默认、
        //   且卡后不留间距，卡片贴在一起、大小不一致）。
        LiquidCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = LocalWatch.current.cardRadius
        ) {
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
        Spacer(Modifier.height(LocalWatch.current.itemGap))

        // ★ 2026-12-20：激进模式开关改用 MIMUX 官方 Switch（SwitchPreference），
        //   不再用「打开 / 收起」文字按钮。开关展开 / 收起下方两个激进档位。
        ItemCard {
            HxSwitchRow(
                title = "激进模式",
                summary = when {
                    aggrOpen -> "已展开 · 下方列出两个激进档位"
                    mode >= PerfEngine.MODE_AGGR_POWER -> "正在使用：${PerfEngine.MODE_NAME[mode]}"
                    else -> "极端省电 / 极端性能（谨慎使用）"
                },
                checked = aggrOpen,
                onCheckedChange = { v -> aggrOpen = v }
            )
        }
        AnimatedVisibility(
            visible = aggrOpen,
            enter = fadeIn(UiMotion.out(MotionSpec.STANDARD_MS.toInt())) +
                    expandVertically(UiMotion.out(MotionSpec.STANDARD_MS.toInt())),
            exit = fadeOut(UiMotion.out(MotionSpec.STANDARD_MS.toInt())) +
                    shrinkVertically(UiMotion.out(MotionSpec.STANDARD_MS.toInt()))
        ) {
            Column {
                for (i in PerfEngine.MODE_AGGR_POWER..PerfEngine.MODE_AGGR_PERF) {
                    ItemCard {
                        BasicComponent(
                            title = PerfEngine.MODE_NAME[i],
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
                LiquidCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = LocalWatch.current.cardRadius
                ) {
                    BasicText(
                        text = "激进档位会强制锁死频率；激进省电只保留两核。若检测到电池电流剧烈变化，灵动岛会弹出提醒，可直接选择「立即关闭」恢复均衡档。",
                        modifier = Modifier.padding(16.dp),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            lineHeight = 17.sp
                        )
                    )
                }
                Spacer(Modifier.height(LocalWatch.current.itemGap))
            }
        }

        SectionTitleMx("调度档位")
        // 主列表只展示三档常规模式；激进档位收在最上方「激进模式」开关里。
        PerfEngine.MODE_NAME.take(3).forEachIndexed { i, name ->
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
        LiquidCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = LocalWatch.current.cardRadius
        ) {
            BasicText(
                text = "节能 / 均衡按本机可用档位锁定频率，四核全程在线，后台限 2 核；高性能放开到峰值、由调度器按负载升降，四核全开。写入即时生效，无需重启。",
                modifier = Modifier.padding(16.dp),
                style = TextStyle(
                    fontSize = 11.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    lineHeight = 17.sp
                )
            )
        }
        Spacer(Modifier.height(LocalWatch.current.itemGap))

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
    // 手表版明暗已随「外观」页搬走（见 AppearanceScreen）

    // ★ 2026-11-22 重构：页面骨架收到 HxPage 里。
    //   滚动、底部留白（避开悬浮导航栏）、左右边距三件事原来每个页面各写一遍，
    //   现在只在 design/Hx.kt 里维护一处。以后调页面边距不用再翻十几个文件。
    // ★ 2026-11-29 更正：搜索框**只属于系统设置**（通过模块注入），
    //   MIMU Pro 自己的设置页不再放一个重复的搜索框。
    //   上一版误把它做进了 App 内，等于做了两个入口、却只有一个能用 ——
    //   使用者要的是"系统设置里能搜到设置项"，不是"App 里能搜自己的设置"。

    HxPage {
        // ★ 2026-11-20 需求：「关于」和「诊断」合并成一页，并且**住在设置里**。
        //   放在最上面而不是最下面 —— 使用者找版本号/致谢时第一眼就能看到，
        //   藏在设置页最底部要滚半天，等于没有。
        //
        // ★ 2026-11-20 二次修正：这里改成**按目录遍历**，不再手写单个条目。
        //   第一版是硬编码的「关于」一行，结果新加的「设置捷径」「应用更新」
        //   只进了 Catalog、没进界面 —— 关于页统计显示 19 项，设置页却只有 1 行。
        //   现在 Catalog 里加什么，这里就自动多一行，不会再漏。
        // ★ 2026-12-04 需求：开发者选项常驻后，设置页顶部出现直达入口。
        //   只在常驻开关打开时出现 —— 关掉就恢复"长按版本号"的隐藏入口。
        if (a.prefs().getBoolean("dev_persist", false)) {
            SectionTitleMx("开发者选项")
            HxRow(
                title = "开发者选项",
                summary = "已常驻 · 点此打开",
                onClick = { a.openDev() }
            )
        }

        SectionTitleMx("关于")
        ItemCard {
            Catalog.group("settings")?.items?.forEachIndexed { i, f ->
                if (i > 0) HxDivider()
                // ★ 2026-12-18：CategoryRow 已恢复官方 ArrowPreference（见函数注释）。
                CategoryRow(
                    title = f.title,
                    summary = f.summary,
                    onClick = { go(f.route) }
                )
                // ★ 2026-12-18 需求：在「实验性」选项下方配一行小字说明。
                if (f.route == R_EXPERIMENTAL) {
                    BasicText(
                        text = "实验性功能尚未完善，可能出现不稳定的情况。",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 9.dp),
                        style = TextStyle(
                            fontSize = 10.5.sp,
                            lineHeight = 15.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                }
            }
        }

        // ★ 安全性：SystemUI 异常监控与三级保底（core/SystemUiGuard.kt，页面见 SafetyScreen.kt）
        SectionTitleMx("安全性")
        HxRow(
            title = "异常监控",
            summary = "系统界面异常时逐级保底 · 可一键恢复",
            onClick = { go(R_SAFETY) }
        )

        // ★ 运行环境：把 root / Vector 的真实状态摊开。
        //   之前这些功能失败是静默的，使用者点了没反应会以为是 bug。
        //
        // ★ 现在是**实时**的（每 3 秒重测一次）：授权状态可能在 App 运行期间变化
        //   （Magisk/KSU 弹窗授权、Vector 里刚勾上模块），只测一次就会一直显示旧结论。
        SectionTitleMx("运行环境")
        var envText by remember { mutableStateOf("检测中…") }
        LaunchedEffect(Unit) {
            while (true) {
                envText = withContext(Dispatchers.IO) { readEnvSnapshot() }
                delay(3_000L)
            }
        }
        // ★ 这一张是「运行环境」的实时快照卡（root / 模块 / 作用域）。
        //   2026-11-28 整理外观区块时被误删过一次，已补回 —— 它和下面的外观设置不是一回事，
        //   别当成重复卡片再删。
        LiquidCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = LocalWatch.current.cardRadius
        ) {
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
        Spacer(Modifier.height(LocalWatch.current.itemGap))

        SectionTitleMx("功能开关")
        // ★ 2026-12-04 新增：系统设置搜索的总开关。
        //   这条搜索是注入到「系统设置」里的（见 hook/SettingsSearchHook），
        //   所以开关状态走系统属性而不是 SharedPreferences —— 那个进程读不到我们的偏好。
        //   改完要重进一次系统设置才生效（Hook 只在 Activity 创建时挂一次）。
        var searchOn by remember {
            mutableStateOf(
                runCatching {
                    val cl = Class.forName("android.os.SystemProperties")
                    val get = cl.getMethod("get", String::class.java)
                    (get.invoke(null, "persist.mimupro.settings_search") as? String) != "0"
                }.getOrDefault(true)
            )
        }
        HxSwitch(
            title = "系统设置搜索",
            summary = "在系统设置主页底部放置搜索入口，点击进入独立搜索页，可直达具体设置页（改完重进系统设置生效）",
            checked = searchOn,
            onCheckedChange = { v ->
                searchOn = v
                Root.setProp("persist.mimupro.settings_search", if (v) 1 else 0)
            }
        )
        HxSwitch(
            title = "运行日志",
            summary = "将运行状态写入日志，便于排查问题",
            checked = debug,
            onCheckedChange = { v ->
                debug = v
                a.prefs().edit().putBoolean("debug_log", v).apply()
                Root.setProp("persist.mimupro.debug", if (v) 1 else 0)
            }
        )

        // ★ 2026-11-20：这里原来挂着一张「版本」卡片，内容（版本名 / 技术栈）
        //   现在全部搬进「关于」页了 —— 同一个信息在两处重复，
        //   改一处忘另一处就会自相矛盾。设置页只留可以动手的开关。

        Spacer(Modifier.height(24.dp))
    }
}

// =====================================================================
//  ③-a2 「外观」独立页（2026-11-29）
// =====================================================================
//
// ★ 为什么搬到这儿：这些选项以前散在「设置」页里 —— 界面风格、主题中心、
//   背景壁纸、毛玻璃浓度、手表版明暗、底栏形态，全在「设置」里排了一大串。
//   使用者原话是「关于外观的应该全部都在外观里面啊，怎么一大堆都在设置里面」。
//
//   这里的原则：**凡是改变"看起来什么样"的，都归外观**；
//   「设置」只留"跟系统打交道"的东西（运行环境 / 保活 / 调试日志）。
//
// ★ 底栏那个开关也搬过来了：它改的是底栏的形态，属于外观，不属于系统设置。
@Composable
private fun AppearanceScreen(
    a: MainActivity,
    floating: Boolean,
    liquidLook: Boolean,
    onFloatingChange: (Boolean) -> Unit,
    officialDock: Boolean,
    onOfficialDockChange: (Boolean) -> Unit,
    go: (String) -> Unit
) {
    var watchTheme by remember { mutableStateOf(WatchThemePref.read(a)) }
    var liquidLookOn by remember { mutableStateOf(LiquidLook.isOn(a)) }

    HxPage {
        SectionTitleMx("外观")
        // ★ 2026-11-14 回归修复：切风格的开关原来住在旧「主页」上，主页按分类改版删掉后
        //   这个入口就没了 —— 从 MIMUX 里再也切不到手表版 / AI 版。现在放回设置页，
        //   并且做成「一行三选一」，比原来的两个开关更直白。
        ItemCard {
            // ★ 2026-11-20 曾经把 AI 自绘版从日常入口撤下（当时使用者觉得它和 MIMUX 太像）。
            // ★ 2026-11-28 又放回来了（需求"三套风格都得能进去"）：
            //   现在三套界面**处处都齐** —— 这里三选一、开发者选项里也有三选一，
            //   手表版与 AI 版的外观页同样补齐三项（以前那两页各缺一项，
            //   于是"切到某套界面后就回不去"）。
            UiStyle.values().forEach { style ->
                if (style != UiStyle.values().first()) HxDivider()
                // ★ 2026-12-04 需求：开关改用官方控件。
                //   原来这里是 BasicComponent + endActions{ Switch } 手拼的，
                //   裸 Switch 在 endActions 里的尺寸与配色跟官方行不一致
                //   （轨道偏小、选中色不跟随主题），看起来就是"外观异常"。
                // ★ 2026-12-18：改走统一的 HxSwitchRow（显式钉死开关配色，三套界面同一份），
                //   不再直接裸用 SwitchPreference —— 后者依赖色板默认值，色板一被误改就全体走样。
                HxSwitchRow(
                    title = style.label,
                    // 描述只有一份：core/StylePref.kt 里的 UiStyle.blurb（三套界面共用）
                    summary = style.blurb,
                    checked = a.uiStyleState.value == style,
                    onCheckedChange = { v -> if (v) a.setUiStyle(style) }
                )
            }
        }
        // ★ 2026-12-20：主题中心、动态壁纸已收进「实验性」（见 ExperimentalScreen），
        //   外观页不再重复摆放。

        // ★ 2026-11-29 重做「毛玻璃浓度」：
        //   旧版有个"自动关闭"的坑 —— 开关的 checked 是 `glass >= 70`，
        //   滑块一拖到 60 开关就自己变成关闭态（看起来像"被强制关掉了"），
        //   而且 steps=5 让 40–100 只剩 6 档，手感是"一格一格跳"。
        //   现在：连续滑块 30–100，去掉那个会自己变的开关，数值直接显示在卡片里。
        var glass by remember { mutableStateOf(a.prefs().getInt("glass_alpha", 82)) }
        var glassOn by remember { mutableStateOf(a.prefs().getBoolean("glass_on", true)) }

        // ★ 2026-12-27 需求：新增「液态外观」。开启后应用内几乎所有卡片/列表/顶栏
        //   切换为青音液态玻璃（Quality.HIGH 水晶材质），底栏强制悬浮并用青音重做。
        SectionTitleMx("液态外观")
        HxSwitch(
            title = "液态外观",
            summary = if (liquidLookOn) {
                "已开启 · 应用内卡片/列表/顶栏为青音液态玻璃，底栏自动悬浮"
            } else {
                "关闭 · 保持当前毛玻璃/实色样式，底栏按下方设置展示"
            },
            checked = liquidLookOn,
            onCheckedChange = { v ->
                liquidLookOn = v
                LiquidLook.write(a, v)
                GlassState.version++
            }
        )

        SectionTitleMx("毛玻璃")
        HxSwitch(
            title = "毛玻璃效果",
            summary = if (glassOn) {
                "已开启 · 卡片、底栏、搜索条都带玻璃质感"
            } else {
                "已关闭 · 全部改为实色，不再有半透明与颗粒"
            },
            checked = glassOn,
            onCheckedChange = { v ->
                glassOn = v
                a.prefs().edit().putBoolean("glass_on", v).commit()
                GlassState.version++
            }
        )
        // ★ 液态玻璃 2.0：应用内真实 GLSL 模糊 + 折射（桌面同款 shader）。
        //   与实验性里的「液态玻璃 1.0（系统保留）」相互独立：1.0 作用于 SystemUI
        //   通知栏 / 控制中心等系统界面；2.0 只作用于本应用内页面 / 卡片 / 弹层。
        //   默认关；被 SystemUiGuard 保底停用（master_off=1 或 glass_on=0）时自动不生效。
        // ★ 2026-12-20 紧急隐藏：液态玻璃 2.0 开启后会导致底栏位置异常，入口全部收起来，
        //   代码保留待后续修复后再放出（AppGlass.active 同时强制返回 false）。
        if (false) {
        var liquidOn by remember {
            mutableStateOf(a.prefs().getBoolean(AppGlass.KEY_LIQUID, false))
        }
        HxSwitch(
            title = "液态玻璃 2.0",
            summary = if (liquidOn) {
                "已开启 · 应用内页面、卡片与弹层使用真实模糊与折射玻璃"
            } else {
                "已关闭 · 应用内保持原有磨砂 / 实色样式"
            },
            checked = liquidOn,
            onCheckedChange = { v ->
                liquidOn = v
                AppGlass.setLiquidOn(a, v)
                GlassState.version++
            }
        )
        }
        if (glassOn) LiquidCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = LocalWatch.current.cardRadius
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = "%d%%".format(glass),
                        style = TextStyle(fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurface)
                    )
                    Spacer(Modifier.width(10.dp))
                    BasicText(
                        text = when {
                            glass >= 92 -> "很实 · 几乎不透"
                            glass >= 70 -> "均衡 · 能透出一点内容"
                            glass >= 50 -> "通透 · 背景看得很清楚"
                            else -> "极透 · 接近纯玻璃"
                        },
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                }
                Slider(
                    value = glass.toFloat(),
                    onValueChange = { v ->
                        glass = v.toInt().coerceIn(30, 100)
                        a.prefs().edit().putInt("glass_alpha", glass).commit()
                        GlassState.version++
                    },
                    valueRange = 30f..100f,
                    // 不设 steps：连续调节，不再"一格一格跳"
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // ★ 2026-11-27 需求：AI 风格保留并增加浅色。
        //   只有当前是 AI 风格时才显示这个开关（别的风格没有这个概念）。
        if (a.uiStyleState.value == UiStyle.AI) {
            var aiLight by remember { mutableStateOf(AiTheme.light) }
            HxSwitch(
                title = "浅色主题",
                summary = if (aiLight) "浅色背景 + 浅色卡片，适合白天" else "深色背景（默认）",
                checked = aiLight,
                onCheckedChange = { v ->
                    aiLight = v
                    // 写属性 + 改 Compose 状态（AiTheme 负责两件事一起做）
                    AiTheme.set(v)
                }
            )
        }

        // ★ 2026-11-28 删掉两张注水卡片：
        //   ① 原文写着「AI 自绘版已收进开发者选项（不再占普通入口）」——
        //      而它就在上面那张卡里明晃晃地列着，**文案和界面自相矛盾**（使用者最烦这种）；
        //   ② 另一张列「当前配色 #3482FF / 尺寸 ScalingLazyColumn · Chip」——
        //      那是写给写代码的人看的自我汇报，对使用者没有任何用处，还夹着框架名。
        //   现在只留一句真正有用的。
        LiquidCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = LocalWatch.current.cardRadius
        ) {
            BasicText(
                text = "三套界面彼此独立，切换立即生效，不用重启。\n" +
                        "手表版与 AI 版的深浅色，在各自「外观」页里调。",
                modifier = Modifier.padding(14.dp),
                style = TextStyle(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }
        Spacer(Modifier.height(LocalWatch.current.itemGap))

        // ── 手表版明暗（Wear MD3）──
        // ★ 2026-11-20 需求：Wear MD3 支持深色/浅色互换。
        //   这三个选项只对「手表适配版」那套界面生效 —— 标题里写明，
        //   免得有人切完发现 MIMUX 没变、以为坏了。
        SectionTitleMx("手表版主题")
        ItemCard {
            WatchThemeMode.values().forEach { m ->
                if (m != WatchThemeMode.values().first()) HxDivider()
                // ★ 2026-12-18：同「界面风格」，统一走 HxSwitchRow（配色显式走 HxSwitchColors）。
                HxSwitchRow(
                    title = m.label,
                    summary = when (m) {
                        WatchThemeMode.SYSTEM -> "跟着系统的深色设置走"
                        WatchThemeMode.LIGHT -> "冷白底 · 白天/户外更清楚"
                        WatchThemeMode.DARK -> "OLED 真黑 · 手表默认，最省电"
                    },
                    checked = watchTheme == m,
                    onCheckedChange = { v ->
                        if (v) {
                            watchTheme = m
                            WatchThemePref.write(a, m)
                        }
                    }
                )
            }
        }
        LiquidCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = LocalWatch.current.cardRadius
        ) {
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
        Spacer(Modifier.height(LocalWatch.current.itemGap))

        // ── 保活 ──
        // ★ 2026-11-21 需求：加一个「保活通知」，保证侧边栏随时可用。
        //   这里把三件事摊开说清楚：
        //     ① 开关本身 = 前台 Service 的启停（关掉侧边栏就用不了）；
        //     ② 通知权限单独检测 —— 被系统屏蔽时保活通知发不出去，进程更容易被回收；
        //     ③ 为什么必须常驻：后台普通进程会被 LMK 优先回收，侧边栏就"唤不出来"了。
        SectionTitleMx("底栏")
        HxSwitch(
            title = "悬浮底栏",
            summary = when {
                liquidLook -> "液态外观已开启 · 底栏自动悬浮并使用青音液态玻璃"
                floating -> "已开启 · 底栏浮成一枚玻璃胶囊，四周留白"
                else -> "已关闭 · 底栏贴死屏幕底部，通栏实色不悬浮"
            },
            checked = floating || liquidLook,
            enabled = !liquidLook,
            onCheckedChange = { onFloatingChange(it) }
        )

        // ★ 2026-12-04 需求：悬浮开启时，下方提供「使用 MIMUX 官方控件」。
        //   官方那套是 FloatingNavigationBar / NavigationBar —— 带图标、选中指示器、
        //   以及浮起/贴合之间的形态过渡，比自己画的文字胶囊更"像系统组件"。
        //   只在悬浮模式提供：贴底形态下手绘版更贴合小屏密度，不必多一个选择去纠结。
        if (floating && !liquidLook) {
            HxSwitch(
                title = "使用 MIMUX 官方控件",
                summary = if (officialDock) {
                    "已启用 · 底栏由官方导航组件渲染（图标 + 文字 + 指示器）"
                } else {
                    "关闭时用自绘胶囊（只有文字，更省空间）"
                },
                checked = officialDock,
                onCheckedChange = { onOfficialDockChange(it) }
            )
        }

        // 护眼模式：它是一条"套一层琥珀遮罩"的独立页，这里只放入口
        SectionTitleMx("护眼")
        HxRow(
            title = "护眼模式",
            summary = "琥珀遮罩 · 降蓝光 · 可调强度",
            onClick = { go(R_EYECARE) }
        )



        Spacer(Modifier.height(24.dp))
    }
}

// =====================================================================
//  ③-b 开发者选项
// =====================================================================
//
// ★ 2026-11-28：密码门（DevUnlockScreen）与面板（DevOptionsScreen）**整段搬走**了。
//
//   为什么搬：它们以前只作为 MIMUX 这棵树里的两个路由存在 ——
//     · 手表适配版 / AI 自绘版的关于页长按版本条是空回调，等于**进不去**；
//     · 面板里也没有「界面风格」入口，切到别的界面之后想回来全靠记路线。
//   原话：「开发者选项 WmD 三风格应该也得能进去」。
//
//   现在在 `ui/DevPanel.kt`：三套界面共用同一个密码门与同一份面板，
//   由 MainActivity 的 DevHost 浮在三棵树之上（不属于任何风格）。
//   本文件只保留"关于页长按 → a.openDev()"这一个调用点。
