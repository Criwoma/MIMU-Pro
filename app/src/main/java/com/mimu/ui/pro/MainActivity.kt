package com.mimu.ui.pro

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.MutableState
import com.mimu.ui.pro.ui.UiTransitions
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.ui.AppRoot
import com.mimu.ui.pro.ui.DEV_UNLOCKED
import com.mimu.ui.pro.ui.DevHost
import com.mimu.ui.pro.ui.LaunchGate
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.HazeState
import com.mimu.ui.pro.ui.watch.ProvideWatchStyle
import com.mimu.ui.pro.ui.watch.mimuxColors
import com.mimu.ui.pro.ui.watch.watchColors
import com.mimu.ui.pro.ui.wear.AiAppRoot
import com.mimu.ui.pro.ui.wear.WearAppRoot
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * MainActivity —— 按「界面风格」挂载两棵彼此独立的 Compose 代码树。
 *
 * ★ 三套外观（三棵彼此独立的 Compose 树，但从同一份 Catalog 取功能清单）：
 *   · 手表适配版（默认）：ui/wear/WearApp —— 官方 Wear Compose。
 *     导航三级：分类列表 → 分类页（一个分类一页）→ 功能页（一个功能一页）。
 *   · AI 自绘版：ui/wear/AiApp + WearUi —— 纯 Compose Foundation 手绘，分类网格。
 *   · MIMUX：ui/AppRoot + SubScreens —— miuix 官方组件，功能最全。
 *   · 关于页三套统一用 MIMUX 版式（ui/AboutContent），只有配色不同。
 *   · 动效不随风格分叉：MotionSpec / UiMotion / UiTransitions 全局唯一，
 *     两套外观共用同一套曲线、时长与非对称进出。
 *   · 切换只改 uiStyleState.value，Compose 直接重组，不需要重启 Activity。
 *
 * 用 ComponentActivity 而不是 Activity：ComposeView 需要 Lifecycle 宿主。
 */
class MainActivity : ComponentActivity() {

    private lateinit var styleState: MutableState<UiStyle>

    /** 只读暴露给两套界面，读它会订阅重组。 */
    val uiStyleState: State<UiStyle> get() = styleState

    // =================================================================
    //  开发者选项（浮在三种界面之上，见 ui/DevPanel.kt）
    // =================================================================

    /**
     * 开发者选项当前阶段：**0 关闭 / 1 密码门 / 2 面板**。
     *
     * ★ 为什么状态放在 Activity 而不是某棵界面树里：
     *   需求「开发者选项三套风格都能进」。放在树里就必然要写三遍，
     *   而三遍迟早会不一致（历史上手表版就少过 6 个功能）。
     *   放在这里，三套界面共用同一个门、同一份状态。
     *
     * ★ 为什么不用 `by mutableStateOf`：Activity 不是 Composable，
     *   外面要的是「可被 Compose 订阅的 State」，所以存 MutableState 再暴露只读。
     */
    private val devStageState = mutableStateOf(0)
    val devStage: State<Int> get() = devStageState

    /** 打开开发者选项：没解锁过先过密码门，解锁过直接进面板（和 Android 一致）。 */
    fun openDev() {
        devStageState.value =
            if (prefs().getBoolean(DEV_UNLOCKED, false)) 2 else 1
    }

    /** 关掉浮层，回到原来的界面（不改解锁状态）。 */
    fun closeDev() {
        devStageState.value = 0
    }

    /** 密码通过：落盘 + 直接进面板。 */
    fun unlockDev() {
        prefs().edit().putBoolean(DEV_UNLOCKED, true).apply()
        devStageState.value = 2
    }

    /**
     * 手动关闭开发者选项总开关：清掉落盘状态。
     * 下次想再进来必须重新输密码 —— 跟 Android 的行为一致。
     */
    fun lockDev() {
        prefs().edit().putBoolean(DEV_UNLOCKED, false).apply()
        devStageState.value = 0
    }

    // =================================================================
    //  跨风格跳转通道
    // =================================================================

    /**
     * 一条「请当前这套界面跳到某路由」的请求。
     *
     * seq 是为了让**同一个路由连点两次**也能再次触发：
     * LaunchedEffect 以对象为 key，data class 相等就不会重启协程，
     * 序号不同 → 对象不同 → 每次都是新的一次请求。
     */
    data class NavRequest(val route: String, val seq: Long)

    private var navSeq = 0L
    private val navReqState = mutableStateOf<NavRequest?>(null)

    /** 三棵树都读它；变化时各自落到自己的 route 上。 */
    val navRequest: State<NavRequest?> get() = navReqState

