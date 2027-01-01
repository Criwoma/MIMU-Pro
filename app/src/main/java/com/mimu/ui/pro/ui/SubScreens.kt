package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import androidx.compose.foundation.layout.Arrangement
import com.mimu.ui.pro.ui.design.MxButton
import com.mimu.ui.pro.ui.design.MxChoice
import com.mimu.ui.pro.ui.design.HxSectionTitle
import com.mimu.ui.pro.ui.design.HxSwitch
import com.mimu.ui.pro.ui.design.HxSwitchRow
import com.mimu.ui.pro.ui.design.HxRow
import com.mimu.ui.pro.core.EyeCare
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Sidebar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.mimu.ui.pro.core.WifiDisplay
import android.widget.Toast
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.ChargeBoost
import com.mimu.ui.pro.core.IslandCfg
import com.mimu.ui.pro.core.IslandSettings
import com.mimu.ui.pro.core.TestNotiReceiver
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// —— 手表本机功能（天气 / 手电筒 / 秒表）——
import android.os.SystemClock
import android.os.Vibrator
import android.view.WindowManager
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.mimu.ui.pro.core.Weather
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.market.Market
import com.mimu.ui.pro.core.market.MarketItem
import com.mimu.ui.pro.core.market.Lanzou
import com.mimu.ui.pro.ui.watch.LocalWatch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.text.input.rememberTextFieldState

/**
 * SubScreens —— 二级功能页。
 *
 * 每个页面都是独立的 @Composable，由 AppRoot 的路由切换，
 * 顶栏的返回按钮由 AppRoot 统一提供。
 */

@Composable
internal fun PageShell(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LocalWatch.current.pageInset)
    ) {
        content()
        Spacer(Modifier.height(LocalWatch.current.sectionGap * 2))
    }
}

@Composable
internal fun SectionTitle(text: String) {
    // ★ 2026-11-28 UI 收口：与 AppRoot 的 SectionTitleMx 统一，都用官方 SmallTitle。
    // ★ 2026-12-18 再收口：转调 design/Hx.kt 的 HxSectionTitle —— 两处原先各自手写
    //   padding（top 16/bottom 6 与 top 18/bottom 8），同一级标题在不同页面高度不一样；
    //   现在全应用只剩这一份排版。
    HxSectionTitle(text)
}

@Composable
internal fun InfoCard(text: String) {
    LiquidCard(Modifier.fillMaxWidth()) {
        BasicText(
            text = text,
            modifier = Modifier.padding(16.dp),
            style = TextStyle(
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 19.sp
            )
        )
    }
}

// =====================================================================
//  WebView 锁定
// =====================================================================

// ★ 2026-12-04 需求：删除「WebView 锁定」与「系统伪装」两个功能页。
//   两页的实现（WebViewScreen / SpoofScreen）已整体移除，
//   对应的 Catalog 条目与路由也一并清掉 —— 不留"点了没反应"的死入口。
//   历史：SpofScreen 曾负责改写 ro.product.model / display.id 等属性，
//   用途有限且容易被系统 OTA 覆盖，按需求下线。

@Composable
fun ConsoleScreen(a: MainActivity) {
    val state = rememberTextFieldState("id")
    var out by remember { mutableStateOf("") }

    PageShell {
        SectionTitle("命令")
        LiquidCard(Modifier.fillMaxWidth()) {
            TextField(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                label = "命令"
            )
        }

        Spacer(Modifier.height(10.dp))
        MxButton(text = "执行", onClick = {
                val cmd = state.text.toString().trim()
                if (cmd.isEmpty()) return@MxButton
                out = "执行中…"
                Root.exec(cmd, onDone = { r ->
                    out = r.trim().ifEmpty { "（无输出）" }
                })
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp))

        SectionTitle("输出")
        InfoCard(out)
    }
}

// =====================================================================
//  加载动画设置
// =====================================================================

// =====================================================================
//  关于
// =====================================================================

@Composable
fun AboutScreen(a: MainActivity, onDev: () -> Unit = {}) {
    // 关于页现在**三套界面各写一份版式**（2026-11-28 按需求拆分）：
    //   MIMUX → 本文件这套（ui/AboutContent.kt，miuix 官方卡片）
    //   手表版 → ui/wear/WearAbout.kt
    //   AI 版 → ui/wear/AiAbout.kt
    // 内容（版本 / 包名 / 作用域 / 致谢统计）统一来自 ui/AboutCommon.kt，不会各说各话。
    // ★ 2026-11-28 更正上一条注释：onDev 不再是"只有 MIMUX 接路由"——
    //   三套界面都接的是 Activity 的浮层（a.openDev），同一个密码门、同一份面板。
    PageShell { AboutContent(a, onDev) }
}

// =====================================================================
//  护眼模式
// =====================================================================

