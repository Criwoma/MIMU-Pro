package com.mimu.ui.pro

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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
import com.mimu.ui.pro.ui.watch.ProvideWatchStyle
import com.mimu.ui.pro.ui.watch.mimuxColors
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

    // =================================================================
    //  Root 闸门 & 启动权限自动检查（2026-12-18）
    // =================================================================

    /**
     * Root 检测结果：null = 检测中，true = 已拿到 uid 0，false = 未 root / 未授权。
     * 读到 false 时在根部弹 [com.mimu.ui.pro.ui.RootDeniedDialog] 拦住整个应用。
     */
    private val rootGateState = mutableStateOf<Boolean?>(null)
    private val rootGateReason = mutableStateOf("")

    /**
     * 保底状态快照：level > 0 表示 SystemUiGuard 已触发过保底。
     * 打开软件时据此弹告知窗（GuardRestoreDialog），提供一键恢复；关闭后不重复弹出。
     */
    private val guardGate = mutableStateOf<com.mimu.ui.pro.core.SystemUiGuard.State?>(null)

    /** 启动阶段是否已经自动检查过一轮权限（一个进程只自动跑一次）。 */
    private var permAutoChecked = false

    /** 云端公告前台轮询：20 秒检查一次 update.json，云端更新后实时弹出。 */
    private val announcementHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val announcementPoll = object : Runnable {
        override fun run() {
            com.mimu.ui.pro.core.CloudAnnouncement.refreshAsync(applicationContext)
            announcementHandler.postDelayed(this, 20_000L)
        }
    }

    /** 正在等待系统运行时权限对话框的结果。 */
    private var pendingRuntimePerm = false

    /**
     * 特殊权限的串行引导阶段：
     *   0 = 空闲；1 = 等系统悬浮窗授权页返回。
     */
    private var pendingPermStage = 0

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

    /**
     * 深链路由（`-n ... --es route <路由>`）。
     *
     * ★ 为什么存成状态而不是每次读 [Intent]：
     *   三棵树的 initialRoute 是在**组合时**取的。读 Activity 的 intent 字段，
     *   后续再来一条 Intent 不会触发重组（那不是 Compose 的状态），
     *   界面就一直停在原来的页面上。换成 MutableState 后，写它就等于通知三棵树。
     */
    private val deepRouteState = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        // ★ 2026-11-29：把 Context 交给「设置捷径」，读属性时要用它取应用名
        com.mimu.ui.pro.core.SettingsShortcut.appCtx = applicationContext
        super.onCreate(savedInstanceState)
        // 2027-01-01 Beta3.2.2 性能优化：桌面图标同步与液态玻璃清理挪到后台线程。
        // 两者都可能读/写 PackageManager 或通过 Root 写系统属性，不能占冷启动首帧关键路径。
        kotlin.concurrent.thread(name = "startup-maint") {
            runCatching { com.mimu.ui.pro.core.IconSwitcher.apply(this) }
            runCatching { com.mimu.ui.pro.hook.glass.AppGlass.forceHiddenOff(this) }
        }
        // ★ 2026-12-18 需求：应用字体默认全部使用系统的，不再自带字体。
        //   原先这里会在启动时后台下载霞鹜文楷并用反射替换全局默认字族；
        //   现在整条链路已移除（WenKaiFont / KaiTypeface / 楷体字体页均已删除），
        //   所有界面直接用系统默认字体渲染。

        // 从文件管理器/市场「打开」一个 .mimu-theme 进来：装好后自动启用。
        // ★ 安装是异步的（要解压 + 校验图片），所以界面会先按当前主题渲染，
        //   装完 select() 自增 ThemeCenter.version，颜色随即自动切到新主题。
        handleThemeIntent(intent)

        // 冷启动时把深链/ADB 路由记进状态；支持直接打开任意登记页面（开发者选项除外）。
        // ★ 2026-12-06：没通过设置向导v2 的话，首次启动直接落在向导页上 ——
        //   比在首页塞一张"新手提示"卡片更干净，也不用给三套界面各写一份引导。
        //   看完或跳过后由向导自己落标记（core/OnboardingV2）。
        val rawRoute = intent?.getStringExtra("route").orEmpty()
        if (!handleRouteExtra(rawRoute, fromNewIntent = false)) {
            deepRouteState.value =
                if (com.mimu.ui.pro.core.OnboardingV2.needGuide(this)) "guide" else ""
        }



        // Activity 字段初始化阶段 Context 还没 attach，SharedPreferences 必须等 onCreate
        styleState = mutableStateOf(StylePref.read(this))

        // ★ 2026-12-04：启动即后台查一次更新。
        //   不阻塞界面：线程里拉 releases，命中「重要更新」就把结论写进缓存，
        //   下一次冷启动「强制更新锁」就能同步读到（见 CriticalUpdate.cached）。
        //   失败静默 —— 网络问题不能把应用锁死。
        com.mimu.ui.pro.core.CriticalUpdate.checkAsync(this)
        // 2027-01-01：应用更新改为「关于页点击版本号」手动触发（UpdateQuickCheck.start），
        // 启动时不再自动检查普通更新；重要更新仍由 CriticalUpdate 检测并立即锁屏。
        // 云端公告状态初始化（实际拉取在 onResume 启动前台轮询）
        com.mimu.ui.pro.core.CloudAnnouncement.init(this)

        // ★ 2026-12-06：启动时把"用户选过的性能档"重新写一遍。
        //   原来只在「性能选择」页里点一下才 apply —— 装完新版本、或系统重启后，
        //   存档里写着"节能"，sysfs 却还是出厂 interactive / 1.6GHz，
        //   界面显示节能、实际满载跑。这种"说的和做的不一样"比功能没做更糟。
        //   放线程里做：一次 su 大约几十到几百毫秒，不能卡首帧。
        //
        // ★ 用 kotlin.concurrent.thread 而不是 Thread(Runnable)：
        //   runCatching 的返回值是 Result，直接当 Runnable 传会推成
        //   `() -> Result<Unit>`，SAM 转换匹配不上；而 thread{} 的形参是
        //   `() -> Unit`，lambda 末尾的值会被自动当 Unit 丢弃，不会报错。
        kotlin.concurrent.thread(name = "perf-reapply") {
            runCatching {
                // 第三级保底：全部 Root 提权停用后，开机/打开 App 不再自动写性能档。
                if (!com.mimu.ui.pro.core.SystemUiGuard.masterOff()) {
                    com.mimu.ui.pro.core.PerfEngine.apply(
                        com.mimu.ui.pro.core.PerfEngine.readMode(this), this
                    )
                }
                com.mimu.ui.pro.core.PerfSafety.syncProp(this)
            }
        }

        // ★ SystemUI 异常监控：开机/打开 App 时排队周期检测；保底状态与恢复见 core/SystemUiGuard.kt。
        kotlin.concurrent.thread(name = "sysui-guard") {
            runCatching {
                com.mimu.ui.pro.core.SystemUiGuard.ensureScheduled(applicationContext)
                com.mimu.ui.pro.core.SystemUiGuard.check(applicationContext)
            }
            runOnUiThread {
                guardGate.value = com.mimu.ui.pro.core.SystemUiGuard.state(applicationContext)
            }
        }

        val cv = ComposeView(this).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindow
            )
            setContent {
                // ══════════════════════════════════════════════════════
                //  强制更新锁（2026-12-04）
                // ══════════════════════════════════════════════════════
                //  ★ 为什么放在最前面、而且不包 Box：
                //    根作用域里的多个 Composable 是垂直排列的。这一块 fillMaxSize
                //    会把后面的整棵树推到屏幕外 —— 效果上等于"只剩这个锁"，
                //    而不用改动下面那一大段嵌套结构（少动一次就少一次括号风险）。
                //    底下那棵树虽然还在组合，但一个像素都露不出来，也点不到。
                //
                //  ★ 2026-12-05：用 remember 包住。
                //    cached() 会读 SharedPreferences —— 那是磁盘 IO，
                //    直接写在组合体里等于把它塞进首帧关键路径，
                //    冷启动时会白白多花几十毫秒（这个项目里已经踩过一次同样的坑）。
                //    remember 保证整个进程只算一次。
                val critLive = com.mimu.ui.pro.core.CriticalUpdate.pendingState.value
                val critReady = com.mimu.ui.pro.core.CriticalUpdate.checkedState.value
                val critCached = remember {
                    com.mimu.ui.pro.core.CriticalUpdate.cached(this@MainActivity)
                }
                // 重要更新检测完成后立即响应：有 urgent 就显示强制更新锁；检查完成且无 urgent 则收起旧缓存锁。
                val critGate = critLive ?: if (!critReady) critCached else null
                if (critGate != null &&
                    com.mimu.ui.pro.core.UpdateJudge.isUpdateAvailable(
                        com.mimu.ui.pro.BuildConfig.VERSION_NAME,
                        com.mimu.ui.pro.BuildConfig.VERSION_CODE,
                        critGate.tag,
                        critGate.versionCode
                    )
                ) {
                    com.mimu.ui.pro.ui.CriticalLockHost(this@MainActivity, critGate)
                }

                // ★ Root 闸门（2026-12-18）：没有 root 或未授权时，自动弹出不可取消的弹窗
                //   拦截整个应用；弹窗里可以重新检测或退出。
                if (rootGateState.value == false) {
                    com.mimu.ui.pro.ui.RootDeniedDialog(
                        reason = rootGateReason.value,
                        onRetry = { checkRootGate() },
                        onExit = { finishAffinity() }
                    )
                }

                // ★ 保底告知窗：曾触发保底（level > 0）时弹出，列出被取消的修改，可一键恢复。
                val guardSnap = guardGate.value
                if (guardSnap != null && guardSnap.level > 0) {
                    com.mimu.ui.pro.ui.GuardRestoreDialog(
                        actions = guardSnap.actions,
                        onRestore = {
                            kotlin.concurrent.thread {
                                runCatching {
                                    com.mimu.ui.pro.core.SystemUiGuard.restore(applicationContext)
                                }
                                runOnUiThread {
                                    guardGate.value =
                                        com.mimu.ui.pro.core.SystemUiGuard.state(applicationContext)
                                }
                            }
                        },
                        onDismiss = { guardGate.value = null }
                    )
                }

                val style = styleState.value
                val route = deepRouteState.value
                // ★ 统一启动闸门：三套界面共用，不再是 MIMUX 私有的一层、
                //   也不会再出现"手表版直接白屏出现在你脸上"。
                //   内容树在闸门下面正常组合，圆环消失时首页已经是热的。
                // 2026-12-27：已移除 Haze 毛玻璃依赖，应用内玻璃改由本地半透明合成/Qyin 液态玻璃承担。
                // 换风格走同一套动效语言：居中材质式淡入 + 0.98 缩放，280ms 进 / 200ms 出
                AnimatedContent(
                    targetState = style,
                    transitionSpec = { UiTransitions.style() },
                    label = "styleSwitch",
                    modifier = androidx.compose.ui.Modifier.fillMaxSize()
                ) { s ->
                when (s) {
                    // 手表版：官方 Wear Compose（ScalingLazyColumn 弧形滚动 + Chip）
                    UiStyle.WATCH -> WearAppRoot(this@MainActivity, route)
                    // AI 自绘版：纯 Foundation 手绘，另一种审美
                    UiStyle.AI -> AiAppRoot(this@MainActivity, route)
                    // MIMUX：原有 miuix 界面
                    UiStyle.MIUIX -> {
                        ProvideWatchStyle(false) {
                            // 2026-12-04 完整换皮：字号倍率 + 尺寸（间距）倍率。
                            //   走 LocalDensity 一次性影响全局所有 fontSize 与 dp ——
                            //   不必逐处改 TextStyle，也不会漏掉哪个页面。
                            //   范围在 ThemeCenter 里收窄到 0.92-1.08：手表屏太小，放大会溢出。
                            val skinTheme = remember(
                                com.mimu.ui.pro.center.ThemeCenter.currentId(this@MainActivity),
                                com.mimu.ui.pro.center.ThemeCenter.version
                            ) { com.mimu.ui.pro.center.ThemeCenter.current(this@MainActivity) }
                            val skinDensity = LocalDensity.current
                            CompositionLocalProvider(
                                LocalDensity provides Density(
                                    density = skinDensity.density * skinTheme.densityScale,
                                    fontScale = skinDensity.fontScale * skinTheme.fontScale
                                )
                            ) {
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
                            onSurface = t.onSurface,
                            // 2026-12-04：次要文字也跟着主题走。
                            // miuix 的 onSurfaceVariantSummary 默认是 60% 黑，
                            // 深色主题下不改它，副标题和说明文字会糊在深底上看不见。
                            onSurfaceVariantSummary = t.onSurface.copy(alpha = 0.62f)
                        )
                    }
                ) {
                                AppRoot(
                                    a = this@MainActivity,
                                    initialRoute = route
                                )
                            }
                            }   // <- CompositionLocalProvider（换皮：字号/尺寸倍率）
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
                            onSurface = t.onSurface,
                            // 2026-12-04：次要文字也跟着主题走。
                            // miuix 的 onSurfaceVariantSummary 默认是 60% 黑，
                            // 深色主题下不改它，副标题和说明文字会糊在深底上看不见。
                            onSurfaceVariantSummary = t.onSurface.copy(alpha = 0.62f)
                        )
                    }
                ) {
                    DevHost(this@MainActivity)
                }
            }

            // ★ 2026-12-31：云端实时公告浮层 —— 盖在三套界面和开发者选项之上，
            //   update.json 的 announcement 更新后会自动重新弹出。
            com.mimu.ui.pro.ui.CloudAnnouncementHost(this@MainActivity)
            // ★ 2026-12-31：版本名不一致但云端 VersionCode 更高时的更新确认弹窗，
            //   按当前界面风格分别使用 MIMUX / 手表版 / AI 各自控件。
            com.mimu.ui.pro.ui.UpdateMismatchHost(this@MainActivity, style)
            // ★ 2027-01-01：关于页点击版本号触发的「正在检查更新中 / 当前你已是最新版本」提示框。
            com.mimu.ui.pro.ui.UpdateQuickCheckHost(this@MainActivity)
            
            }
        }
        setContentView(cv)
        // 启动即检测 root：无 root / 未授权 → 弹窗拦截；有 root → 继续自动检查权限。
        checkRootGate()
    }

    // =================================================================
    //  Root 闸门 & 权限自动请求
    // =================================================================

    /**
     * 后台检测 Root 状态，结果回主线程更新闸门状态。
     *
     * ★ 放后台线程：su 往返要几百毫秒（还可能等 Root 管理器弹授权框），
     *   放主线程会把首帧卡住。检测期间 rootGateState 为 null，界面先正常渲染。
     */
    private fun checkRootGate() {
        rootGateState.value = null
        rootGateReason.value = ""
        kotlin.concurrent.thread(name = "root-gate") {
            val probe = runCatching {
                com.mimu.ui.pro.core.Root.probe()
            }.getOrElse {
                com.mimu.ui.pro.core.Root.Probe(false, "", "", it.message ?: "检测失败")
            }
            runOnUiThread {
                rootGateState.value = probe.ok
                rootGateReason.value = probe.reason
                if (probe.ok && !permAutoChecked) {
                    permAutoChecked = true
                    // ★ 启动时自动检测一次权限：缺什么就直接拉起系统默认授权窗口
                    ensurePermissions()
                }
            }
        }
    }

    /**
     * 自动检查并申请缺失权限（启动时、向导的权限步骤都会调用）。
     *
     * 顺序：
     *   ① 运行时权限（存储 / 心率传感器）→ 系统默认 requestPermissions 对话框；
     *   ② 悬浮窗 → 系统「显示在其他应用上层」授权页。
     * ② 属于特殊权限，系统没有可编程的请求对话框，只能直接打开对应的授权页。
     * 不再检查无障碍：权限窗已改由模块 Hook 系统权限页后自绘，不依赖任何无障碍服务。
     */
    fun ensurePermissions() {
        if (pendingRuntimePerm || pendingPermStage != 0) return
        val missing = ArrayList<String>()
        if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (checkSelfPermission(android.Manifest.permission.BODY_SENSORS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(android.Manifest.permission.BODY_SENSORS)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            missing.add("android.permission.POST_NOTIFICATIONS")
        }
        if (missing.isNotEmpty()) {
            pendingRuntimePerm = true
            requestPermissions(missing.toTypedArray(), REQ_PERM_BOOT)
            return
        }
        continueSpecialPermissions()
    }

    /** 运行时权限处理完之后，继续检查悬浮窗（不再检查无障碍）。 */
    private fun continueSpecialPermissions() {
        if (pendingPermStage != 0) return
        if (!android.provider.Settings.canDrawOverlays(this)) {
            pendingPermStage = 1
            val ok = runCatching {
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:$packageName")
                    )
                )
            }.isSuccess
            // 某些 ROM 没有这个页面：别卡在等待状态，直接结束本轮
            if (!ok) pendingPermStage = 0
            return
        }
    }

    override fun onResume() {
        super.onResume()
        // 从系统悬浮窗授权页返回：本轮引导结束（不再检查无障碍）
        if (pendingPermStage == 1) pendingPermStage = 0
        // 云端公告：前台实时轮询（打开/回到前台立即拉一次，此后每 20 秒一次）
        com.mimu.ui.pro.core.CloudAnnouncement.init(this)
        announcementHandler.removeCallbacks(announcementPoll)
        announcementPoll.run()
    }

    override fun onPause() {
        super.onPause()
        announcementHandler.removeCallbacks(announcementPoll)
    }

    override fun onDestroy() {
        com.mimu.ui.pro.core.AutoUpdate.stop(this)
        super.onDestroy()
    }

    /** 两套界面共用的唯一切换入口：写偏好 + 同步系统侧属性 + 触发重组。 */
    /** 「打开主题包」时若缺存储权限，先把 uri 存下来，授权回来再装。 */
    private var pendingThemeUri: android.net.Uri? = null
    private val REQ_STORAGE = 1001
    /** 启动 / 向导阶段自动申请运行时权限的请求码。 */
    private val REQ_PERM_BOOT = 1002

    fun setUiStyle(style: UiStyle) {
        StylePref.write(this, style)
        styleState.value = style
        // 「跟随界面风格」图标模式下，切风格同时换桌面图标
        com.mimu.ui.pro.core.IconSwitcher.onStyleChanged(this, style)
    }

    /** 统一偏好文件，界面设置都存这里。 */
    fun prefs() = getSharedPreferences("mimu_settings", MODE_PRIVATE)

    /**
     * 应用**已经在运行时**又收到一条 Intent（例如再从快捷入口跳某个功能页）。
     *
     * ★ 以前没有这个方法，后果是：应用开着的时候，带 `--es route` 的启动请求只
     *   替换了 Activity 的 intent 字段，而三棵树的目标路由是组合时读一次的，
     *   没有任何状态变化去触发重组 —— 现象就是"点了一点反应都没有"，
     *   只有把进程杀掉重进才生效。排查时很容易误判成快捷入口没配对。
     *
     * ★ 两条路一起走：写状态（给 initialRoute 用）+ 发跳转请求（给已经在跑的树用）。
     *   只写状态的话，树的 remember 不会重置，页面还是停在原处。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // 先换掉 intent 字段，后面 getIntent() 拿到的才是最新的一条
        setIntent(intent)
        // 运行中「打开主题包」同样要能装上，不只是冷启动那一次
        handleThemeIntent(intent)

        val raw = intent.getStringExtra("route").orEmpty()
        if (raw.isBlank()) return
        handleRouteExtra(raw, fromNewIntent = true)
    }

    /**
     * 处理 `--es route <页面标识>`：既有设置捷径、磁贴与 ADB调试 共用。
     * 返回 true 表示已经消费；开发者选项与未知页面会提示但不跳转。
     * 导航别名（home / tab:xxx / cat:xxx）通过 requestRoute 交给当前风格树落地；
     * 冷启动时 requestRoute 在组合前已写入 navReqState，树首次组合的 LaunchedEffect 会执行它。
     */
    private fun handleRouteExtra(raw: String, fromNewIntent: Boolean): Boolean {
        if (raw.isBlank()) return false
        return when (val hit = com.mimu.ui.pro.ui.AdbRoutes.resolve(raw)) {
            is com.mimu.ui.pro.ui.AdbRoutes.Hit.Ok -> {
                val target = hit.route
                if (com.mimu.ui.pro.ui.AdbRoutes.isNavigationRoute(target)) {
                    if (!fromNewIntent) deepRouteState.value = ""
                    requestRoute(target)
                } else {
                    deepRouteState.value = target
                    if (fromNewIntent) requestRoute(target)
                }
                true
            }
            com.mimu.ui.pro.ui.AdbRoutes.Hit.Forbidden -> {
                toast("开发者选项不支持通过 ADB 打开")
                false
            }
            com.mimu.ui.pro.ui.AdbRoutes.Hit.Unknown -> {
                toast("ADB调试：未知页面 $raw")
                false
            }
        }
    }

    /**
     * 处理「打开主题包」进来的 Intent。
     *
     * ★ 为什么要做这条链路（2026-11-29）：手表上从「最近」翻文件太痛苦，
     *   而市场下载完 .mimu-theme 后系统会给出「打开方式」，点一下就能装是最顺的路径。
     *
     * 两条读取路径：
     *   · content:// —— 文件管理器给的临时授权，直接 contentResolver 读；
     *   · file://    —— App 没有存储权限，读不了公开目录，走 root 把文件拷进私有缓存再读
     *                   （本机有 root，且这是用户主动点开的文件，不存在越权读别人数据）。
     */
    private fun handleThemeIntent(i: Intent?) {
        if (i?.action != Intent.ACTION_VIEW) return
        val uri = i.data ?: return
        val name = uri.lastPathSegment.orEmpty()
        // content:// 的 lastPathSegment 常常是 id 而不带扩展名，这里再按 MIME 兜底识别；
        // 真正的格式校验仍由 ThemeCenter.install 解压 / 解析时完成
        val type = i.type.orEmpty()
        val looksArchive = name.endsWith(".mimu-theme") ||
            type.contains("zip") || type.contains("octet-stream") || type.contains("x-compressed")
        if (!looksArchive) return

        // ★ 读 /sdcard 需要存储权限；没有就先申请，授权回来再继续（不丢这次点击）。
        if (!hasStorage()) {
            pendingThemeUri = uri
            requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
            return
        }
        installThemeFrom(uri)
    }

    private fun hasStorage(): Boolean = try {
        checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        true
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // 启动 / 向导阶段的自动权限申请：继续检查悬浮窗（不检查无障碍）
        if (requestCode == REQ_PERM_BOOT) {
            pendingRuntimePerm = false
            continueSpecialPermissions()
            return
        }
        if (requestCode != REQ_STORAGE) return
        val uri = pendingThemeUri
        pendingThemeUri = null
        if (uri == null) return
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            installThemeFrom(uri)
        } else {
            Toast.makeText(this, "需要「读取存储」权限才能打开主题包", Toast.LENGTH_LONG).show()
        }
    }

    /** 真正的安装：先按 uri 读（content:// 授权可用），失败再按路径读（file://）。 */
    private fun installThemeFrom(uri: android.net.Uri) {
        Thread({
            val result = runCatching {
                val direct = com.mimu.ui.pro.center.ThemeCenter.install(applicationContext, uri)
                if (direct.isSuccess) direct else fallbackFromPath(uri)
            }.getOrElse { Result.failure(it) }

            runOnUiThread {
                // Activity 已结束就不再弹 Toast / 切主题，避免在销毁后的界面上回调造成泄漏
                if (isFinishing) return@runOnUiThread
                runCatching {
                    result.onSuccess { t ->
                        com.mimu.ui.pro.center.ThemeCenter.select(applicationContext, t.id)
                        Toast.makeText(this, "已安装并启用主题「${t.name}」", Toast.LENGTH_SHORT).show()
                    }.onFailure { e ->
                        Toast.makeText(this, "主题安装失败：${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, "theme-import").start()
    }

    /** file:// 走不动时的兜底：用 root 把文件拷进私有缓存，再按本地文件安装。 */
    private fun fallbackFromPath(uri: android.net.Uri): Result<com.mimu.ui.pro.center.ThemeCenter.Theme> {
        val path = uri.path ?: return Result.failure(Exception("无法读取该文件"))
        // 文件名里的单引号要转义，否则会打断 shell 引号、造成命令注入
        val safePath = path.replace("'", "'\\''")
        val tmp = java.io.File(cacheDir, "incoming.mimu-theme")
        val cmd = "cat '$safePath' > '${tmp.absolutePath}' 2>/dev/null; " +
                "chown ${android.os.Process.myUid()}:${android.os.Process.myUid()} '${tmp.absolutePath}' 2>/dev/null; " +
                "chmod 600 '${tmp.absolutePath}' 2>/dev/null; " +
                "restorecon '${tmp.absolutePath}' 2>/dev/null"
        com.mimu.ui.pro.core.Root.execAndWait(cmd)
        if (!tmp.isFile || tmp.length() == 0L) {
            return Result.failure(Exception("打不开文件（可能需要存储权限）"))
        }
        return com.mimu.ui.pro.center.ThemeCenter.installFromFile(applicationContext, tmp)
    }

    fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