    /**
     * 由浮层（开发者选项里的「市场与后台」「设置捷径」等）发起跳转。
     *
     * ★ 为什么不让浮层自己画那些页面：那些页面属于各套界面的导航体系，
     *   浮层只负责"告诉当前这棵树该去哪"。这样功能页永远只有一份实现。
     */
    fun requestRoute(route: String) {
        navSeq += 1
        navReqState.value = NavRequest(route, navSeq)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // ★ 2026-11-29：把 Context 交给「设置捷径」，读属性时要用它取应用名
        com.mimu.ui.pro.core.SettingsShortcut.appCtx = applicationContext
        super.onCreate(savedInstanceState)



        // Activity 字段初始化阶段 Context 还没 attach，SharedPreferences 必须等 onCreate
        styleState = mutableStateOf(StylePref.read(this))

        val cv = ComposeView(this).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindow
            )
            setContent {
                val style = styleState.value
                val route = intent?.getStringExtra("route").orEmpty()
                val reduced = StylePref.reducedMotion(this@MainActivity)
                // ★ 统一启动闸门：三套界面共用，不再是 MIMUX 私有的一层、
                //   也不会再出现"手表版直接白屏出现在你脸上"。
                //   内容树在闸门下面正常组合，圆环消失时首页已经是热的。
                // ★ 2026-11-29：毛玻璃的"模糊源"。
                //   内容树标记成 source，玻璃组件（glassSurface / GlassSurface）在
                //   API 31+ 上就能真的对内容取景模糊；API 27 自动退回半透明合成。
                val hazeState = remember { HazeState() }
                androidx.compose.runtime.CompositionLocalProvider(
                    com.mimu.ui.pro.ui.design.LocalHazeState provides hazeState
                ) {
                // 内容侧标记：31+ 才需要（低版本 hazeSource 不做任何事，但省掉一次无谓调用）
                val treeModifier =
                    if (com.mimu.ui.pro.ui.design.hazeSupported) {
                        androidx.compose.ui.Modifier
                            .fillMaxSize()
                            .hazeSource(hazeState)
                    } else {
                        androidx.compose.ui.Modifier.fillMaxSize()
                    }
                LaunchGate(this@MainActivity) {
                // 换风格走同一套动效语言：居中材质式淡入 + 0.98 缩放，280ms 进 / 200ms 出
                AnimatedContent(
                    targetState = style,
                    transitionSpec = { UiTransitions.style(reduced) },
                    label = "styleSwitch",
                    // 把三棵界面树登记成"被模糊源"（Haze 的内容侧）
                    modifier = treeModifier
                ) { s ->
                    when (s) {
                        // 手表版：官方 Wear Compose（ScalingLazyColumn 弧形滚动 + Chip）
                        UiStyle.WATCH -> WearAppRoot(this@MainActivity, route)
                        // AI 自绘版：纯 Foundation 手绘，另一种审美
                        UiStyle.AI -> AiAppRoot(this@MainActivity, route)
                        // MIMUX：原有 miuix 界面
                        UiStyle.MIUIX -> {
                            ProvideWatchStyle(false) {
                                MiuixTheme(
                        colors = remember(
                            com.mimu.ui.pro.center.ThemeCenter.currentId(this@MainActivity),
                            // 主题版本变化 → 重新取色（否则切完主题要重启才生效）
                            com.mimu.ui.pro.center.ThemeCenter.version
                        ) {
                            val t = com.mimu.ui.pro.center.ThemeCenter.current(this@MainActivity)
                            if (t.id == "default") mimuxColors()
                            else mimuxColors().copy(
                                background = t.background,
                                surface = t.surface,
                                surfaceContainer = t.surface,
                                surfaceContainerHigh = t.surface,
                                primary = t.primary,
                                onSurface = t.onSurface
                            )
                        }
                    ) {
                                    AppRoot(
                                        a = this@MainActivity,
                                        initialRoute = route
                                    )
                                }
                            }
                        }
                    }
                }
                // ★ 开发者选项：**盖在三棵树上面**，不属于任何一套风格。
                //   面板内部统一用 MIMUX 的版式（它是工具页，不是皮肤），
                //   所以这里自己套一层 ProvideWatchStyle + MiuixTheme ——
                //   否则在手表版里打开会没有 MiuixTheme，直接崩。
                ProvideWatchStyle(false) {
                    MiuixTheme(
                        colors = remember(
                            com.mimu.ui.pro.center.ThemeCenter.currentId(this@MainActivity),
                            // 主题版本变化 → 重新取色（否则切完主题要重启才生效）
                            com.mimu.ui.pro.center.ThemeCenter.version
                        ) {
                            val t = com.mimu.ui.pro.center.ThemeCenter.current(this@MainActivity)
                            if (t.id == "default") mimuxColors()
                            else mimuxColors().copy(
                                background = t.background,
                                surface = t.surface,
                                surfaceContainer = t.surface,
                                surfaceContainerHigh = t.surface,
                                primary = t.primary,
                                onSurface = t.onSurface
                            )
                        }
                    ) {
                        DevHost(this@MainActivity)
                    }
                }
                }
                }
            }
        }
        setContentView(cv)
    }

    /** 两套界面共用的唯一切换入口：写偏好 + 同步系统侧属性 + 触发重组。 */
    fun setUiStyle(style: UiStyle) {
        StylePref.write(this, style)
        styleState.value = style
    }

    /** 统一偏好文件，界面设置都存这里。 */
    fun prefs() = getSharedPreferences("mimu_settings", MODE_PRIVATE)

    fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