@Composable
fun EyeCareScreen(a: MainActivity) {
    var on by remember { mutableStateOf(EyeCare.isOn(a)) }
    var alpha by remember { mutableStateOf(EyeCare.alphaPercent(a)) }

    fun apply(v: Boolean, al: Int) {
        on = v
        alpha = al
        EyeCare.set(a, v, al)
    }

    PageShell {
        SectionTitle("开关")
        LiquidCard(Modifier.fillMaxWidth()) {
            HxSwitchRow(
                title = "护眼模式",
                summary = if (on) "已开启 · 浓度 $alpha%" else "未开启",
                checked = on,
                onCheckedChange = { v -> apply(v, alpha) }
            )
        }

        SectionTitle("浓度")
        LiquidCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                val presets = listOf(8, 12, 16, 20, 26, 32)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { v ->
                        // ★ 2026-12-18 恢复官方控件：这里原先被改成手写 Box + 圆角底色 + clickable，
                        //   现统一走 MxChoice（官方 Button 封装），选中态与按压反馈和全应用一致。
                        MxChoice(
                            text = "$v%",
                            selected = alpha == v,
                            modifier = Modifier.weight(1f),
                            onClick = { apply(on, v) }
                        )
                    }
                }
            }
        }

        SectionTitle("预览")
        LiquidCard(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .background(Color(EyeCare.overlayColor(alpha))),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = "遮罩效果示意",
                    style = TextStyle(fontSize = 12.sp, color = Color(0xFF4A2E00))
                )
            }
        }
    }
}

// =====================================================================
//  投屏（协议待定，先出界面）
// =====================================================================

