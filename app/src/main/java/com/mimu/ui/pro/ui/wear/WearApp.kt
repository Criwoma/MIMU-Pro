package com.mimu.ui.pro.ui.wear

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.CompositionLocalProvider
import com.mimu.ui.pro.ui.watch.LocalWatchDark
import com.mimu.ui.pro.ui.watch.WatchThemePref
import com.mimu.ui.pro.ui.watch.watchColorsOf
import com.mimu.ui.pro.ui.Catalog
import com.mimu.ui.pro.ui.AboutContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.InlineSlider
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.SwitchDefaults
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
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
import com.mimu.ui.pro.ui.UiMotion
import com.mimu.ui.pro.ui.ChargeBoostContent
import com.mimu.ui.pro.ui.GuideScreen
import com.mimu.ui.pro.ui.WalkStepsScreen
import com.mimu.ui.pro.ui.ScopeScreen
import com.mimu.ui.pro.ui.WenKaiScreen
import com.mimu.ui.pro.ui.MarketMineScreen
import com.mimu.ui.pro.ui.MarketSubmitScreen
import com.mimu.ui.pro.ui.UiTransitions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WearApp —— 主风格「手表适配版」。
 *
 * ★ 用官方 Wear Compose 的 ScalingLazyColumn：
 *   它的滚动是**真的动画** —— 每一项按到屏幕中线的距离做缩放/透明度/弧线位移，
 *   滚起来是"贴着手腕转"的感觉。普通 LazyColumn 做不到这个。
 *
 * ★ 动效补齐（上一版最缺的就是这个）：
 *   ① 列表项入场：stagger 45ms，淡入 + 上移 16dp，ease-out 260ms
 *   ② 按压：0.96 缩放下沉（弹簧），抬起回弹 —— 手指按下去就有回应
 *   ③ 页面切换：右进左出 / 返回镜像，进入 280ms、退出 200ms
 *   ④ 开关：Wear Switch 自带滑块动画；滑块用 InlineSlider 的连续插值
 *
 * ★ 背景：不再是纯黑。深海军蓝纵向渐变 + 顶部蓝色光晕，
 *   让黑色 OLED 上也有层次，卡片浮起来而不是贴死。
 */
@Composable
fun WearAppRoot(a: MainActivity, initialRoute: String) {
    var route by remember { mutableStateOf(initialRoute) }
    val back: () -> Unit = { route = "" }
    val reduced = StylePref.reducedMotion(a)

    // ★ 2026-11-28：共享浮层（开发者选项）发来的跳转请求 ——
    //   浮层在三棵树外面，只能"发请求"，这里收到后落到自己的 route 上。
    //   以前手表版的开发者选项压根进不去，所以也不需要这条通道。
    val navReq = a.navRequest.value
    LaunchedEffect(navReq) {
        val req = navReq ?: return@LaunchedEffect
        if (req.route.isNotEmpty()) route = req.route
    }

    // ★ 2026-11-20：Wear MD3 支持深/浅切换。
    //   dark 由「偏好 + 系统 uiMode」共同决定（见 WatchThemePref），
    //   往下用 CompositionLocal 传给每一个子页面 —— 这样切主题时
    //   整棵树一起重组，不会出现"标题浅了、卡片还是黑的"这种半截状态。
    val dark = WatchThemePref.isDark(a)

    CompositionLocalProvider(LocalWatchDark provides dark) {
        MaterialTheme {
            WearBackdrop {
                Column(Modifier.fillMaxSize()) {
                    // ★ 顶栏固定在外层：切页时只有内容滑动，标题不会跟着横移 —— 这是"连贯"的关键
                    WearHeader(
                        title = titleOf(route),
                        onBack = if (route.isNotEmpty()) ({ route = "" }) else null
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                    AnimatedContent(
                        targetState = route,
                        // 2026-12-04：手表版改为纵向推入（pageVertical）——
                            // watchOS 的页面栈是上下堆叠，左右滑是手机的隐喻
                            transitionSpec = { UiTransitions.pageVertical(targetState.isNotEmpty(), reduced) },
                        label = "wearNav",
                        modifier = Modifier.fillMaxSize()
                    ) { r ->
                        when {
                            r.isEmpty() -> WHome(a) { route = it }
                            // 分类页：一个分类一页（系统增强 / 应用与投屏 / 外观与动效 / 日常工具 / 设置）
                            r.startsWith(Catalog.CAT_PREFIX) ->
                                WCat(a, r.removePrefix(Catalog.CAT_PREFIX)) { route = it }
                            // 功能页：一个功能一页
                            r == "appearance" -> WAppearance(a, back) { route = it }
                            r == "island" -> WIsland(a, back)
                            r == "a11y" -> WA11y(a, back)
                            r == "perf" -> WPerf(a, back)
                            r == "sidebar" -> WSidebar(a, back)
                            r == "eyecare" -> WEyeCare(a, back)
                            r == "weather" -> WWeather(a, back)
                            r == "about" -> WAbout(a, back)
                            r == "diag" -> WDiag(a, back)
                            r == "market" -> WMarket(a, back)
                            r == "chargeboost" -> WChargeBoost(a, back)
                            // 设置里的两个新页面（2026-11-20）
                            r == "shortcut" -> WShortcut(a, back)
                            r == "mood" -> WMood(a, back)
                            r == "update" -> WUpdate(a, back)
                            // 这次补齐的六个：之前手表版没有，MIMUX 有 → 功能残缺
                            // ★ 2026-12-06：目录里的路由叫 "root-console"（FeatureCatalog），
                            //   以前只匹配了 "console"，于是「Root 控制台」点进去落到 WTool
                            //   占位页 —— 功能明明写了，使用者看到的却是"这个功能需要表单输入"。
                            //   两个名字都接住，老路由（开发者选项里发出来的）也不至于断。
                            r == "console" || r == "root-console" -> WConsole(a, back)
                            r == "cast" -> WCast(a, back)
                            r == "torch" -> WTorch(a, back)
                            r == "timer" -> WTimer(a, back)
                            // ★ 2026-12-06：主题两页 + 使用向导。
                            //   插件入口已从功能清单撤下，这里不再挂路由 ——
                            //   挂着的后果是深链点进去看到"这个界面还没做"，反而更像残缺。
                            r == "theme-center" -> WThemeCenter(a, back) { route = it }
                            r == "theme-maker" -> WThemeMaker(a, back)
                            r == "wenkai" -> WenKaiScreen(a)
                            r == "scope" -> ScopeScreen(a)
                            r == "walk-steps" -> WalkStepsScreen(a)
                            r == "guide" -> GuideScreen(a) {
                                com.mimu.ui.pro.core.Onboarding.markDone(a)
                                route = ""
                            }
                            else -> WTool(r, back)
                        }
                    }

                    // ★ 2026-11-28 需求：应用内的返回键用 **MD3 官方控件**，并且放在**底部居中**。
                    //   · 顶部左右角是弧面，放箭头必然贴边（上一版就贴边了）；
                    //   · 底部中间是这块圆屏最稳的位置，拇指也最容易够到；
                    //   · 只在子页出现 —— 首页没有"返回"这回事。
                    // ★ 2026-12-06：向导页不显示它。向导底部自己有一排按钮，
                    //   圆钮会直接压在「下一步」上（截图确认过）。
                    if (route.isNotEmpty() && route != "guide") {
                        WM3BackButton(
                            onBack = back,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 4.dp)
                        )
                    }
                    }
                }
            }
        }
    }
}

// =====================================================================
//  背景 / 骨架
// =====================================================================

/** 背景渐变 + 顶部光晕。深色走 OLED 真黑，浅色走冷白，两者都留一点层次。 */
@Composable
private fun WearBackdrop(content: @Composable () -> Unit) {
    val dark = LocalWatchDark.current
    // 深色：深海军蓝 → 纯黑（OLED 省电，同时避免纯黑死板）
    // 浅色：冷白 → 浅灰（卡片是纯白，靠这层淡灰把卡片衬出来）
    val bg = if (dark) {
        Brush.verticalGradient(
            0f to Color(0xFF0D1526),
            0.35f to Color(0xFF070B13),
            1f to Color(0xFF000000)
        )
    } else {
        Brush.verticalGradient(
            0f to Color(0xFFF8FBFF),
            0.40f to Color(0xFFEFF3F9),
            1f to Color(0xFFE6EBF2)
        )
    }
    // 光晕：深色用蓝，浅色用同色系但透明度再压一半，否则浅底上会脏
    val glow = if (dark) Color(0x332E7CF6) else Color(0x1A2E7CF6)

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(glow, Color(0x00000000))
                    )
                )
        )
        content()
    }
}

/**
 * 页面 = 顶栏 + ScalingLazyColumn。
 * 内容按 item 排（不要塞进一个大 Column），否则弧形缩放只在整块上生效，等于没有。
 */
@Composable
internal fun WearPage(
    @Suppress("UNUSED_PARAMETER") title: String,
    subtitle: String? = null,
    @Suppress("UNUSED_PARAMETER") onBack: (() -> Unit)? = null,
    content: ScalingLazyListScope.() -> Unit
) {
    // 顶栏已经在 WearAppRoot 外层固定了，这里只排内容；
    // subtitle 作为列表第一行小字，跟着内容一起滚
    val state = rememberScalingLazyListState()
    ScalingLazyColumn(
        state = state,
        // ★ 2026-11-28：整列上提 62dp。
        //   ScalingLazyColumn 把第一项停在屏幕正中是官方行为（旋转表冠的锚点），
        //   但在这块 368×448 的屏上，"正中"离顶栏有 150px 空白，看着像页面没排完。
        //   autoCentering.itemOffset 只影响**滚动时**的自动居中，初始布局不吃它
        //   （试过，画面一动不动），所以直接用 offset 把视口整体上移：
        //   顶部空白从 150px 收到 ~60px，底部还能多露一行。
        modifier = Modifier.fillMaxSize().offset(y = (-62).dp),
        // ★ 2026-11-28：删掉底部这段 30dp 留白 —— 现在没有贴边底栏了（底栏在
        //   分类页上不存在），这段留白只会让"最后一屏"少显示一行。
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (!subtitle.isNullOrBlank()) {
            item {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.caption3,
                    // ★ 2026-11-28：列表页那行状态字（节能 · 灵动通知开 · 守护中）
                    //   原来只有 11sp，截图里几乎读不出来 —— 提到 12.5sp
                    fontSize = 13.sp,
                    color = WearSubText,
                    modifier = Modifier.padding(start = 10.dp, bottom = 2.dp)
                )
            }
        }
        content()
    }
}

/**
 * 固定顶栏：返回按钮缩放下沉，标题淡入切换。
 *
 * ★ 2026-11-20 需求：标题要**居中在正上方**。
 *   上一版是 Row：返回键 + 标题挤在左边，看起来像"导航栏没做完"。
 *   手表上顶栏本来就窄，标题居中才是 MD3/Wear 的标准形态，
 *   返回键单独浮在左上角、不参与标题的对齐。
 *   所以这里换成 Box 叠层：返回键 align(CenterStart)，标题 align(Center)。
 */