@Composable
fun CastScreen(a: MainActivity) {
    var st by remember { mutableStateOf<WifiDisplay.State?>(null) }
    var probed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        while (true) {
            // 反射读系统 WFD 状态：放 IO 线程，避免个别固件反射偏慢拖主线程
            st = withContext(Dispatchers.IO) { WifiDisplay.read(a) }
            probed = true
            delay(MotionSpec.UI_HEARTBEAT_MS)
        }
    }

    fun openSystemCast() {
        try {
            a.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_CAST_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {
            try {
                a.startActivity(
                    android.content.Intent("android.settings.WIFI_DISPLAY_SETTINGS")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
                Toast.makeText(a, "本机没有投屏设置页", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val state = st
    val statusTitle = when {
        !probed -> "检测中…"
        state == null -> "系统未提供无线显示"
        state.activeName != null -> "已连接 · ${state.activeName}"
        state.connecting -> "正在连接…"
        else -> "未连接"
    }
    val statusSummary = when {
        state == null -> "本机 WFD 服务不可用（可能被厂商移除）"
        state.activeName != null -> "点击断开或换设备"
        state.scanning -> "系统正在扫描接收端"
        else -> "点击打开系统投屏页发起连接"
    }

    PageShell {
        SectionTitle("状态")
        // ★ 2026-11-27：单条跳转 → 官方 ArrowPreference（经 HxRow 封装）
        HxRow(
            title = statusTitle,
            summary = statusSummary,
            onClick = {
                // 已连接 → 断开；未连接 → 触发系统重新扫描并留在本页
                if (state?.activeName != null) {
                    scope.launch(Dispatchers.IO) {
                        val ok = WifiDisplay.disconnect(a)
                        withContext(Dispatchers.Main) {
                            if (ok) Toast.makeText(a, "已断开", Toast.LENGTH_SHORT).show()
                            else openSystemCast()
                        }
                    }
                } else {
                    scope.launch(Dispatchers.IO) { WifiDisplay.rescan(a, true) }
                    Toast.makeText(a, "正在扫描接收端", Toast.LENGTH_SHORT).show()
                }
            }
        )

        SectionTitle("已发现设备")
        LiquidCard(Modifier.fillMaxWidth()) {
            val list = state?.devices.orEmpty()
            if (list.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BasicText(
                        text = if (state?.scanning == true) "扫描中…" else "暂无接收端",
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MxButton(text = "重新扫描", onClick = {
                            scope.launch(Dispatchers.IO) { WifiDisplay.rescan(a, true) }
                            Toast.makeText(a, "正在扫描接收端", Toast.LENGTH_SHORT).show()
                        })
                        MxButton(text = "系统投屏页", onClick = { openSystemCast() })
                    }
                }
            } else {
                list.forEachIndexed { i, d ->
                    if (i > 0) HxDivider()
                    BasicComponent(
                        title = d.name,
                        summary = if (d.available) "可用 · ${d.address}" else "不可用 · ${d.address}",
                        // ★ 2026-12-04 接管：点设备直接在应用内发起连接（root 提权 + 反射）。
                        //   失败才退到系统投屏页 —— 保证功能在任何机型上都不会"点了没反应"。
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                val ok = WifiDisplay.connect(a, d.address)
                                withContext(Dispatchers.Main) {
                                    if (ok) {
                                        Toast.makeText(a, "正在连接「${d.name}」", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(a, "接管失败，转到系统投屏页", Toast.LENGTH_SHORT).show()
                                        openSystemCast()
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

/**
 * 侧边栏页 —— 全局侧滑**应用快捷面板**。
 *
 * 面板本体在 [com.mimu.ui.pro.core.SidebarService] 里（前台服务 + 悬浮窗），
 * 这一页负责：开关、权限提示、**往面板里放哪些应用**、说明。
 */
@Composable
fun SidebarScreen(a: MainActivity) {
    var on by remember { mutableStateOf(Sidebar.isOn(a)) }
    var allowed by remember { mutableStateOf(Sidebar.canDraw(a)) }
    var chosen by remember { mutableStateOf<List<String>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    var appsLoaded by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf<List<android.content.pm.ApplicationInfo>>(emptyList()) }
    // 应用列表 / 已选列表都走后台加载：遍历已安装应用 + 每个包查 launcher Intent 在主线程上会卡好几秒。
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            Sidebar.launchableApps(a) to Sidebar.apps(a)
        }
        all = loaded.first
        chosen = loaded.second
        appsLoaded = true
    }
    // 授权是异步的（root appops），用协程延后再读一次状态
    val scope = rememberCoroutineScope()

    fun refreshPerms() {
        scope.launch {
            delay(600)
            allowed = Sidebar.canDraw(a)
        }
    }

    /**
     * 开关一个应用。
     *
     * ★ 这里是**唯一的写入口** —— 面板里不再提供任何增删排序。
     *   一个地方写、一个地方读（属性），就不存在两份数据互相覆盖。
     */
    fun toggleApp(pkg: String, label: String, want: Boolean) {
        val cur = chosen.toMutableList()
        if (want) {
            if (pkg in cur) return
            if (cur.size >= Sidebar.MAX_APPS) {
                msg = "最多 ${Sidebar.MAX_APPS} 个，先关掉一个再加"
                return
            }
            cur.add(pkg)
        } else {
            cur.remove(pkg)
        }
        chosen = cur
        Sidebar.setApps(a, cur)
        msg = if (want) "已加入「$label」" else "已移出「$label」"
    }

    PageShell {
        SectionTitle("开关")
        LiquidCard(Modifier.fillMaxWidth()) {
            HxSwitchRow(
                title = "侧边栏",
                summary = if (on) "已开启 · 点屏幕右缘的白色小条即可呼出" else "未开启",
                checked = on,
                onCheckedChange = { v ->
                    on = v
                    Sidebar.set(a, v)
                    chosen = Sidebar.apps(a)
                    refreshPerms()
                    // ★ 写回校验：这台机器上 setprop 可能被 SELinux 拦、也可能没 root，
                    //   失败时以前是静默的 —— 表现就是"开关拨了又自己回去、右缘没有把手"。
                    //   这里等一秒读一次真实值，对不上就把开关拨回去并说清原因。
                    scope.launch {
                        delay(1000)
                        val raw = withContext(Dispatchers.IO) {
                            com.mimu.ui.pro.core.Root.prop("persist.mimupro.sidebar")
                        }.trim()
                        val real = raw == "1"
                        if (real != v) {
                            on = real
                            msg = if (v) "开启未生效：系统属性未写入，请检查 Root 授权"
                            else "关闭未生效：系统属性未写入，请检查 Root 授权"
                        }
                    }
                }
            )
        }

        // ★ 2026-11-28 需求：**去掉应用内「申请悬浮窗权限」的提示**。
        //   凡是能 root 解决的一律用 root：开启侧边栏时已经静默授予了，
        //   再让使用者点一次"授予权限"纯属多余（而且看着像 App 没做完）。
        //   真失败时服务自己不会起来，使用者关掉再开一次即可。

        SectionTitle("面板应用（已选 ${chosen.size} / ${Sidebar.MAX_APPS}）")
        if (!appsLoaded) {
            LiquidCard(Modifier.fillMaxWidth()) {
                BasicText(
                    text = "正在加载应用列表…",
                    modifier = Modifier.padding(14.dp),
                    style = TextStyle(fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                )
            }
        } else LiquidCard(Modifier.fillMaxWidth()) {
            // 已加入的排前面：进来最想看的是"我现在放了哪些"
            val ordered = remember(chosen, all) {
                all.sortedWith(
                    compareByDescending<android.content.pm.ApplicationInfo> { info ->
                        info.packageName in chosen
                    }.thenBy { Sidebar.label(a, it.packageName).lowercase() }
                )
            }
            ordered.forEachIndexed { idx, info ->
                if (idx > 0) HxDivider()
                val pkg = info.packageName
                val label = Sidebar.label(a, pkg)
                val inPanel = pkg in chosen
                // ★ 2026-12-18：同统一走 HxSwitchRow（整行可点 + 开关配色走同一份映射）。
                HxSwitchRow(
                    title = label,
                    summary = if (inPanel) "在面板里" else "不在面板里",
                    checked = inPanel,
                    onCheckedChange = { want -> toggleApp(pkg, label, want) }
                )
            }
        }

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = msg,
                style = TextStyle(fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
            )
        }
    }
}

/**
 * ChargeBoostScreen —— 快充加速（可选功能，需要 Root）。
 *
 * 直接把目标电流写进充电 IC 的 force_chg_cur（单位 mA）。
 * 数据来源与安全边界都写在 [ChargeBoost] 的文件头里，这里只负责交互：
 *   · 开关 + 四档预设（400 / 600 / 800 / 1000）
 *   · 实时读数（电流 / 温度 / 状态），2 秒刷新一次
 *   · 节点不存在时开关置灰并说明原因，不假装成功
 */
@Composable
fun ChargeBoostScreen(a: MainActivity) {
    PageShell { ChargeBoostContent(a) }
}

/**
 * 快充加速的**内容**（不含外层滚动容器）。
 *
 * ★ 三套界面共用同一份实现：MIMUX 用 PageShell 包；手表版 / AI 版套自己的
 *   深色 MiuixTheme 再放进来 —— 和关于页同一套路，避免三处各写一份慢慢走样。
 */
@Composable
fun ChargeBoostContent(a: MainActivity) {
    val supported = remember { ChargeBoost.supported() }
    var on by remember { mutableStateOf(ChargeBoost.isOn(a)) }
    var ma by remember { mutableStateOf(ChargeBoost.targetMa(a)) }
    var cur by remember { mutableStateOf<Int?>(ChargeBoost.currentMa()) }
    var temp by remember { mutableStateOf<Int?>(ChargeBoost.tempC()) }
    var status by remember { mutableStateOf(ChargeBoost.status()) }
    var confirmBoostOn by remember { mutableStateOf(false) }
    var pendingTarget by remember { mutableStateOf(-1) }

    // 2 秒刷一次读数：这几个节点都是普通 sysfs 读，代价可以忽略
    LaunchedEffect(Unit) {
        while (true) {
            cur = withContext(Dispatchers.IO) { ChargeBoost.currentMa() }
            temp = withContext(Dispatchers.IO) { ChargeBoost.tempC() }
            status = withContext(Dispatchers.IO) { ChargeBoost.status() }
            delay(2000)
        }
    }

    SectionTitle("开关")
        LiquidCard(Modifier.fillMaxWidth()) {
            HxSwitchRow(
                title = "快充加速",
                summary = when {
                    !supported -> "这台设备的充电 IC 没有可写节点，功能不可用"
                    on -> "已开启 · 目标 $ma mA"
                    else -> "已关闭 · 驱动默认 ${ChargeBoost.DEFAULT_MA} mA"
                },
                checked = on && supported,
                onCheckedChange = { v ->
                    if (supported) {
                        if (v) {
                            if (on) {
                                // already on
                            } else {
                                confirmBoostOn = true
                            }
                        } else {
                            on = false
                            ChargeBoost.set(a, false, ma)
                        }
                    }
                }
            )
        }

        if (on && supported) {
            SectionTitle("目标电流")
            LiquidCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(600, 800, 1000, 1200).forEach { v ->
                        // ★ 2026-12-18 恢复官方控件：原手写选项块改为 MxChoice（官方 Button 封装）。
                        MxChoice(
                            text = "$v",
                            selected = ma == v,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (v != ma) {
                                    if (v > 600) {
                                        pendingTarget = v
                                    } else {
                                        ma = v
                                        ChargeBoost.set(a, true, v)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        SectionTitle("实时读数")
        LiquidCard(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "充电电流",
                summary = cur?.let { "$it mA" } ?: "不可读"
            )
            HxDivider()
            BasicComponent(
                title = "电池温度",
                summary = temp?.let { "$it °C" } ?: "不可读"
            )
            HxDivider()
            BasicComponent(title = "充电状态", summary = status)
        }

        if (confirmBoostOn) {
            HardConfirmDialog(
                title = "开启快充加速？",
                message = "快充加速会提高充电目标电流，可能导致机身与电池发热、损耗加快或充电硬件异常，相关风险需由你自行承担。",
                confirmLabel = "确认开启",
                onCancel = { confirmBoostOn = false },
                onConfirm = {
                    confirmBoostOn = false
                    on = true
                    ChargeBoost.set(a, true, ma)
                }
            )
        }
        val pt = pendingTarget
        if (pt >= 0) {
            HardConfirmDialog(
                title = "将目标电流调到 ${pt} mA？",
                message = "提高目标电流会增加充电发热与电池损耗风险，可能导致充电硬件异常，相关风险需由你自行承担。",
                confirmLabel = "确认调整",
                onCancel = { pendingTarget = -1 },
                onConfirm = {
                    pendingTarget = -1
                    ma = pt
                    ChargeBoost.set(a, true, pt)
                }
            )
        }
}

// =====================================================================
//  公共小部件（间隔选择 / 震动）
// =====================================================================

/**
 * 提醒间隔选择器 —— 一排等宽的小圆角格子。
 *
 * 和护眼页的「浓度预设」同一套视觉范式。手表上拇指能点准的就是这种大格子；
 * 下拉框 / 输入框在这个 307dp 宽的屏上根本点不准。
 */
@Composable
private fun MinutePicker(options: List<Int>, current: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { v ->
            // ★ 2026-12-18 恢复官方控件：原手写圆角选项格改为 MxChoice（官方 Button 封装）。
            MxChoice(
                text = "$v",
                selected = v == current,
                modifier = Modifier.weight(1f),
                onClick = { onPick(v) }
            )
        }
    }
}

/** 一次震动（倒计时结束的触觉反馈）。 */
private fun buzz(c: android.content.Context, pattern: LongArray) {
    try {
        val v = c.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
        @Suppress("DEPRECATION")
        v?.vibrate(pattern, -1)
    } catch (_: Throwable) {
    }
}

// =====================================================================
//  天气
// =====================================================================

/** 时间戳 → HH:mm。 */
private fun hhmm(t: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(t))

/**
 * 天气页。
 *
 * 数据源：ipapi.co（按出口 IP 判城市，不用定位权限） + open-meteo.com（免费无 key）。
 * 缓存 30 分钟，进页面时只有过期才自动刷新，点「刷新天气」强制更新。
 */
@Composable
fun WeatherScreen(a: MainActivity) {
    var w by remember { mutableStateOf(Weather.cached(a)) }
    var busy by remember { mutableStateOf(false) }

    fun refresh(force: Boolean) {
        if (busy) return
        if (!force && Weather.isFresh(w)) return
        busy = true
        Weather.refresh(a) { r ->
            // 回调在 Weather 自己的线程上，状态必须回主线程写
            a.runOnUiThread {
                busy = false
                if (r != null) w = r
            }
        }
    }

    LaunchedEffect(Unit) { refresh(false) }

    val cur = w
    val desc = Weather.desc(cur?.code ?: -1)

    PageShell {
        SectionTitle("当前")
        LiquidCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = cur?.city ?: "定位中…",
                        style = TextStyle(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        text = if (busy) "⟳" else desc.second,
                        style = TextStyle(
                            fontSize = 18.sp,
                            color = MiuixTheme.colorScheme.primary
                        )
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText(
                        text = cur?.let { "${it.temp}" } ?: "--",
                        style = TextStyle(
                            fontSize = 34.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    )
                    BasicText(
                        text = "°C",
                        modifier = Modifier.padding(bottom = 6.dp),
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        text = desc.first,
                        modifier = Modifier.padding(bottom = 6.dp),
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                }
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = "高 %d°　低 %d°".format(cur?.hi ?: 0, cur?.lo ?: 0),
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "日出 ${cur?.sunrise?.ifEmpty { "--" } ?: "--"}　" +
                            "日落 ${cur?.sunset?.ifEmpty { "--" } ?: "--"}",
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
            }
        }

        SectionTitle("刷新")
        // ★ 2026-11-27：单条跳转 → 官方 ArrowPreference
        HxRow(
            title = if (busy) "正在更新…" else "刷新天气",
            summary = cur?.let { "更新于 " + hhmm(it.at) } ?: "还没取到数据，点一下重试",
            onClick = { refresh(true) }
        )
    }
}

// =====================================================================
//  手电筒（屏幕照明）
// =====================================================================

/**
 * 手电筒 —— 用屏幕当灯。
 *
 * 这台表没有闪光灯 LED（dumpsys 里没有任何 flash 设备），手表上的「手电筒」
 * 一律是**把屏幕推到最亮铺纯白**。所以这里做三件事：
 *   ① 窗口亮度临时改成 1.0，退出时还原（不写系统设置，不改全局亮度）
 *   ② FLAG_KEEP_SCREEN_ON，照明期间不熄屏
 *   ③ 整屏纯白，点任意处退出
 *
 * ★ 顶栏在这个页面被隐藏（见 AppRoot 的 showHeader）：
 *   留一条深色标题栏就不叫手电筒了。
 */
@Composable
fun TorchScreen(a: MainActivity, onExit: () -> Unit) {
    DisposableEffect(Unit) {
        val win = a.window
        val old = win.attributes.screenBrightness
        try {
            val at = win.attributes
            at.screenBrightness = 1f
            win.attributes = at
            win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Throwable) {
        }
        onDispose {
            try {
                val at = win.attributes
                at.screenBrightness = old
                win.attributes = at
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } catch (_: Throwable) {
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .clickable { onExit() },
        contentAlignment = Alignment.BottomCenter
    ) {
        BasicText(
            text = "点击任意处关闭",
            modifier = Modifier.padding(bottom = 20.dp),
            style = TextStyle(fontSize = 11.sp, color = Color(0xFF9AA0A6))
        )
    }
}

// =====================================================================
//  秒表 / 倒计时
// =====================================================================

/** 毫秒 → mm:ss 或 mm:ss.d。 */
private fun fmtTimer(ms: Long, tenths: Boolean): String {
    val t = ms.coerceAtLeast(0L)
    val m = t / 60_000L
    val s = (t % 60_000L) / 1_000L
    return if (tenths) "%02d:%02d.%d".format(m, s, (t % 1_000L) / 100L)
    else "%02d:%02d".format(m, s)
}

/**
 * 计时页：倒计时 + 秒表，一个页面两种模式。
 *
 * ★ 为什么不做成只在前台有效：这个页面本身就是全屏用着它（煮蛋、泡面、办公久坐），
 *   离开页面计时就停才是反人类。页面离开后这里会停 —— 需要后台计时就等下一版
 *   接前台 Service（复用同一条前台服务通道）。
 */
@Composable
fun TimerScreen(a: MainActivity) {
    var countdown by remember { mutableStateOf(true) }
    var preset by remember { mutableStateOf(5) }
    var remain by remember { mutableStateOf(5 * 60_000L) }
    var elapsed by remember { mutableStateOf(0L) }
    var running by remember { mutableStateOf(false) }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val t0 = SystemClock.elapsedRealtime()
        val baseRemain = remain
        val baseElapsed = elapsed
        while (true) {
            val d = SystemClock.elapsedRealtime() - t0
            if (countdown) {
                val leftMs = baseRemain - d
                remain = if (leftMs > 0L) leftMs else 0L
                if (leftMs <= 0L) {
                    running = false
                    buzz(a, longArrayOf(0, 400, 200, 400, 200, 600))
                    break
                }
            } else {
                elapsed = baseElapsed + d
            }
            delay(100L)
        }
    }

    fun reset() {
        running = false
        if (countdown) remain = preset * 60_000L else elapsed = 0L
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 模式切换：两枚等宽胶囊
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(true to "倒计时", false to "秒表").forEach { (isCd, name) ->
                // ★ 2026-12-18 恢复官方控件：原手写两枚胶囊改为 MxChoice（官方 Button 封装）。
                MxChoice(
                    text = name,
                    selected = countdown == isCd,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (countdown != isCd) {
                            countdown = isCd
                            running = false
                            if (isCd) remain = preset * 60_000L else elapsed = 0L
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        BasicText(
            text = fmtTimer(if (countdown) remain else elapsed, !countdown),
            style = TextStyle(
                fontSize = 40.sp,
                fontWeight = FontWeight.Light,
                color = MiuixTheme.colorScheme.onSurface
            )
        )

        Spacer(Modifier.height(14.dp))
        if (countdown) {
            MinutePicker(listOf(1, 3, 5, 10, 15), preset) { v ->
                preset = v
                running = false
                remain = v * 60_000L
            }
        } else {
            BasicText(
                text = "点开始计时，精度 0.1 秒",
                style = TextStyle(
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MxButton(text = if (running) "暂停" else if (countdown) "开始" else "计时", onClick = { running = !running })
            MxButton(text = "重置", onClick = { reset() })
        }
    }
}

// =====================================================================
//  灵动岛 —— 改系统自带的 SmartIsland（不是另加悬浮窗）
// =====================================================================

@Composable
private fun IslandSlider(
    label: String,
    unit: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    onCommit: () -> Unit
) {
    LiquidCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                BasicText(
                    label,
                    style = TextStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                )
                BasicText(
                    "$value $unit",
                    style = TextStyle(fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
                )
            }
            Spacer(Modifier.height(10.dp))
            Slider(
                value = value.toFloat(),
                onValueChange = { onChange(it.toInt()) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = 0,
                onValueChangeFinished = onCommit
            )
        }
    }
}

@Composable
fun IslandScreen(a: MainActivity) {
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
    var excluded by remember { mutableStateOf(IslandSettings.excluded(a)) }
    var showExcludeList by remember { mutableStateOf(false) }
    val launchableApps = remember { IslandSettings.launchableApps(a) }

    fun saveBool(prefKey: String, propKey: String, v: Boolean) {
        p.edit().putBoolean(prefKey, v).apply()
        Root.setProp(propKey, if (v) 1 else 0)
    }

    fun persist() {
        p.edit().putBoolean("island_on", on).apply()
        Root.setProp(IslandCfg.P_ON, if (on) 1 else 0)
    }

    fun fire(n: Int) {
        repeat(n) { i ->
            val it = Intent(TestNotiReceiver.ACTION)
                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                .putExtra("t", "灵动岛通知 ${i + 1}")
                .putExtra("c", "第 ${i + 1} 条 · 灵动岛")
            a.sendBroadcast(it)
        }
    }

    fun clear() {
        a.sendBroadcast(
            Intent(TestNotiReceiver.ACTION_CLEAR)
                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
        )
    }

    // ★ 2026-12-19 灵动岛整体重写：苹果形态胶囊 + 半透明实时模糊 + 有消息才弹出
    //   + 相机调用亮黄点。旧版的外观 / 尺寸 / 背景自定义全部暂时隐藏，
    //   只保留总开关和验证入口 —— 那些旧参数新 UI 已经不读了，留着只会误导。
    PageShell {
        SectionTitle("基础")
        LiquidCard(Modifier.fillMaxWidth()) {
            HxSwitchRow(
                title = "有通知 / 相机时弹出",
                summary = "没消息时完全不显示；相机调用时右侧显示黄色小点",
                checked = on,
                onCheckedChange = { v -> on = v; persist() }
            )
        }
        SectionTitle("行为")
        LiquidCard(Modifier.fillMaxWidth()) {
            HxSwitchRow(
                title = "打开普通通知后自动消失",
                summary = "普通通知点开后自动解除灵动岛状态；媒体 / 常驻 / 进度类保留",
                checked = autoDismiss,
                onCheckedChange = { v ->
                    autoDismiss = v
                    p.edit().putBoolean("island_auto_dismiss", v).apply()
                    Root.setProp("persist.mimupro.island_auto_dismiss", if (v) 1 else 0)
                }
            )
            HxSwitchRow(
                title = "对应应用内不显示它的灵动岛",
                summary = "正在使用某个应用时，不重复显示它自己的通知、媒体或外部卡片（默认开启）",
                checked = hideFg,
                onCheckedChange = { v ->
                    hideFg = v
                    saveBool("island_hide_fg", IslandCfg.P_HIDE_FG, v)
                }
            )
            HxSwitchRow(
                title = "侧滑删除通知",
                summary = "在岛上左右滑走通知（只从岛上移除，通知栏不动）· 默认关闭",
                checked = swipeDel,
                onCheckedChange = { v ->
                    swipeDel = v
                    saveBool("island_swipe_delete", "persist.mimupro.island_swipe_delete", v)
                }
            )
        }
        SectionTitle("灵动岛外观")
        LiquidCard(Modifier.fillMaxWidth()) {
            HxSwitchRow(
                title = "灵动岛浅色",
                summary = "独立开关：浅色玻璃背景 + 深色文字；关闭时保持深色灵动岛",
                checked = light,
                onCheckedChange = { v ->
                    light = v
                    saveBool("island_light", IslandCfg.P_LIGHT, v)
                }
            )
        }
        SectionTitle("应用排除")
        HxRow(
            title = "排除应用",
            summary = "已排除 ${excluded.size} 个应用 · 被勾选排除的应用永不显示灵动岛（通知 / 媒体 / 外部卡片）",
            onClick = { showExcludeList = !showExcludeList }
        )
        if (showExcludeList) {
            LiquidCard(Modifier.fillMaxWidth()) {
                if (launchableApps.isEmpty()) {
                    BasicText(
                        "未找到可排除的已安装应用",
                        modifier = Modifier.padding(16.dp),
                        style = TextStyle(fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    )
                } else {
                    launchableApps.forEachIndexed { i, (pkg, label) ->
                        if (i > 0) HxDivider()
                        HxSwitchRow(
                            title = label,
                            summary = pkg,
                            checked = excluded.contains(pkg),
                            onCheckedChange = { v ->
                                val next = if (v) excluded + pkg else excluded - pkg
                                excluded = next
                                IslandSettings.setExcluded(a, next)
                            }
                        )
                    }
                }
            }
        }
        SectionTitle("验证")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MxButton(text = "发送 3 条通知", onClick = { fire(3) })
            MxButton(text = "清除通知", onClick = { clear() })
        }
    }
}

// ★ 2026-12-04 需求：诊断工具整块移除。
//   里面有报告导出、环境说明、通知测试、灵动岛测试 —— 属于排障用的内部面板，
//   留在「关于」页只会把使用者最想看的版本/致谢挤到屏幕外。
//   真需要看注入状态时用 Vector 日志（persist.mimupro.engine / entry），比这里准。
//   对应路由 R_DIAG 与 Catalog 条目也已一并清掉。

@Composable
fun MarketScreen(a: MainActivity, onOpen: (String) -> Unit) {
    var source by remember { mutableStateOf(Market.source(a)) }
    val urlState = rememberTextFieldState(Market.remoteUrl(a))
    var items by remember { mutableStateOf(Market.load(a)) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var activeId by remember { mutableStateOf("") }
    var pct by remember { mutableStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 暂停中离开市场页：自动恢复，避免市场下载线程被一直卡住
    DisposableEffect(Unit) {
        onDispose { Market.resumeDownload() }
    }

    fun persist(s: Int) {
        source = s
        Market.setSource(a, s, urlState.text.toString().trim())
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

    // ★ 2026-11-28 修复（反馈「后台传了 APK 市场里看不到」）：
    //   原来进页面只读「缓存 → 内置清单」，必须手动点刷新才会去拉 GitHub。
    //   结果就是后台改了清单，使用者打开市场还是那几条内置的，以为没接入。
    //   现在进页面自动拉一次；拉不到也没关系，仍显示缓存/内置，不会白屏。
    var shownAll by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!busy) refresh()
    }

    fun browser(item: MarketItem) {
        // ★ 优先系统浏览器；一个都没有时 Links 会自动退回内置 WebView
        com.mimu.ui.pro.core.Links.open(a, item.url)
    }

    fun download(it: MarketItem) {
        activeId = it.id
        pct = 0
        paused = false
        msg = "下载中…"
        Market.download(
            a, it,
            onProgress = { p -> pct = p },
            onDone = { file, err ->
                activeId = ""
                paused = false
                if (file == null) {
                    msg = err ?: "下载失败"
                } else {
                    msg = "下载完成，安装中…"
                    Market.install(a, file) { ok, m ->
                        msg = if (ok) "已安装：${it.name}" else m
                    }
                }
            }
        )
    }

    fun togglePause() {
        paused = Market.togglePause()
        msg = if (paused) "已暂停下载，点右侧「继续」恢复" else "继续下载…"
    }

    fun start(item: MarketItem) {
        if (item.type != "apk") {
            browser(item)
            return
        }
        if (item.url.isBlank()) {
            msg = "这一条没有下载地址"
            return
        }
        if (Lanzou.looksLikeLanzou(item.url)) {
            activeId = item.id
            msg = "正在解析蓝奏云直链…"
            scope.launch(Dispatchers.IO) {
                val r = Lanzou.resolve(item.url)
                withContext(Dispatchers.Main) {
                    if (!r.ok) {
                        activeId = ""
                        msg = "蓝奏云解析失败：${r.msg}（可改用浏览器打开）"
                    } else {
                        download(item.copy(url = r.direct))
                    }
                }
            }
        } else {
            download(item)
        }
    }

    top.yukonga.miuix.kmp.basic.PullToRefresh(
        isRefreshing = busy,
        onRefresh = { refresh() },
        // 官方组件默认带英文提示（Pull to refresh / Release…），这里只留指示器
        refreshTexts = listOf("", "", "")
    ) {
        PageShell {
        Spacer(Modifier.height(8.dp))
        MxButton(
            text = "提交到市场",
            modifier = Modifier.fillMaxWidth(),
            onClick = { onOpen(MARKET_SUBMIT_ROUTE) }
        )
        LiquidCard(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "我的投稿",
                summary = "查看审核状态与拒绝原因",
                onClick = { onOpen(MARKET_MINE_ROUTE) }
            )
        }
        // ★ 2026-11-29 按需求重做数据源：
        //   不再是「三个开关 + 常驻输入框」，而是一行入口 → 点开弹窗选择；
        //   只有选了「自定义」才显示地址输入与保存/刷新。默认状态下页面干净得多。
        SectionTitle("数据源")
        var dlg by remember { mutableStateOf(false) }
        val sourceName = when (source) {
            Market.SRC_CUSTOM -> "自定义地址"
            else -> "官方源 · Cloudflare"
        }
        LiquidCard(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "数据源",
                summary = sourceName,
                onClick = { dlg = true }
            )
        }

        if (dlg) {
            // ★ 2026-12-18 恢复官方控件：原来自绘 compose.ui.window.Dialog 弹窗，
            //   按 design/Hx.kt 的纪律表回归 miuix 官方 OverlayDialog
            //   （标题栏、圆角、遮罩与进出场动画统一由库管理）。
            OverlayDialog(
                show = true,
                title = "数据源",
                onDismissRequest = { dlg = false }
            ) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                    // ★ 2026-12-18：市场改由 Cloudflare Worker + KV 承载，GitHub 镜像项随源仓一并移除
                    BasicComponent(
                        title = "官方源 · Cloudflare",
                        summary = "Cloudflare + KV 托管 · 清单、安装包与投稿一体",
                        endActions = { if (source == Market.SRC_GITHUB) BasicText("当前") },
                        onClick = { persist(Market.SRC_GITHUB); dlg = false }
                    )
                    HxDivider(startIndent = 0.dp)
                    BasicComponent(
                        title = "自定义地址",
                        summary = "自建清单或任意静态 JSON",
                        endActions = { if (source == Market.SRC_CUSTOM) BasicText("当前") },
                        onClick = { persist(Market.SRC_CUSTOM); dlg = false }
                    )
                    HxDivider(startIndent = 0.dp)
                    BasicComponent(
                        title = "取消",
                        summary = "",
                        onClick = { dlg = false }
                    )
                }
            }
        }

        if (source == Market.SRC_CUSTOM) {
            LiquidCard(Modifier.fillMaxWidth()) {
                TextField(
                    state = urlState,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    label = "https://example.com/market.json"
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MxButton(text = "保存地址", onClick = {
                    persist(Market.SRC_CUSTOM)
                    msg = "地址已保存"
                }, modifier = Modifier.weight(1f))
                MxButton(text = if (busy) "刷新中…" else "刷新清单", onClick = { refresh() }, modifier = Modifier.weight(1f))
            }
        } else {
            MxButton(text = if (busy) "刷新中…" else "刷新清单", onClick = { refresh() }, modifier = Modifier.fillMaxWidth())
        }
        if (msg.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            InfoCard(msg)
        }

        SectionTitle("条目（${items.size}）")
        if (items.isEmpty()) {
            InfoCard("仓库不可用或清单为空，点「刷新清单」重试。")
        }
        // ★ 2026-11-29 性能：这段不是 LazyColumn，全量渲染在条目多时会明显卡顿。
        //   先渲染前 40 条，剩下的点「显示更多」再加 —— 视觉上没有损失，首屏快很多。
        items.take(if (shownAll) Int.MAX_VALUE else 40).forEach { item ->
            LiquidCard(Modifier.fillMaxWidth()) {
                BasicComponent(
                    title = item.name,
                    summary = listOfNotNull(
                        if (activeId == item.id) "${if (paused) "已暂停" else "下载中"} $pct%" else null,
                        item.summary.takeIf { it.isNotBlank() },
                        item.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                        item.sizeText.takeIf { it.isNotBlank() },
                        item.category.takeIf { it.isNotBlank() }
                    ).joinToString(" · "),
                    endActions = {
                        when {
                            // 2026-12-20 统一：这里原来是手写 Box+圆形底色的「暂停/继续」，现在回到官方 MxChoice 按钮
                            activeId == item.id -> MxChoice(
                                text = if (paused) "继续" else "暂停",
                                selected = paused,
                                onClick = { togglePause() }
                            )
                            else -> BasicText(
                                if (item.type == "apk") "安装" else "打开",
                                style = TextStyle(fontSize = 12.sp, color = MiuixTheme.colorScheme.primary)
                            )
                        }
                    },
                    onClick = { if (activeId.isBlank()) start(item) }
                )
            }
        }

        // ★ 2026-11-29：「清空缓存」「重载内置」两个按钮去掉 ——
        //   缓存本来就会自动过期，内置清单是兜底而不是一个需要手动"重载"的东西，
        //   摆在这里只会让人误以为不动它们就会出问题。

    }
        Spacer(Modifier.height(100.dp))
    }
}