@Composable
internal fun WearHeader(title: String, onBack: (() -> Unit)?) {
    // ★ 2026-12-06：标题位置必须**永远不动**。
    //   原来这里用了 Crossfade 做标题切换：换页的那 200ms 里新旧标题叠在一起淡入淡出，
    //   两个标题宽度不同，观感就是"标题在漂"。标题是这块屏上唯一不动的锚点，
    //   它一动，用户会以为整页在滑 —— 所以这里改成直接换字，不做动画。
    //   水平留 56dp：两侧是弧面，长标题在这之前就该截断，不能顶到圆角里去。
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp),
        contentAlignment = Alignment.Center
    ) {
        // 楷体：下载好就用它（标题是唯一值得换字体的地方，正文用 BasicText 逐处改不划算）
        val kai = com.mimu.ui.pro.core.WenKaiFont.familyOrNull(
            androidx.compose.ui.platform.LocalContext.current
        )
        Text(
            text = title,
            style = kai?.let { MaterialTheme.typography.title3.copy(fontFamily = it) }
                ?: MaterialTheme.typography.title3,
            // ★ 标题色必须跟随明暗：写死 Color.White 的话，浅色主题下「MIMU Pro」
            //   在浅蓝底上几乎看不见（真机截图确认）。
            color = WearTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 56.dp)
        )
    }
}

/** 路由 → 静态标题（顶栏用）。 */
internal fun titleOf(route: String): String = when (route) {
    "" -> "MIMU Pro"
    "appearance" -> "外观"
    "island" -> "灵动通知"
    "a11y" -> "无障碍守护"
    "perf" -> "性能选择"
    "sidebar" -> "侧边栏"
    "eyecare" -> "护眼"
    "weather" -> "天气"
    "about" -> "关于"
    "diag" -> "诊断"
    "market" -> "市场"
    // ★ 分类页（cat:sys / cat:apps ...）必须走 Catalog —— 这里以前自己维护一张表，
    //   漏了 cat: 前缀，结果每个分类页的顶栏都写成「功能」，看着就像串页了。
    else -> Catalog.titleOf(route)
}

// =====================================================================
//  动效组件
// =====================================================================

/** 列表项入场：stagger 淡入 + 上移，只在前 10 项做，避免滚动回弹时反复播。 */
@Composable
private fun EnterItem(index: Int, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index.coerceIn(0, 8) * 28).toLong())
        shown = true
    }
    val p by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = UiMotion.out(260),
        label = "enter"
    )
    Box(
        Modifier.graphicsLayer {
            alpha = p
            translationY = (1f - p) * 18.dp.toPx()
        }
    ) {
        content()
    }
}

internal fun ScalingLazyListScope.enter(index: Int, content: @Composable () -> Unit) {
    item { EnterItem(index) { content() } }
}

// =====================================================================
//  基础控件
// =====================================================================

// =====================================================================
//  手表版专属配色 —— watchOS 深色
//
//  ★ 为什么不用 Wear 的 Chip 默认色：`androidx.wear.compose.material` 的默认
//    Colors 把 primary 定成 #AECBFA（浅蓝），而 `ChipDefaults.primaryChipColors()`
//    直接拿 primary 当底色 —— 于是深色背景上出现一排**浅蓝胶囊**，
//    和另外两套（HyperOS 浅色 / AI 手绘深色）完全串味。
//    这里改成 watchOS 的形态：深灰行、白字、蓝色只用在图标上。
// =====================================================================
// ★ 2026-11-20：这五个颜色从 `val` 常量改成**跟随明暗的 composable getter**。
//   上一版写成常量，导致切到浅色后背景变白了、卡片还是深灰、字还是白的
//   （真机截图确认：浅底 + 深卡片，像贴了一块黑胶布）。
//   改成 @Composable get 之后，同一个名字在深/浅两套下各自取到正确的值，
//   调用点一行都不用动 —— 这也是当初把它们集中成常量的好处。
private val WearCard: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFF1B1F27) else Color(0xFFFFFFFF)

private val WearCardPressed: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFF262C38) else Color(0xFFE7ECF3)

private val WearTitle: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFFF2F4F8) else Color(0xFF111114)

private val WearSubText: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xCC97A0B0) else Color(0xFF6B7280)

private val WearAccent: Color
    @Composable get() = if (LocalWatchDark.current) Color(0xFF64A8FF) else Color(0xFF0A84FF)

/**
 * 可点的一行 —— 2026-11-28 改为 **MD3 官方 Card(onClick)**。
 *
 * 以前这里是 Row + clip(22dp) + background + clickable + graphicsLayer 缩放，
 * 按压表现是自己写的；现在换成官方组件，形状/变形/涟漪/无障碍语义都归官方管。
 * 函数签名保持不变，全站 20 多处调用点一行不用改。
 */
@Composable
internal fun WNav(
    @Suppress("UNUSED_PARAMETER") index: Int,
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    WM3Row(title = title, summary = summary, icon = icon, onClick = onClick)
}

/**
 * 开关项 —— 2026-11-28 改为 **MD3 官方 Card + SwitchButton**。
 *
 * 以前是 Row + M2 的 Switch；现在开关本体是官方 SwitchButton（带握柄形变动画），
 * 整行不再可点（MD3 规范里开关是独立可聚焦控件，整行可点会让读屏读两遍）。
 */
@Composable
internal fun WToggle(
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    WM3Toggle(
        title = title,
        summary = summary,
        icon = icon,
        checked = checked,
        onChange = onChange
    )
}

/** 图标：白底 12% 的圆角块 + 主题色 glyph。 */
@Composable
internal fun WearIcon(icon: ImageVector) {
    Box(
        Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(9.dp))
            // 图标块的底：深色是白 12%，浅色必须换成黑 6%，否则白底上看不见
            .background(if (LocalWatchDark.current) Color(0x1FFFFFFF) else Color(0x0F000000)),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                if (LocalWatchDark.current) Color(0xFF9EC5FF) else Color(0xFF0A84FF)
            )
        )
    }
}

/**
 * 参数滑杆项 —— 2026-11-28 改为 **MD3 官方 Slider**。
 *
 * 必须挂在 ScalingLazyListScope 上，内部才能用 enter() 做入场动画。
 */
internal fun ScalingLazyListScope.WSliderItem(
    index: Int,
    title: String,
    value: Int,
    range: IntRange,
    unit: String = "",
    onChange: (Int) -> Unit
) {
    enter(index) {
        WM3SliderRow(
            title = title,
            value = value,
            range = range,
            unit = unit,
            onChange = onChange
        )
    }
}

// =====================================================================
//  首页
// =====================================================================

// ★ 以前这里有一份「首页平铺 11 个功能」的 HOME 列表（HomeEntry + 11 条目）。
//   改成「底栏分类 → 分类页」之后它已经没人用了，但里面还留着过期的文案
//   （例如侧边栏写着「两组」）。留着它 = 留着会骗人的死数据，直接删掉。

@Composable
private fun WHome(a: MainActivity, go: (String) -> Unit) {
    val p = a.prefs()
    val mode = remember { PerfEngine.readMode(a) }
    val guard = remember { p.getBoolean("a11y_guard", true) }
    val island = remember { p.getBoolean("island_on", true) }

    WearPage(
        title = "MIMU Pro",
        subtitle = listOfNotNull(
            PerfEngine.MODE_NAME[mode],
            if (island) "灵动通知开" else null,
            if (guard) "守护中" else null
        ).joinToString(" · ")
    ) {
        // 一级 = 分类。点进去才是功能列表 —— 手表上一屏只放 5 行，绝不能堆 15 个功能。
        Catalog.groups.forEachIndexed { i, g ->
            enter(i) {
                WNav(i, g.title, g.summary, g.icon) {
                    // 有 direct 的分类（市场）直接落到页面本身，不再进一层列表
                    go(g.direct ?: Catalog.catRoute(g.key))
                }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "上限 ${PerfEngine.currentFreqGhz()} GHz · ${PerfEngine.onlineCores()} 核在线",
                style = MaterialTheme.typography.caption3,
                color = WearSubText,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
    }
}

/**
 * 分类页：一个分类一页。
 * 这里只列该分类下的功能项，点进去就是独立的功能页 —— 也就是「一个选项、一个项目分类一页」。
 */
@Composable
private fun WCat(a: MainActivity, key: String, go: (String) -> Unit) {
    val group = Catalog.group(key)
    if (group == null) {
        // 路由拼错时不崩、不白屏，给一条可返回的提示
        WearPage("未知分类", key, null) {
            enter(0) {
                Text(
                    "这个分类不存在：$key",
                    style = MaterialTheme.typography.caption2,
                    color = WearSubText,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }
        }
        return
    }
    WearPage(group.title, group.summary, null) {
        group.items.forEachIndexed { i, f ->
            enter(i) {
                WNav(i, f.title, f.summary, f.icon) { go(f.route) }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${group.items.size} 项 · 左右滑动返回",
                style = MaterialTheme.typography.caption3,
                color = WearSubText,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
    }
}

// =====================================================================
//  外观
// =====================================================================

@Composable
private fun WAppearance(a: MainActivity, back: () -> Unit, go: (String) -> Unit = {}) {
    val p = a.prefs()
    val cur = a.uiStyleState.value
    var reduced by remember { mutableStateOf(p.getBoolean("reduced_motion", false)) }
    // ★ 2026-11-28：AI 版的浅色开关在这里也能调 —— 三套界面的「外观」页面对齐：
    //   以前只有 MIMUX 的设置页有它，切到手表版/AI 版之后就再也找不到。
    var aiLight by remember { mutableStateOf(AiTheme.light) }

    WearPage("外观", "当前：${cur.label}", back) {
        // ★ 三套界面**全部可选**（以前这里只有「官方 Wear 界面」和「MIMUX」两项，
        //   AI 自绘版在手表版里根本切不到；想切过去只能先进 MIMUX 再切，很绕）。
        //   用 3 个互斥开关而不是单选组：Wear 的 Switch 在这块屏上按下就有反馈，
        //   单选圆点太小（368px 屏上触摸热区不够）。
        UiStyle.values().forEachIndexed { i, style ->
            enter(i) {
                WToggle(
                    title = style.label,
                    summary = style.blurb,
                    icon = styleIcon(style),
                    checked = cur == style
                ) { v ->
                    // 已经是当前风格时再"关"它没有意义（总得有一套界面），
                    // 所以取消勾选一律视为"保持不动"。
                    if (v) a.setUiStyle(style)
                }
            }
        }
        if (cur == UiStyle.AI) {
            enter(3) {
                WToggle(
                    "AI 版浅色",
                    if (aiLight) "浅色底 + 深色字" else "深色底（默认）",
                    Icons.Rounded.Visibility,
                    aiLight
                ) { v ->
                    aiLight = v
                    // 写属性 + 改 Compose 状态（AiTheme 负责两件事一起做）
                    AiTheme.set(v)
                }
            }
        }
        enter(4) {
            WToggle(
                "减少动态效果",
                "只保留 180ms 交叉淡入",
                Icons.Rounded.Visibility,
                reduced
            ) { v ->
                reduced = v
                p.edit().putBoolean("reduced_motion", v).apply()
                Root.setProp("persist.mimupro.reduced_motion", if (v) 1 else 0)
            }
        }
        // ★ 2026-12-06：主题中心归到「外观」下面 —— 换主题就是换外观，
        //   不该在底栏另占一格。手表版原来没有这一页，想换主题只能切到 MIMUX 再切回来。
        enter(5) {
            WM3Row(
                title = "主题中心",
                summary = "内置与已装主题 · 点选即生效",
                icon = Icons.Rounded.Build
            ) { go("theme-center") }
        }
        item {
            Text(
                // ★ 原来写「切换即时生效，不需要重启 Activity」——"Activity"是源码里的词。
                text = "三套界面彼此独立，切换即时生效，不用重启。",
                style = MaterialTheme.typography.caption3,
                // ★ 这里原来是写死的 0x889AA0AA：深色下勉强能看，浅色主题里
                //   等于在冷白底上画浅灰 —— 几乎看不见。改跟随主题的 WearSubText。
                color = WearSubText,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

/** 风格 → 图标（手表版的三个入口各用一枚不同的 glyph，扫一眼能分清）。 */
private fun styleIcon(s: UiStyle): ImageVector = when (s) {
    UiStyle.WATCH -> Icons.Rounded.Settings
    UiStyle.AI -> Icons.Rounded.PlayArrow
    UiStyle.MIUIX -> Icons.Rounded.Menu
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
    // ★ 2026-11-28 新增：宽度 / 透明度 / 自定义背景（与 MIMUX 那份一一对应）
    var width by remember { mutableStateOf(p.getInt("island_width", IslandCfg.DEF_WIDTH)) }
    var alphaPct by remember { mutableStateOf(p.getInt("island_alpha", IslandCfg.DEF_ALPHA)) }
    var bgOn by remember { mutableStateOf(p.getBoolean("island_bg_on", false)) }
    var bgMode by remember { mutableStateOf(p.getInt("island_bg_mode", IslandCfg.DEF_BG_MODE)) }
    var hideFg by remember { mutableStateOf(p.getBoolean("island_hide_fg", false)) }
    var autoHide by remember { mutableStateOf(p.getInt("island_auto_hide", IslandCfg.DEF_AUTO_HIDE)) }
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
            .putInt("island_auto_hide", autoHide)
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
        Root.setProp(IslandCfg.P_AUTO_HIDE, autoHide)
    }

    WearPage("灵动通知", if (on) "已启用" else "已关闭", back) {
        enter(0) {
            WToggle("有通知就直接显示", "忽略一切触发条件", Icons.Rounded.Notifications, on) {
                on = it; persist()
            }
        }
        enter(1) {
            WToggle("音乐大卡片", "封面 · 歌名 · 播放控制", Icons.Rounded.PlayArrow, media) {
                media = it; persist()
            }
        }
        enter(2) {
            WToggle("忽略系统提示", "USB 调试 / 开发者选项", Icons.Rounded.BugReport, ignoreSys) {
                ignoreSys = it; persist()
            }
        }
        enter(14) {
            // 应用在前台时不占岛（默认关闭）
            WToggle("前台应用不显示", "正在用的应用不弹岛", Icons.Rounded.Visibility, hideFg) {
                hideFg = it; persist()
            }
        }
        WSliderItem(3, "最多显示", max, IslandCfg.MIN_MAX..IslandCfg.MAX_MAX, " 条") {
            max = it; persist()
        }
        // ★ 2026-11-28：尺寸 / 透明度（需求岛能调长短、更透）
        WSliderItem(15, "自动隐藏", autoHide, 0..IslandCfg.MAX_AUTO_HIDE, " 秒") {
            autoHide = it; persist()
        }
        WSliderItem(8, "卡片宽度", width, 0..IslandCfg.MAX_WIDTH, " dp") {
            width = it; persist()
        }
        WSliderItem(9, "整体透明度", alphaPct, IslandCfg.MIN_ALPHA..IslandCfg.MAX_ALPHA, " %") {
            alphaPct = it; persist()
        }
        WSliderItem(4, "卡片高度", item, IslandCfg.MIN_ITEM..IslandCfg.MAX_ITEM, " dp") {
            item = it; persist()
        }
        WSliderItem(5, "普通通知停留", timeout, IslandCfg.MIN_TIMEOUT..IslandCfg.MAX_TIMEOUT, " 秒") {
            timeout = it; persist()
        }
        enter(6) {
            Button(
                onClick = {
                    repeat(3) { i ->
                        a.sendBroadcast(
                            Intent(TestNotiReceiver.ACTION)
                                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                                .putExtra("t", "灵动通知测试 ${i + 1}")
                                .putExtra("c", "第 ${i + 1} 条 · 堆叠")
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("连发 3 条测试通知") }
        }
        enter(7) {
            Button(
                onClick = {
                    a.sendBroadcast(
                        Intent(TestNotiReceiver.ACTION_CLEAR)
                            .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("清除测试通知") }
        }

        // ── 自定义背景（2026-11-28 新增）──
        enter(10) {
            WToggle(
                "自定义背景",
                if (bgOn) bgMsg.ifBlank { "已启用" } else "关闭时是纯色卡片",
                Icons.Rounded.Visibility,
                bgOn
            ) { v ->
                bgOn = v
                if (!v) {
                    com.mimu.ui.pro.ui.IslandBg.clear(a) { _, m -> bgMsg = m }
                }
                persist()
            }
        }
        if (bgOn) {
            enter(11) {
                WToggle("半透明背景", "背景图 + 暗色蒙版（推荐）", Icons.Rounded.Visibility, bgMode == 1) { v ->
                    bgMode = if (v) 1 else 0; persist()
                }
            }
            enter(12) {
                WToggle("纯背景", "只用背景图，不加蒙版", Icons.Rounded.Visibility, bgMode == 2) { v ->
                    bgMode = if (v) 2 else 1; persist()
                }
            }
            enter(13) {
                // WNav 的第一个参数是**排序号**（入场动画用），不是标题
                WNav(
                    13,
                    "选择背景图片",
                    bgMsg.ifBlank { "从相册选一张，立即生效" },
                    Icons.Rounded.Visibility
                ) { pickBg() }
            }
        }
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
        flag = Root.execAndWait("settings get secure ${A11yCfg.K_ENABLED}").trim()
        services = Root.execAndWait("settings get secure ${A11yCfg.K_SERVICES}")
            .trim().ifEmpty { "空" }
        trace = Root.execAndWait("cat ${A11yCfg.F_TRACE} 2>/dev/null").trim()
    }
    LaunchedEffect(Unit) { refresh() }

    WearPage(
        "无障碍守护",
        if (on) "拦截中 · 系统关掉就写回" else "已关闭 · 不干预",
        back
    ) {
        enter(0) {
            WToggle("守护开关", "退出应用也不会掉", Icons.Rounded.Accessibility, on) { v ->
                on = v
                p.edit().putBoolean("a11y_guard", v).apply()
                Root.setProp(A11yCfg.P_ON, if (v) 1 else 0)
            }
        }
        enter(1) {
            WNav(
                1,
                "当前状态",
                if (flag == "1") "已开启 · $services" else "已关闭（$flag）",
                Icons.Rounded.Info
            ) { scope.launch { refresh(); msg = "已刷新" } }
        }
        enter(2) {
            Button(
                onClick = {
                    Root.exec(
                        "S=\$(cat ${A11yCfg.F_SNAPSHOT} 2>/dev/null); " +
                                "if [ -n \"\$S\" ]; then settings put secure ${A11yCfg.K_SERVICES} \"\$S\"; " +
                                "settings put secure ${A11yCfg.K_ENABLED} 1; echo 已写回; " +
                                "else echo 没有快照; fi",
                        dedupKey = "a11y:restore"
                    ) { out -> msg = out.trim(); scope.launch { refresh() } }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("按快照立即恢复") }
        }
        if (msg.isNotBlank()) {
            item {
                Text(
                    msg,
                    style = MaterialTheme.typography.caption3,
                    color = Color(0xFF7FD4A0),
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }
        }
        item {
            Text(
                text = if (trace.isBlank()) {
                    "还没有拦截记录。把无障碍打开、退出本应用等十几秒再刷新。"
                } else {
                    trace.take(700)
                },
                style = MaterialTheme.typography.caption3,
                color = WearSubText,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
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
    var live by remember { mutableStateOf(PerfEngine.currentFreqGhz()) }
    var temp by remember { mutableStateOf(PerfEngine.cpuTemp()) }
    var cores by remember { mutableStateOf(PerfEngine.onlineCores()) }

    fun refresh() {
        live = PerfEngine.currentFreqGhz()
        temp = PerfEngine.cpuTemp()
        cores = PerfEngine.onlineCores()
    }

    // 切档后立刻读一次（su 写入要几十到几百毫秒，稍等一下再读才不是旧值）
    LaunchedEffect(mode) {
        delay(400)
        refresh()
    }
    // 停留在这页时每 2 秒刷新：频率是动态的，只读一次会停在进入那一刻
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            refresh()
        }
    }

    WearPage(
        title = "性能选择",
        subtitle = "当前：${PerfEngine.MODE_NAME[mode]}",
        onBack = back
    ) {
        // ★ 大字频率必须用跟随明暗的前景色：这里原来写死白色，
        //   浅色主题下"1.30 GHz"直接从画面上消失（只剩一个空白的方框）。
        enter(0) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, top = 2.dp, bottom = 2.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = live,
                        color = WM3.title,
                        fontSize = 34.sp
                    )
                    Text(
                        text = " GHz",
                        color = WM3.sub,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Text(
                    text = buildString {
                        append("$cores 核在线")
                        temp?.let { append(" · SoC ${"%.1f".format(it)}°C") }
                        append(" · 直接写系统频率")
                    },
                    color = WM3.sub,
                    fontSize = 13.sp
                )
            }
        }

        for (i in 0 until PerfEngine.MODE_COUNT) {
            enter(i + 1) {
                WSelectCard(
                    title = PerfEngine.MODE_NAME[i],
                    sub = PerfEngine.MODE_DESC[i],
                    selected = mode == i
                ) {
                    mode = i
                    PerfEngine.apply(i, a)
                }
            }
        }

        item {
            WM3Note("切档即时生效，不用重启。节能与均衡把频率锁在一个值上，耗电和发热可预期；高性能放开到本机最高频，由调度器按负载升降。")
        }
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

    WearPage("侧边栏", if (on) "已启用 · $count 个 · 两列" else "已关闭", back) {
        enter(0) {
            WToggle("启用侧边栏", "右缘热区唤出", Icons.Rounded.Menu, on) { v ->
                on = v; Sidebar.set(a, v)
            }
        }
        enter(1) {
            WNav(
                1,
                "悬浮窗权限",
                if (canDraw) "已授予" else "未授予，点这里去授权",
                Icons.Rounded.Info
            ) {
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
        }
    }
}

@Composable
private fun WEyeCare(a: MainActivity, back: () -> Unit) {
    var on by remember { mutableStateOf(EyeCare.isOn(a)) }
    var alpha by remember { mutableStateOf(EyeCare.alphaPercent(a)) }

    WearPage("护眼模式", if (on) "琥珀遮罩 $alpha%" else "已关闭", back) {
        enter(0) {
            WToggle("启用护眼", "全屏遮罩，不依赖 HAL", Icons.Rounded.Visibility, on) {
                on = it; EyeCare.set(a, it, alpha)
            }
        }
        WSliderItem(1, "浓度", alpha, 8..32, "%") { v ->
            alpha = v
            if (on) EyeCare.set(a, true, v)
        }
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

    WearPage("天气", cur?.city ?: "未缓存", back) {
        item {
            if (cur == null) {
                Text(
                    "还没有缓存，点下面刷新（需要联网）。",
                    style = MaterialTheme.typography.caption2,
                    color = WearSubText,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text("${cur.temp}", style = MaterialTheme.typography.display2)
                    Text(
                        "°",
                        style = MaterialTheme.typography.title2,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
                Text(
                    "${Weather.desc(cur.code).first} · ${cur.hi}° / ${cur.lo}°",
                    style = MaterialTheme.typography.caption1,
                    color = Color(0xCC9AA0AA),
                    modifier = Modifier.padding(start = 10.dp, bottom = 4.dp)
                )
            }
        }
        enter(1) {
            Button(
                onClick = {
                    loading = true
                    Weather.refresh(a) { r ->
                        // refresh 的回调在工作线程，回写 Compose 状态要回主线程
                        a.runOnUiThread {
                            w = r
                            loading = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (loading) "刷新中…" else "刷新") }
        }
    }
}

@Composable
private fun WAbout(a: MainActivity, back: () -> Unit) {
    // ★ 2026-11-28：关于页**不再共用 MIMUX 版式**（需求"按不同的风格做不同的"）。
    //   以前这里是把 MIMUX 那套卡片塞进 watchColors 里，圆角/行高/分组标题
    //   全都不是手表版的语言，一眼出戏。
    //   现在用 ui/wear/WearAbout.kt 的手表版原生版式；数据仍来自 ui/AboutCommon.kt。
    //   长按版本条 → a.openDev()（三套界面同一个入口，同一个密码门）。
    WAboutContent(a) { a.openDev() }
}

@Composable
private fun WDiag(a: MainActivity, back: () -> Unit) {
    var report by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    WearPage("诊断与测试", "注入 · 无障碍 · 状态", back) {
        enter(0) {
            Button(
                onClick = {
                    msg = "采集中…"
                    Root.exec(
                        "echo '--- root ---'; id; " +
                                "echo '--- 模块 ---'; pm path com.mimu.ui.pro; " +
                                "echo '--- 注入 ---'; logcat -d -t 6000 2>/dev/null | grep -aE 'MIMUPro|MIMUX2|Failed to instantiate' | tail -12; " +
                                "echo '--- 无障碍 ---'; settings get secure ${A11yCfg.K_SERVICES}; " +
                                "settings get secure ${A11yCfg.K_ENABLED}; " +
                                "echo '--- 抓栈 ---'; cat ${A11yCfg.F_TRACE} 2>/dev/null",
                        dedupKey = "wear:diag"
                    ) { out -> report = out; msg = "完成" }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("采集状态") }
        }
        item {
            Text(
                text = when {
                    report.isNotBlank() -> report.take(1200)
                    msg.isNotBlank() -> msg
                    else -> "和命令行 tools/diag.sh 采的是同一批数据。"
                },
                style = MaterialTheme.typography.caption3,
                color = WearSubText,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * 兜底页：路由没有对应页面时才落到这里。
 *
 * ★ 2026-12-06：这里以前对 console / cast / timer 都显示
 *   「这个功能需要表单或命令行输入，切到 MIMUX 界面使用完整版本」——
 *   等于把已经写好的功能藏起来了（使用者原话：去掉表单不是去掉功能，
 *   是把功能接进来）。那三个路由现在都有真页面（WearTools.kt），
 *   本函数只负责"路由拼错 / 功能还没做手表版"这一种情况。
 */
@Composable
private fun WTool(route: String, back: () -> Unit) {
    WearPage("功能", "没有这个页面", back) {
        item {
            Text(
                text = "路由「$route」在手表版里还没有对应页面。",
                style = MaterialTheme.typography.caption2,
                color = WearSubText,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
        enter(1) {
            WearCapsuleButton(
                text = "返回",
                primary = false,
                modifier = Modifier.fillMaxWidth(),
                onClick = back
            )
        }
    }
}
// =====================================================================
//  市场
// =====================================================================

@Composable
private fun WMarket(a: MainActivity, back: () -> Unit) {
    // 投稿与「我的投稿」是整页表单 / 列表，借用 MIMUX 的实现（只有一份），
    // 外层套本套的配色 —— 和「快充加速」用同一套复用方式。
    // ★ 为什么不在手表屏上重写一份表单：那是五六个输入框，1.5 英寸屏上填完
    //   平均要两分钟，复用它反而更省事也更不容易出错。
    var page by remember { mutableStateOf("") }
    if (page == "submit") {
        MiuixTheme(colors = watchColorsOf(LocalWatchDark.current)) {
            MarketSubmitScreen(a) { page = "" }
        }
        return
    }
    if (page == "mine") {
        MiuixTheme(colors = watchColorsOf(LocalWatchDark.current)) {
            MarketMineScreen(a) { page = "" }
        }
        return
    }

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
        Market.SRC_MIRROR -> "镜像加速"
        Market.SRC_CUSTOM -> "自定义地址"
        else -> "GitHub 官方"
    }

    fun refresh() {
        if (busy) return
        busy = true
        msg = "拉取中…"
        Market.refresh(a) { ok, m, list ->
            busy = false
            msg = m
            items = list
        }
    }

    // 进页面自动拉一次：只显示缓存的话，后台更新了清单也看不出来（和 MIMUX 一致）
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
            // 网页条目交给浏览器；一个浏览器都没有时 Links 会退回内置 WebView
            com.mimu.ui.pro.core.Links.open(a, item.url)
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
                        msg = "解析失败：${r.msg}（可改用浏览器打开）"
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

    WearPage("市场", "$srcName · ${items.size} 项", back) {
        enter(0) {
            WearCapsuleButton(
                text = if (busy) "刷新中…" else "刷新清单",
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { refresh() }
        }
        enter(1) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                WearCapsuleButton(
                    text = "提交到市场",
                    primary = false,
                    modifier = Modifier.weight(1f)
                ) { page = "submit" }
                WearCapsuleButton(
                    text = "我的投稿",
                    primary = false,
                    modifier = Modifier.weight(1f)
                ) { page = "mine" }
            }
        }

        // 分类筛选：只列出真的出现过的分类，避免空分类点了没内容
        if (cats.size > 1) {
            enter(2) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    cats.forEach { c ->
                        Box(Modifier.weight(1f)) {
                            WearCapsuleButton(
                                text = c,
                                primary = filter == c,
                                modifier = Modifier.fillMaxWidth()
                            ) { filter = c }
                        }
                    }
                }
            }
        }

        if (msg.isNotBlank()) {
            item {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.caption3,
                    color = WearSubText,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }

        (if (shownAll) shown else shown.take(40)).forEachIndexed { i, item ->
            enter(3 + i) {
                WMarketRow(
                    item = item,
                    progress = if (activeId == item.id) pct else -1,
                    enabled = activeId.isBlank()
                ) { start(item) }
            }
        }

        if (!shownAll && shown.size > 40) {
            enter(3 + 40) {
                WM3Row("显示更多", "还有 ${shown.size - 40} 项") { shownAll = true }
            }
        }
        if (shown.isEmpty() && !busy) {
            enter(3) {
                WM3Row("清单是空的", "换个数据源，或点上面的刷新") { refresh() }
            }
        }

        item { WM3Section("数据源") }
        val sources = listOf(
            Triple(Market.SRC_GITHUB, "GitHub 官方源", "直连，速度最快"),
            Triple(Market.SRC_MIRROR, "GitHub 镜像加速", "经中转，国内更稳"),
            Triple(Market.SRC_CUSTOM, "自定义地址", Market.remoteUrl(a).ifBlank { "还没填地址" })
        )
        sources.forEachIndexed { i, (s, name, tip) ->
            enter(4 + i) {
                WSelectCard(title = name, sub = tip, selected = source == s) { pickSource(s) }
            }
        }

        item {
            WM3Note("应用条目点一下直接下载并安装；网页条目交给浏览器打开。上传后会先进行审核，通过后才会出现在清单里。")
        }
    }
}

/**
 * 市场条目行：右侧显示动作（安装 / 打开）或下载进度。
 *
 * ★ 为什么不用 WNav：它只会在右侧画箭头，画不出"安装 43%"这种状态。
 *   市场页最需要一眼看清的就是"这条现在到哪一步了"。
 */
@Composable
private fun WMarketRow(
    item: MarketItem,
    progress: Int,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = { if (enabled) onClick() },
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        colors = CardDefaults.cardColors(containerColor = WM3.card, contentColor = WM3.title)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    color = WM3.title,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(
                        item.summary.takeIf { it.isNotBlank() },
                        item.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                        item.sizeText.takeIf { it.isNotBlank() }
                    ).joinToString(" · ").ifBlank { item.category },
                    color = WM3.sub,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    progress >= 0 -> "$progress%"
                    item.type == "apk" -> "安装"
                    else -> "打开"
                },
                color = WM3.accent,
                fontSize = 14.sp
            )
        }
    }
}


// =====================================================================
//  复用 MIMUX 内容的页面（快充加速）
//
//  ★ 实现只有一份（ui/SubScreens.kt 的 ChargeBoostContent），这里只负责套本套的深色配色，
//   和「关于页」用的是同一套路 —— 避免同一个功能在三套界面里各写一遍慢慢走样。
//  ★ 2026-11-28：iOS 动效整块下线（需求），这里只剩快充加速。
// =====================================================================

/** 快充加速（手表版配色：OLED 黑底 + systemBlue）。 */
@Composable
private fun WChargeBoost(a: MainActivity, back: () -> Unit) {
    MiuixTheme(colors = watchColorsOf(LocalWatchDark.current)) {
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

// =====================================================================
//  设置里的两个新页面（手表版，2026-11-20）
// =====================================================================

/**
 * 设置捷径 / 应用更新在手表版里直接复用 MIMUX 的实现。
 *
 * 为什么不各写一套手表版：这两个都是**低频、偏工具**的页面，
 * 一套列表 + 一个输入框，写第二遍只会让两边慢慢走样
 * （项目里已经吃过这个亏：三套界面各写一遍，改一处忘两处）。
 * 这里只负责套上当前明暗的手表色板，内容完全复用。
 */
@Composable
internal fun WShortcut(a: com.mimu.ui.pro.MainActivity, back: () -> Unit) {
    MiuixTheme(colors = watchColorsOf(LocalWatchDark.current)) {
        com.mimu.ui.pro.ui.SettingsShortcutScreen(a)
    }
}

@Composable
internal fun WUpdate(a: com.mimu.ui.pro.MainActivity, back: () -> Unit) {
    MiuixTheme(colors = watchColorsOf(LocalWatchDark.current)) {
        com.mimu.ui.pro.ui.UpdateScreen(a)
    }
}


/** 情绪测量（手表版）：复用 MIMUX 的实现，只换当前明暗的手表色板。 */
@Composable
internal fun WMood(a: com.mimu.ui.pro.MainActivity, back: () -> Unit) {
    MiuixTheme(colors = watchColorsOf(LocalWatchDark.current)) {
        com.mimu.ui.pro.ui.MoodScreen(a)
    }
}
