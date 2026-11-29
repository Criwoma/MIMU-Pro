package com.mimu.ui.pro.ui

import androidx.compose.foundation.layout.Arrangement
import com.mimu.ui.pro.ui.design.HxSwitch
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
import androidx.compose.ui.text.style.TextAlign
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
import com.mimu.ui.pro.core.TestNotiReceiver
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// —— 手表本机功能（天气 / 手电筒 / 秒表）——
import android.os.SystemClock
import android.os.Vibrator
import android.view.WindowManager
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.mimu.ui.pro.core.Weather
import com.mimu.ui.pro.core.Credits
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.A11yCfg
import com.mimu.ui.pro.core.market.Market
import com.mimu.ui.pro.core.market.MarketItem
import com.mimu.ui.pro.core.market.Lanzou
import android.net.Uri
import com.mimu.ui.pro.ui.watch.LocalWatch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TextField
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
    // ★ 2026-11-28 UI 收口：与 AppRoot 的 SectionTitleMx 统一，都用官方 SmallTitle，
    //   不再手拼字号与颜色（19 处调用点同步受益）。
    SmallTitle(
        text = text,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
internal fun InfoCard(text: String) {
    Card(Modifier.fillMaxWidth()) {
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

@Composable
fun WebViewScreen(a: MainActivity) {
    var info by remember { mutableStateOf("--") }

    LaunchedEffect(Unit) {
        info = withContext(Dispatchers.IO) {
            val pkg = Root.execAndWait(
                "dumpsys webviewupdate | grep -m1 'Current WebView package'"
            ).trim().ifEmpty { "未知" }
            val ver = Root.execAndWait(
                "dumpsys package com.google.android.webview | grep -m1 versionName"
            ).trim()
            pkg + "\n" + ver
        }
    }

    PageShell {
        SectionTitle("当前实现")
        InfoCard(info)

        SectionTitle("操作")
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "锁定为系统默认",
                summary = "把 WebView 实现切回系统自带版本",
                onClick = {
                    Root.exec(
                        "cmd webviewupdate set-webview-implementation com.google.android.webview",
                        onDone = { out -> a.toast(out.ifBlank { "已执行" }) }
                    )
                }
            )
            HxDivider()
            BasicComponent(
                title = "查看已安装实现",
                summary = "列出可切换的 WebView 包",
                onClick = {
                    Root.exec(
                        "cmd webviewupdate get-allowed-packages",
                        onDone = { out -> a.toast(out.take(120).ifBlank { "无输出" }) }
                    )
                }
            )
        }

        Spacer(Modifier.height(12.dp))
        InfoCard("切换 WebView 实现可能让正在运行的应用重启，属正常现象。")
    }
}

// =====================================================================
//  系统伪装
// =====================================================================

@Composable
fun SpoofScreen(a: MainActivity) {
    var model by remember { mutableStateOf("--") }
    var display by remember { mutableStateOf("--") }
    var fota by remember { mutableStateOf("--") }

    fun reload() {
        Thread {
            val m = Root.prop("ro.product.model", "?")
            val d = Root.prop("ro.build.display.id", "?")
            val f = Root.prop("ro.fota.version", "?")
            a.runOnUiThread { model = m; display = d; fota = f }
        }.start()
    }
    LaunchedEffect(Unit) { reload() }

    PageShell {
        SectionTitle("当前机型")
        InfoCard("型号　$model\n显示 ID　$display\n固件版本　$fota")

        SectionTitle("伪装")
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "伪装为 MIMU 3.2",
                summary = "改型号与显示 ID，重启后仍需重新设置",
                onClick = {
                    Root.exec(
                        "resetprop ro.product.model 'M60t'\n" +
                                "resetprop ro.build.display.id 'MIMU 3.2'\n" +
                                "resetprop ro.fota.version 'MIMU 3.2'",
                        onDone = { a.toast("已伪装，部分位置需重启生效") }
                    )
                    reload()
                }
            )
            HxDivider()
            HxDivider()
            BasicComponent(
                title = "还原真实值",
                summary = "把三项属性改回原始值",
                onClick = {
                    Root.exec(
                        "resetprop ro.product.model '$model'\n" +
                                "resetprop ro.build.display.id '$display'\n" +
                                "resetprop ro.fota.version '$fota'",
                        onDone = { a.toast("已还原") }
                    )
                    reload()
                }
            )
        }

        Spacer(Modifier.height(12.dp))
        InfoCard("resetprop 是临时覆盖，重启后回到原始值；如需持久，需要写 resetprop -n 或开机脚本。")
    }
}

// =====================================================================
//  root 控制台
// =====================================================================

@Composable
fun ConsoleScreen(a: MainActivity) {
    val state = rememberTextFieldState("getprop ro.product.model")
    var out by remember { mutableStateOf("") }

    PageShell {
        SectionTitle("命令")
        Card(Modifier.fillMaxWidth()) {
            TextField(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                label = "输入 shell 命令"
            )
        }

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val cmd = state.text.toString().trim()
                if (cmd.isEmpty()) return@Button
                out = "执行中…"
                Root.exec(cmd, onDone = { r ->
                    out = r.trim().ifEmpty { "（无输出）" }
                })
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
        ) {
            BasicText("执行", style = TextStyle(fontSize = 15.sp))
        }

        SectionTitle("输出")
        InfoCard(out)
    }
}

// =====================================================================
//  加载动画设置
// =====================================================================

@Composable
fun LoadAnimScreen(a: MainActivity) {
    var on by remember { mutableStateOf(a.prefs().getBoolean("anim_on", true)) }
    var ms by remember {
        mutableStateOf(a.prefs().getInt("anim_ms", MotionSpec.LOADER_CAP_MS.toInt()))
    }

    /**
     * 只写偏好。原生层（LaunchAnimHook）已经不再读 SystemProperties ——
     * 它只负责冷启动第一帧之前的窗口背景，动画与时长全部由 ui/LaunchGate 读 prefs 决定。
     */
    fun persist() {
        a.prefs().edit()
            .putBoolean("anim_on", on)
            .putInt("anim_ms", ms)
            .apply()
    }

    PageShell {
        SectionTitle("开关")
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "显示加载态",
                summary = "三环一次填满（不是无限转圈）；关掉就完全不出这层",
                checked = on,
                onCheckedChange = { v -> on = v; persist() }
            )
        }

        SectionTitle("上限")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicText(
                        "最长等待",
                        style = TextStyle(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    )
                    BasicText(
                        "${ms} ms",
                        style = TextStyle(fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Slider(
                    value = ms.toFloat(),
                    onValueChange = { ms = it.toInt() },
                    valueRange = MotionSpec.LOADER_MIN_MS.toFloat()..MotionSpec.LOADER_MAX_MS.toFloat(),
                    steps = 0,
                    onValueChangeFinished = { persist() }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        InfoCard(
            "这里改的是**上限**，不是固定停留时间：\n" +
                    "· 首页要读的东西在后台预热，读完就放行；\n" +
                    "· 最少停 ${MotionSpec.LOADER_MIN_MS}ms —— 低于这个数只会看到「闪一下」；\n" +
                    "· 到上限无条件放行，加载态永远不会变成「更加起不来」。\n\n" +
                    "三套界面共用这一层（以前只有 MIMUX 有，手表版直接白屏）。"
        )
    }
}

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
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "护眼模式",
                summary = if (on) "已开启 · 浓度 $alpha%" else "未开启",
                checked = on,
                onCheckedChange = { v -> apply(v, alpha) }
            )
        }

        SectionTitle("浓度")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                val presets = listOf(8, 12, 16, 20, 26, 32)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { v ->
                        val sel = alpha == v
                        Box(
                            Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (sel) MiuixTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MiuixTheme.colorScheme.surfaceVariant
                                )
                                .clickable { apply(on, v) },
                            contentAlignment = Alignment.Center
                        ) {
                            BasicText(
                                text = "$v%",
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    color = if (sel) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                BasicText(
                    text = "数字越大，琥珀色越浓。夜间建议 12%~20%。",
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
            }
        }

        SectionTitle("预览")
        Card(Modifier.fillMaxWidth()) {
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

        SectionTitle("说明")
        InfoCard(
            "AOSP 8.1 的夜间模式要经 ColorDisplayManager 调 HAL 改屏幕色彩矩阵，" +
                    "厂商砍掉这层后，settings 里写 1 也能读回 1，但屏幕不会有任何变化。\n\n" +
                    "所以这里改为叠一层全屏琥珀色悬浮窗：不依赖 HAL、颜色浓度可调，" +
                    "切到任何应用都生效。代价是要常驻一个前台服务。"
        )
    }
}

// =====================================================================
//  投屏（协议待定，先出界面）
// =====================================================================

@Composable
fun CastScreen(a: MainActivity) {
    var st by remember { mutableStateOf<WifiDisplay.State?>(null) }
    var probed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            st = WifiDisplay.read(a)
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
        // ★ 2026-11-27：单条跳转 → 官方 SuperArrow（经 HxRow 封装）
        HxRow(
            title = statusTitle,
            summary = statusSummary,
            onClick = { openSystemCast() }
        )

        SectionTitle("已发现设备")
        Card(Modifier.fillMaxWidth()) {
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
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        text = "列表来自系统 WFD 扫描结果",
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.7f)
                        )
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { openSystemCast() }) {
                        BasicText("打开系统投屏页")
                    }
                }
            } else {
                list.forEachIndexed { i, d ->
                    if (i > 0) HxDivider()
                    BasicComponent(
                        title = d.name,
                        summary = if (d.available) "可用 · ${d.address}" else "不可用 · ${d.address}",
                        onClick = { openSystemCast() }
                    )
                }
            }
        }

        SectionTitle("说明")
        InfoCard(
            "Miracast 的传输链路由系统 WFD 服务承担，发起连接的 connectWifiDisplay() " +
                    "需要 CONFIGURE_WIFI_DISPLAY 权限（system|signature），" +
                    "这是签名级权限，root 也拿不到。\n\n" +
                    "所以这里只读系统扫到的设备与连接状态，真正连由系统投屏页完成 —— " +
                    "市面上的第三方投屏 App 走的也都是这条路。"
        )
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
    // ★ v3.4：两组并成一组 —— 面板现在是一组两列，不再分第一组 / 第二组。
    //   旧版的第二组数据会在 Sidebar.apps() 里合并进来，不会丢。
    var chosen by remember { mutableStateOf(Sidebar.apps(a)) }
    val all = remember { Sidebar.launchableApps(a) }
    // 授权是异步的（root appops），用协程延后再读一次状态
    val scope = rememberCoroutineScope()

    fun refreshPerms() {
        scope.launch {
            delay(600)
            allowed = Sidebar.canDraw(a)
        }
    }

    fun toggleApp(pkg: String) {
        // 保持传入顺序：先移除再加，等于「点一下就挪到末尾」；
        // 加满 MAX_APPS 后不再继续追加（面板只有两列 × 6 行）
        val had = chosen.contains(pkg)
        val next = chosen.filter { it != pkg }.let {
            if (had) it else it + pkg
        }.take(Sidebar.MAX_APPS)
        chosen = next
        Sidebar.setApps(a, next)
    }

    PageShell {
        // ★ 2026-11-22 最终版（使用者拍板）：灵动岛**对所有机型开放**，没有机型限制；
        //   M53 只是使用者自己曾经的伪装选择，与灵动岛的可用性无关。
        //   之前两次写错（"半成品需要伪装""仅 M53 开放"）都是我的臆测，全部作废。
        InfoCard("灵动通知是 MIMU 的独立实现（root 轮询，不依赖机型）。")
        SectionTitle("开关")
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "侧边栏",
                summary = if (on) "已开启 · 在屏幕右缘向左滑打开应用" else "未开启",
                checked = on,
                onCheckedChange = { v ->
                    on = v
                    Sidebar.set(a, v)
                    refreshPerms()
                }
            )
        }

        // ★ 2026-11-28 需求：**去掉应用内"申请悬浮窗权限"的提示**。
        //   凡是能 root 解决的一律用 root：开启侧边栏时 Sidebar.set() 里已经
        //   `appops set ... SYSTEM_ALERT_WINDOW allow` 静默授予了，
        //   再让使用者点一次"授予权限"纯属多余（而且看着像 App 没做完）。
        //   真失败时服务自己不会起来，使用者关掉再开一次即可，不需要额外的引导页。

        SectionTitle("面板应用（两列 · 最多 ${Sidebar.MAX_APPS} · 已选 ${chosen.size}）")
        Card(Modifier.fillMaxWidth()) {
            if (chosen.isEmpty()) {
                BasicComponent(
                    title = "面板还是空的",
                    summary = "在下面勾选要放进面板的应用"
                )
            } else {
                chosen.forEachIndexed { idx, pkg ->
                    if (idx > 0) HxDivider()
                    BasicComponent(
                        title = Sidebar.label(a, pkg),
                        summary = "第 ${idx + 1} 位 · 点一下移除",
                        onClick = { toggleApp(pkg) }
                    )
                }
            }
        }

        SectionTitle("全部应用（点一下加入 / 再点移除）")
        Card(Modifier.fillMaxWidth()) {
            all.forEachIndexed { idx, info ->
                if (idx > 0) HxDivider()
                val inPanel = chosen.contains(info.packageName)
                BasicComponent(
                    title = Sidebar.label(a, info.packageName),
                    summary = if (inPanel) "在面板里，点一下移除" else "点一下加入面板",
                    onClick = { toggleApp(info.packageName) }
                )
            }
        }

        SectionTitle("说明")
        InfoCard(
            "开启后，屏幕右缘会出现一条细把手。\n\n" +
                    "· 在右缘的**白色把手**上向左滑 → 应用面板从右侧滑出\n" +
                    "· 面板是**一组两列**，一屏看全，不用翻页\n" +
                    "· 点面板里的应用直接打开它；右滑或点「✕」收回面板\n\n" +
                    "热区会占用右缘约 14dp 的触摸，关闭侧边栏即恢复。"
        )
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
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "快充加速",
                summary = when {
                    !supported -> "这台设备的充电 IC 没有可写节点，功能不可用"
                    on -> "已开启 · 目标 $ma mA"
                    else -> "已关闭 · 驱动默认 ${ChargeBoost.DEFAULT_MA} mA"
                },
                checked = on && supported,
                onCheckedChange = { v ->
                    if (supported) {
                        on = v
                        ChargeBoost.set(a, v, ma)
                    }
                }
            )
        }

        if (on && supported) {
            SectionTitle("目标电流")
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(600, 800, 1000, 1200).forEach { v ->
                        val sel = ma == v
                        Box(
                            Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (sel) MiuixTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MiuixTheme.colorScheme.surfaceVariant
                                )
                                .clickable {
                                    ma = v
                                    ChargeBoost.set(a, true, v)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            BasicText(
                                text = "$v",
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    color = if (sel) MiuixTheme.colorScheme.primary
                                    else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            )
                        }
                    }
                }
            }
        }

        SectionTitle("实时读数")
        Card(Modifier.fillMaxWidth()) {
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

        // 实际电流明显低于目标时，多半是供电端（电脑 USB 口）供不上，提示换充电头
        if (on && supported) {
            val c0 = cur
            if (c0 != null && c0 < ma * 0.6) {
                InfoCard(
                    "当前只吃到 $c0 mA（目标 $ma mA）：供电端供不上。" +
                            "电脑 USB 口一般只有 0.5A，换成 5V/1A 以上的充电头才能到 2 W 左右。"
                )
            }
        }

        SectionTitle("说明")
        InfoCard(
            "这颗充电 IC 的默认电流是 400 mA（驱动日志 sprdchg_get_chg_cur 里能看到），" +
                    "电池温度正常时它并不升档 —— 所以默认充得慢不是线的问题，是软件没放开。\n\n" +
                    "· 加速原理：直接写 /sys/class/power_supply/battery/force_chg_cur（单位 mA）\n" +
                    "· 上限 1200 mA：IC 会按输入能力自行钳制，写太大也不会真的超额\n" +
                    "· 接电脑 USB 口时只有 150–200 mA（供电端限制），要 2 W 请用 5V/1A 以上充电头\n" +
                    "· 拔插电源 / 重启后驱动会复位成 400 mA，MIMU Pro 会在开机时自动重新应用\n" +
                    "· 充电时温度超过 45°C 建议调回 600 或关闭（IC 自己也会降档，别硬顶）"
        )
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
            val sel = v == current
            Box(
                Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        if (sel) MiuixTheme.colorScheme.primary.copy(alpha = 0.15f)
                        else MiuixTheme.colorScheme.surfaceVariant
                    )
                    .clickable { onPick(v) },
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = "$v",
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = if (sel) MiuixTheme.colorScheme.primary
                        else MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
            }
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
        Card(Modifier.fillMaxWidth()) {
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
        // ★ 2026-11-27：单条跳转 → 官方 SuperArrow
        HxRow(
            title = if (busy) "正在更新…" else "刷新天气",
            summary = cur?.let { "更新于 " + hhmm(it.at) } ?: "还没取到数据，点一下重试",
            onClick = { refresh(true) }
        )

        SectionTitle("说明")
        InfoCard(
            "城市按出口 IP 判断（ipapi.co），所以走 Wi-Fi 和走流量可能不是同一个城市；" +
                    "精度到市级，对「今天要不要带伞」够用，也不用申请定位权限。\n\n" +
                    "温度来自 open-meteo.com，免费、不需要 API key，数据缓存 30 分钟。"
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
                val sel = countdown == isCd
                Box(
                    Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (sel) MiuixTheme.colorScheme.primary.copy(alpha = 0.15f)
                            else MiuixTheme.colorScheme.surfaceVariant
                        )
                        .clickable {
                            if (countdown != isCd) {
                                countdown = isCd
                                running = false
                                if (isCd) remain = preset * 60_000L else elapsed = 0L
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = name,
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = if (sel) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                }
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
            Button(onClick = { running = !running }) {
                BasicText(if (running) "暂停" else if (countdown) "开始" else "计时")
            }
            Button(onClick = { reset() }) {
                BasicText("重置")
            }
        }
    }
}

// =====================================================================
//  灵动通知 —— 改系统自带的 SmartIsland（不是另加悬浮窗）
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
    Card(Modifier.fillMaxWidth()) {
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
    var max by remember { mutableStateOf(p.getInt("island_max", IslandCfg.DEF_MAX)) }
    var item by remember { mutableStateOf(p.getInt("island_item", IslandCfg.DEF_ITEM)) }
    var peek by remember { mutableStateOf(p.getInt("island_peek", IslandCfg.DEF_PEEK)) }
    var margin by remember { mutableStateOf(p.getInt("island_margin", IslandCfg.DEF_MARGIN)) }
    var text by remember { mutableStateOf(p.getInt("island_text", IslandCfg.DEF_TEXT)) }
    var timeout by remember { mutableStateOf(p.getInt("island_timeout", IslandCfg.DEF_TIMEOUT)) }
    var ignoreSys by remember { mutableStateOf(p.getBoolean("island_ignore_sys", true)) }
    var media by remember { mutableStateOf(p.getBoolean("island_media", true)) }
    var actions by remember { mutableStateOf(p.getBoolean("island_actions", true)) }
    var progress by remember { mutableStateOf(p.getBoolean("island_progress", true)) }
    // ★ 2026-11-28 新增：宽度 / 透明度 / 自定义背景
    var width by remember { mutableStateOf(p.getInt("island_width", IslandCfg.DEF_WIDTH)) }
    var alphaPct by remember { mutableStateOf(p.getInt("island_alpha", IslandCfg.DEF_ALPHA)) }
    var bgOn by remember { mutableStateOf(p.getBoolean("island_bg_on", false)) }
    var bgMode by remember { mutableStateOf(p.getInt("island_bg_mode", IslandCfg.DEF_BG_MODE)) }
    // ★ 2026-11-29 新增：应用在前台时不显示它的通知（默认关闭）
    var hideFg by remember { mutableStateOf(p.getBoolean("island_hide_fg", false)) }
    // ★ 2026-11-29：无操作自动隐藏（秒），0 = 不隐藏
    var autoHide by remember { mutableStateOf(p.getInt("island_auto_hide", IslandCfg.DEF_AUTO_HIDE)) }
    var bgMsg by remember { mutableStateOf("") }
    val pickBg = rememberIslandBgPicker(a) { ok, msg ->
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
            .putInt("island_max", max)
            .putInt("island_item", item)
            .putInt("island_peek", peek)
            .putInt("island_margin", margin)
            .putInt("island_text", text)
            .putInt("island_timeout", timeout)
            .putBoolean("island_ignore_sys", ignoreSys)
            .putBoolean("island_media", media)
            .putBoolean("island_actions", actions)
            .putBoolean("island_progress", progress)
            .putInt("island_width", width)
            .putInt("island_alpha", alphaPct)
            .putBoolean("island_bg_on", bgOn)
            .putInt("island_bg_mode", bgMode)
            .putBoolean("island_hide_fg", hideFg)
            .putInt("island_auto_hide", autoHide)
            .apply()
        // SystemUI 侧每次心跳重读这些属性 —— 松手即生效，不用重启
        Root.setProp(IslandCfg.P_ON, if (on) 1 else 0)
        Root.setProp(IslandCfg.P_MAX, max)
        Root.setProp(IslandCfg.P_ITEM, item)
        Root.setProp(IslandCfg.P_PEEK, peek)
        Root.setProp(IslandCfg.P_MARGIN, margin)
        Root.setProp(IslandCfg.P_TEXT, text)
        Root.setProp(IslandCfg.P_TIMEOUT, timeout)
        Root.setProp(IslandCfg.P_IGNORE_SYS, if (ignoreSys) 1 else 0)
        Root.setProp(IslandCfg.P_MEDIA, if (media) 1 else 0)
        Root.setProp(IslandCfg.P_ACTIONS, if (actions) 1 else 0)
        Root.setProp(IslandCfg.P_PROGRESS, if (progress) 1 else 0)
        Root.setProp(IslandCfg.P_WIDTH, width)
        Root.setProp(IslandCfg.P_ALPHA, alphaPct)
        Root.setProp(IslandCfg.P_BG_ON, if (bgOn) 1 else 0)
        Root.setProp(IslandCfg.P_BG_MODE, bgMode)
        Root.setProp(IslandCfg.P_HIDE_FG, if (hideFg) 1 else 0)
        Root.setProp(IslandCfg.P_AUTO_HIDE, autoHide)
    }

    fun fire(n: Int) {
        repeat(n) { i ->
            val it = Intent(TestNotiReceiver.ACTION)
                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                .putExtra("t", "灵动通知测试 ${i + 1}")
                .putExtra("c", "第 ${i + 1} 条 · 堆叠验证")
            a.sendBroadcast(it)
        }
    }

    fun clear() {
        a.sendBroadcast(
            Intent(TestNotiReceiver.ACTION_CLEAR)
                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
        )
    }

    // 接收者是 SystemUI 进程里动态注册的，必须用隐式广播；不能 setPackage 到本 App
    fun restoreHidden() {
        a.sendBroadcast(Intent("com.mimu.ui.pro.ISLAND_RESET"))
    }

    PageShell {
        SectionTitle("基础（最低标准）")
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "有通知就直接显示",
                summary = "忽略包名 / 重要度 / 渠道 / 系统开关等全部触发条件",
                checked = on,
                onCheckedChange = { v -> on = v; persist() }
            )
        }

        SectionTitle("尺寸与外观")
        // ★ 2026-11-28 需求：灵动通知要能调长宽、更透明、并且支持自定义背景。
        IslandSlider(
            "卡片宽度", "dp", width, 0..IslandCfg.MAX_WIDTH,
            { width = it }, { persist() }
        )
        InfoCard("宽度 0 = 自动（左右各留边）；往下滑到 0 之后就是最宽。")
        IslandSlider(
            "整体透明度", "%", alphaPct,
            IslandCfg.MIN_ALPHA..IslandCfg.MAX_ALPHA,
            { alphaPct = it }, { persist() }
        )
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "自定义背景",
                summary = if (bgOn) "已启用 · 图片来自你选的那张" else "关闭时是纯色卡片",
                checked = bgOn,
                onCheckedChange = { v ->
                    bgOn = v
                    if (!v) IslandBg.clear(a) { _, m -> bgMsg = m }
                    persist()
                }
            )
            if (bgOn) {
                HxDivider()
                // 三选一：不透明 / 半透明 / 纯背景
                listOf(
                    IslandCfg.DEF_BG_MODE to "半透明（推荐）· 背景图 + 暗色蒙版",
                    0 to "不透明 · 背景图完全盖住，字最清楚",
                    2 to "纯背景 · 只用背景图，不加蒙版"
                ).forEach { (mode, label) ->
                    HxDivider()
                    BasicComponent(
                        title = label,
                        summary = null,
                        endActions = {
                            top.yukonga.miuix.kmp.basic.Switch(
                                checked = bgMode == mode,
                                onCheckedChange = { v -> if (v) { bgMode = mode; persist() } }
                            )
                        },
                        onClick = { bgMode = mode; persist() }
                    )
                }
                HxDivider()
                BasicComponent(
                    title = "选择背景图片",
                    summary = bgMsg.ifBlank { "从相册选一张，选完立即生效" },
                    onClick = { pickBg() }
                )
            }
        }

        SectionTitle("媒体接入")
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "音乐大卡片",
                summary = "封面 · 歌名 · 歌手 · 进度 · 播放暂停 · 上一首 / 下一首",
                checked = media,
                onCheckedChange = { v -> media = v; persist() }
            )
            HxDivider()
            HxSwitch(
                title = "播放进度条",
                summary = "显示当前播放位置 / 总时长",
                checked = progress,
                onCheckedChange = { v -> progress = v; persist() }
            )
        }
        InfoCard(
            "网易云手表版(com.netease.cloudmusic.watch) 的常驻通知已实测接入：\n" +
                    "MediaStyle + MediaSession Token + transport 类别。\n" +
                    "歌名 / 歌手要音乐真正播放起来才有；播放键发的控制指令会直接\n" +
                    "送到它的 MediaSession，跟 App 自己的状态实时同步。"
        )

        SectionTitle("通知行为")
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "通知自带快捷操作",
                summary = "卡片上直接放通知的按钮，点一下就执行",
                checked = actions,
                onCheckedChange = { v -> actions = v; persist() }
            )
            HxDivider()
            // ★ 2026-11-29：新的显示策略 —— 正在用的应用不占岛
            HxSwitch(
                title = "应用在前台时不显示",
                summary = "比如正在用网易云音乐，它的通知就不浮出来；退出后才出现",
                checked = hideFg,
                onCheckedChange = { v -> hideFg = v; persist() }
            )
            HxDivider()
            HxSwitch(
                title = "忽略系统常驻提示",
                summary = "USB 调试 / 开发者选项 / LSPosed 状态不进灵动通知",
                checked = ignoreSys,
                onCheckedChange = { v -> ignoreSys = v; persist() }
            )
        }
        IslandSlider(
            "无操作自动隐藏", "秒", autoHide, 0..IslandCfg.MAX_AUTO_HIDE,
            { autoHide = it }, { persist() }
        )
        IslandSlider(
            "普通通知停留", "秒", timeout,
            IslandCfg.MIN_TIMEOUT..IslandCfg.MAX_TIMEOUT,
            { timeout = it }, { persist() }
        )
        InfoCard(
            "分类规则：\n" +
                    "· 音乐 / 前台服务 / 来电 / 导航 → 常驻，不受停留时长限制；\n" +
                    "· 普通通知 → 显示 N 秒后自动从灵动通知消失；\n" +
                    "· USB 调试这类系统常驻提示 → 直接忽略；\n" +
                    "· 通知栏清空后自动收起，把系统原来的胶囊还原。"
        )

        SectionTitle("交互")
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "侧滑关闭卡片，不关通知",
                summary = "向左或向右滑任意一张卡片，只把它从灵动通知移除，通知栏原封不动",
                onClick = { }
            )
            HxDivider()
            BasicComponent(
                title = "点一下打开通知对应的应用",
                summary = "展开后向下滑选择，点卡片直接打开对应通知",
                onClick = { }
            )
        }
        InfoCard(
            "堆叠态：侧滑（左/右）= 只关这张卡片；点一下 = 展开全部；长按 = 直接打开通知。\n" +
                    "展开态：向下滑浏览，点卡片打开通知，侧滑或点右侧 × 只关这张卡片，\n" +
                    "点顶部「▴ 收起」回到堆叠。任何操作都不会清除通知栏里的通知；\n" +
                    "想让被滑走的卡片重新出现，用下面的「恢复被滑走的通知」。"
        )

        SectionTitle("堆叠与尺寸")
        IslandSlider(
            "最多堆叠", "条", max,
            IslandCfg.MIN_MAX..IslandCfg.MAX_MAX,
            { max = it }, { persist() }
        )
        IslandSlider(
            "卡片高度（原小卡 2 倍）", "dp", item,
            IslandCfg.MIN_ITEM..IslandCfg.MAX_ITEM,
            { item = it }, { persist() }
        )
        IslandSlider(
            "堆叠露边", "dp", peek,
            IslandCfg.MIN_PEEK..IslandCfg.MAX_PEEK,
            { peek = it }, { persist() }
        )
        IslandSlider(
            "左右留白", "dp", margin,
            IslandCfg.MIN_MARGIN..IslandCfg.MAX_MARGIN,
            { margin = it }, { persist() }
        )
        IslandSlider(
            "标题字号", "sp", text,
            IslandCfg.MIN_TEXT..IslandCfg.MAX_TEXT,
            { text = it }, { persist() }
        )
        InfoCard(
            "真正的堆叠：卡片层层压在一起，下面几张只露出一条边，越底层越窄越暗；\n" +
                    "顶层右上角显示「共 N 条 ▾」，点一下就展开成完整列表。"
        )

        SectionTitle("验证")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { fire(3) }) { BasicText("连发 3 条") }
            Button(onClick = { clear() }) { BasicText("清掉测试通知") }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { restoreHidden() }) { BasicText("恢复被滑走的通知") }
        }

        Spacer(Modifier.height(12.dp))
        InfoCard(
            "改的是系统自带的灵动通知窗口本身，不是新加的悬浮窗。\n" +
                    "滑块松手约 1 秒生效，不用重启手表；LSPosed 作用域里需勾上\n" +
                    "「系统界面 / com.android.systemui」。"
        )

        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "恢复默认",
                summary = "3 条 / 92dp / 14dp / 6dp / 15sp / 5 秒",
                onClick = {
                    max = IslandCfg.DEF_MAX
                    item = IslandCfg.DEF_ITEM
                    peek = IslandCfg.DEF_PEEK
                    margin = IslandCfg.DEF_MARGIN
                    text = IslandCfg.DEF_TEXT
                    timeout = IslandCfg.DEF_TIMEOUT
                    ignoreSys = IslandCfg.DEF_IGNORE_SYS == 1
                    media = IslandCfg.DEF_MEDIA == 1
                    actions = IslandCfg.DEF_ACTIONS == 1
                    progress = IslandCfg.DEF_PROGRESS == 1
                    persist()
                }
            )
        }
    }
}

// =====================================================================
//  无障碍守护
// =====================================================================

/**
 * A11yScreen —— 无障碍被系统自动关掉的诊断与守护。
 *
 * 页面分三块：
 *   ① 开关：守护总开关 + 轮询间隔（写 persist.mimupro.a11y_*，system_server 实时读）
 *   ② 状态：当前服务列表 / 总开关 / 已记住的快照（直接读 Settings 与 /data/system 落盘）
 *   ③ 限制点：A11yHook 每次拦截时写下的完整调用栈 —— 这就是「它是谁、在哪关的」
 */
@Composable
fun A11yScreen(a: MainActivity) {
    val p = a.prefs()
    var on by remember { mutableStateOf(p.getBoolean("a11y_guard", true)) }
    var interval by remember { mutableStateOf(p.getInt("a11y_interval", A11yCfg.DEF_INTERVAL)) }

    var services by remember { mutableStateOf("读取中…") }
    var flag by remember { mutableStateOf("…") }
    var snap by remember { mutableStateOf("…") }
    var trace by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        // ★ 一次 su 拿全部：原来这四行是四个 Root.execAndWait，
        //   进这一页就要 fork 4 个 su 进程（每次几百毫秒 + 一轮 SELinux 上下文切换），
        //   这块表只有 4 核 1.3GHz，页面会明显「顿一下」。合并成一条 sh，用标记分隔，
        //   本地按标记切分 —— 和 readEnvSnapshot 的做法一致。
        val raw = Root.execAndWait(
            "echo @@S=" + "\$(settings get secure ${A11yCfg.K_SERVICES} 2>/dev/null);" +
                    "echo @@F=" + "\$(settings get secure ${A11yCfg.K_ENABLED} 2>/dev/null);" +
                    "echo @@N=" + "\$(cat ${A11yCfg.F_SNAPSHOT} 2>/dev/null);" +
                    "echo @@T;" +
                    "cat ${A11yCfg.F_TRACE} 2>/dev/null"
        )
        fun field(key: String): String {
            // 取 @@KEY 到下一个 @@ 之前的内容（多行安全）
            val start = raw.indexOf("@@$key")
            if (start < 0) return ""
            val from = raw.indexOf('\n', start).let { if (it < 0) raw.length else it + 1 }
            val next = raw.indexOf("@@", from)
            val end = if (next < 0) raw.length else next
            return raw.substring(from, end).trim()
        }
        services = field("S").ifEmpty { "(空)" }
        flag = field("F").ifEmpty { "?" }
        snap = field("N").ifEmpty { "(还没有快照)" }
        trace = field("T")
    }

    LaunchedEffect(Unit) { refresh() }

    fun persist() {
        p.edit()
            .putBoolean("a11y_guard", on)
            .putInt("a11y_interval", interval)
            .apply()
        // system_server 侧每轮心跳重读，改完即生效，不需要重启
        Root.setProp(A11yCfg.P_ON, if (on) 1 else 0)
        Root.setProp(A11yCfg.P_INTERVAL, interval)
    }

    val scope = rememberCoroutineScope()

    fun restoreNow() {
        if (snap.startsWith("(") || snap.isBlank()) {
            msg = "没有快照可恢复：先在系统设置里把一个无障碍服务打开一次，让它被记住。"
            return
        }
        msg = "正在写回…"
        Root.exec(
            "settings put secure ${A11yCfg.K_SERVICES} " + "'" + snap.trim() + "'" +
                    " && settings put secure ${A11yCfg.K_ENABLED} 1",
            dedupKey = "a11y:restore"
        ) { out ->
            msg = if (out.isBlank()) "已写回" else out.take(200)
            scope.launch { refresh() }
        }
    }

    fun clearTrace() {
        Root.exec("rm -f ${A11yCfg.F_TRACE}", dedupKey = "a11y:clear") {
            msg = "抓取记录已清除"
            scope.launch { refresh() }
        }
    }

    PageShell {
        SectionTitle("开关")
        Card(Modifier.fillMaxWidth()) {
            HxSwitch(
                title = "无障碍守护",
                summary = "系统一关就立刻拦下来并写回，退出应用也不会掉",
                checked = on,
                onCheckedChange = { v -> on = v; persist() }
            )
            HxDivider()
            BasicComponent(
                title = "校验间隔",
                summary = "${interval} ms · 拦截是同步的，这个只是兜底检查",
                endActions = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            interval = (interval - 500).coerceAtLeast(A11yCfg.MIN_INTERVAL)
                            persist()
                        }) { BasicText("-0.5s") }
                        Button(onClick = {
                            interval = (interval + 500).coerceAtMost(A11yCfg.MAX_INTERVAL)
                            persist()
                        }) { BasicText("+0.5s") }
                    }
                },
                onClick = { }
            )
        }
        InfoCard(
            "守护分两层，任何一层命中都算拦住了：\n" +
                    "· 同步拦截：改写 Settings.Secure 的那一瞬间就吞掉这次写入（0 延迟）；\n" +
                    "· 定时兜底：每 ${interval}ms 比对一次已记住的服务列表，被清空就写回。\n" +
                    "你自己在系统设置里关无障碍时会被识别为「用户操作」，不会跟你抢。"
        )

        SectionTitle("当前状态")
        InfoCard(
            "无障碍总开关　${if (flag == "1") "已开启" else "已关闭（$flag）"}\n" +
                    "已启用服务　$services\n" +
                    "已记住快照　${if (snap.length > 60) snap.take(60) + "…" else snap}"
        )

        SectionTitle("抓到的限制点")
        if (trace.isBlank()) {
            InfoCard(
                "还没有拦截记录。\n" +
                        "把无障碍打开、退出本应用等十几秒，回来点下面「刷新状态」，\n" +
                        "这里会显示是谁在哪一行把无障碍关掉的完整调用栈。"
            )
        } else {
            Card(Modifier.fillMaxWidth()) {
                BasicText(
                    text = trace,
                    modifier = Modifier.padding(12.dp),
                    style = TextStyle(
                        fontSize = 10.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
            }
        }

        SectionTitle("操作")
        // 保活探针：MIMU Pro 自带一个空壳无障碍服务，用来在本机闭环验证「关掉→写回」。
        // 只订阅窗口状态、不读界面内容，开关都在系统设置的「无障碍」里也能看到。
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                Root.exec(
                    "settings put secure ${A11yCfg.K_SERVICES} " +
                            "'${a.packageName}/${a.packageName}.core.KeepAliveA11yService'; " +
                            "settings put secure ${A11yCfg.K_ENABLED} 1",
                    dedupKey = "a11y:probe_on"
                ) {
                    msg = "已开启保活服务（若系统未绑定，去「设置→无障碍」手动打开一次）"
                    scope.launch { refresh() }
                }
            }, modifier = Modifier.weight(1f)) { BasicText("开启保活服务") }
            Button(onClick = {
                Root.exec(
                    "settings put secure ${A11yCfg.K_SERVICES} ''; " +
                            "settings put secure ${A11yCfg.K_ENABLED} 0",
                    dedupKey = "a11y:probe_off"
                ) {
                    msg = "已关闭保活服务"
                    scope.launch { refresh() }
                }
            }, modifier = Modifier.weight(1f)) { BasicText("关闭服务") }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { restoreNow() }) { BasicText("立即恢复") }
            Button(onClick = { scope.launch { refresh(); msg = "已刷新" } }) { BasicText("刷新状态") }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { clearTrace() }) { BasicText("清除记录") }
        }
        if (msg.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = msg,
                style = TextStyle(
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.primary
                )
            )
        }

        SectionTitle("说明")
        InfoCard(
            "这个 ROM 不在「开发者选项」里做手脚，而是由 system_server 的\n" +
                    "AccessibilityManagerService 在服务断开 / 被后台清理 / 白名单校验失败时，\n" +
                    "通过 AccessibilitySecurityPolicy 改写两个值：\n" +
                    "· enabled_accessibility_services（服务列表）\n" +
                    "· accessibility_enabled（总开关）\n" +
                    "所以守护点就设在这两个写入处 —— 不依赖 ROM 的定制类名，\n" +
                    "换系统版本也不会失效。\n\n" +
                    "★ 需要把 system_server（android）加进 LSPosed 作用域并重启一次，\n" +
                    "   首次安装后在模块管理器里确认 scope 含 android。"
        )
    }
}

// =====================================================================
//  诊断与测试（原来散在 /d/temp 里的脚本与临时验证，全部收进这里）
// =====================================================================

/**
 * DiagScreen —— 一站式自检。
 *
 * 这个页面替代了开发期散落在项目外的那些东西：
 *   · `logcat | grep MIMUPro`        → 注入自检
 *   · `dumpsys accessibility`        → 无障碍状态
 *   · `cat /data/system/mimu_a11y_*` → 谁关了无障碍
 *   · 临时广播发测试通知              → 通知 / 灵动通知测试
 *   · 手工 adb 拉状态                 → 一键报告
 *
 * 采集全部走 Root.exec（后台线程 + 单队列 + 去重），不会卡 UI。
 */
@Composable
fun DiagScreen(a: MainActivity) {
    PageShell { DiagContent(a) }
}

/**
 * DiagContent —— 诊断工具**本体**，不带外层骨架（PageShell）。
 *
 * ★ 2026-11-20 需求：「关于」和「诊断」合成一页，诊断不能再单独成一页。
 *   把内容和骨架拆开，它就能原样嵌进「关于与诊断」的折叠分类里；
 *   需要独立页面时，上面的 DiagScreen 包一层 PageShell 即可。
 */
@Composable
fun DiagContent(a: MainActivity) {
    var report by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    val scope = rememberCoroutineScope()

    fun collect() {
    msg = "正在采集…"
    // 用 ; 串成一行：su -c 只接一个字符串，多行虽然也能跑，但单行最不容易被引号搞坏
    val cmd = listOf(
        "echo '=== root ==='" + ";" + "id",
        "echo '=== 模块路径 ==='" + ";" + "pm path com.mimu.ui.pro",
        "echo '=== 框架 ==='" + ";" + "ls -d /data/adb/lspd /data/adb/modules/zygisksu /data/adb/modules/zygisk_vector 2>/dev/null",
        "echo '=== 注入日志 ==='" + ";" +
                "logcat -d -t 8000 2>/dev/null | grep -aE 'MIMUPro|Failed to instantiate class com.mimu' | tail -30",
        "echo '=== 无障碍服务 ==='" + ";" + "settings get secure enabled_accessibility_services",
        "echo '=== 无障碍总开关 ==='" + ";" + "settings get secure accessibility_enabled",
        "echo '=== 守护属性 ==='" + ";" + "getprop persist.mimupro.a11y_guard; getprop persist.mimupro.a11y_interval",
        "echo '=== 已记住快照 ==='" + ";" + "cat ${A11yCfg.F_SNAPSHOT} 2>/dev/null",
        "echo '=== 被谁关掉（抓栈）==='" + ";" + "cat ${A11yCfg.F_TRACE} 2>/dev/null",
        "echo '=== 灵动通知配置 ==='" + ";" +
                "getprop persist.mimupro.island_on; getprop persist.mimupro.island_item",
        "echo '=== 性能档 ==='" + ";" + "getprop persist.mimupro.perf_mode"
    ).joinToString(";")

    Root.exec(cmd, dedupKey = "diag:collect") { out ->
        report = out.ifBlank { "(没有输出：确认 root 可用)" }
        msg = ""
    }
    }

    fun export() {
    if (report.isBlank()) {
        msg = "先点一次「采集」，有内容才能导出"
        return
    }
    msg = "正在导出…"
    val path = "/sdcard/mimu_diag.txt"
    // 用 heredoc 避免把内容里的引号/换行搞坏
    val cmd = "cat > $path <<'MIMUEOF'\n" + report + "\nMIMUEOF"
    Root.exec(cmd, dedupKey = "diag:export") {
        msg = "已导出到 $path"
    }
    }

    fun testNoti(n: Int) {
    repeat(n) { i ->
        a.sendBroadcast(
            Intent(TestNotiReceiver.ACTION)
                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                .putExtra("t", "诊断测试 ${i + 1}")
                .putExtra("c", "第 ${i + 1} 条 · 堆叠检查")
        )
    }
    msg = "已发 $n 条测试通知"
    }

    fun clearNoti() {
    a.sendBroadcast(
        Intent(TestNotiReceiver.ACTION_CLEAR)
            .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
    )
    msg = "已清除测试通知"
    }

    SectionTitle("采集")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { collect() }) { BasicText("采集状态") }
        Button(onClick = { export() }) { BasicText("导出报告") }
    }
    if (msg.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        BasicText(
            text = msg,
            style = TextStyle(fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
        )
    }
    InfoCard(
        "「采集状态」一次抓完：root、模块路径、框架、注入日志、\n" +
                "无障碍服务与总开关、守护属性、快照、被关掉的调用栈、\n" +
                "灵动通知与性能档的当前值。\n" +
                "「导出报告」写到 /sdcard/mimu_diag.txt，方便直接发给别人看。"
    )

    SectionTitle("注入自检")
    InfoCard(
        "看下面报告里的「注入日志」，正常应该出现：\n" +
                "· MIMUPro: engine=libxposed-101, entry=libxposed-entry[...]  → 101 生效\n" +
                "· MIMUPro: engine=xposed-bridge-100 …                          → 回落到兼容层\n" +
                "· Failed to instantiate class com.mimu.ui.pro.hook...           → 入口又坏了\n" +
                "没有第一行也没有第三行，说明当前进程根本没被注入 —— 先查作用域。"
    )

    SectionTitle("通知 / 灵动通知测试")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { testNoti(3) }) { BasicText("连发 3 条") }
        Button(onClick = { testNoti(6) }) { BasicText("连发 6 条") }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { clearNoti() }) { BasicText("清除测试通知") }
        Button(onClick = { a.sendBroadcast(Intent("com.mimu.ui.pro.ISLAND_RESET")) }) {
            BasicText("恢复灵动通知")
        }
    }

    SectionTitle("报告")
    if (report.isBlank()) {
        InfoCard("还没有采集。点上面「采集状态」。")
    } else {
        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = report,
                modifier = Modifier.padding(12.dp),
                style = TextStyle(
                    fontSize = 10.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }
    }

    SectionTitle("说明")
    InfoCard(
        "开发期的构建脚本、作用域同步、状态抓取已经全部收进项目：\n" +
                "· tools/build.sh　　构建 + 签名\n" +
                "· tools/deploy.sh　 安装 + 同步 Vector 作用域 + 重启目标进程\n" +
                "· tools/diag.sh　　 命令行版的一键诊断（和本页采的是同一批数据）\n" +
                "项目根目录与 /d/temp 里的临时截图、构建日志、JVM 崩溃日志已经清掉。"
    )
}

// =====================================================================
//  市场
// =====================================================================

/**
 * MarketScreen —— 市场（MIMUX 版，功能最全：能配数据源）。
 *
 * 三件事：
 *   ① 数据源：GitHub 官方 / 镜像加速 / 自定义 JSON
 *   ② 条目：点 apk 类型 → 下载 + root 静默安装；link 类型 → 浏览器
 *   ③ 蓝奏云：分享页链接会在下载前现场解析成直链（直链有时效，不能提前存）
 */
@Composable
fun MarketScreen(a: MainActivity) {
    var source by remember { mutableStateOf(Market.source(a)) }
    val urlState = rememberTextFieldState(Market.remoteUrl(a))
    var items by remember { mutableStateOf(Market.load(a)) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var activeId by remember { mutableStateOf("") }
    var pct by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    fun persist(s: Int) {
        source = s
        Market.setSource(a, s, urlState.text.toString().trim())
    }

    fun refresh() {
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
        msg = "下载中…"
        Market.download(
            a, it,
            onProgress = { p -> pct = p },
            onDone = { file, err ->
                activeId = ""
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

    PageShell {
        // ★ 2026-11-29 按需求重做数据源：
        //   不再是「三个开关 + 常驻输入框」，而是一行入口 → 点开弹窗选择；
        //   只有选了「自定义」才显示地址输入与保存/刷新。默认状态下页面干净得多。
        SectionTitle("数据源")
        var dlg by remember { mutableStateOf(false) }
        val sourceName = when (source) {
            Market.SRC_MIRROR -> "GitHub 镜像加速"
            Market.SRC_CUSTOM -> "自定义地址"
            else -> "GitHub 官方源"
        }
        Card(Modifier.fillMaxWidth()) {
            BasicComponent(
                title = "数据源",
                summary = sourceName,
                onClick = { dlg = true }
            )
        }

        if (dlg) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { dlg = false }) {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(
                        title = "GitHub 官方源",
                        summary = "直连，境外或代理正常时最快",
                        endActions = { if (source == Market.SRC_GITHUB) BasicText("当前") },
                        onClick = { persist(Market.SRC_GITHUB); dlg = false }
                    )
                    HxDivider()
                    BasicComponent(
                        title = "GitHub 镜像加速",
                        summary = "经 ghfast.top 中转 · 国内更稳",
                        endActions = { if (source == Market.SRC_MIRROR) BasicText("当前") },
                        onClick = { persist(Market.SRC_MIRROR); dlg = false }
                    )
                    HxDivider()
                    BasicComponent(
                        title = "自定义地址",
                        summary = "自建清单或任意静态 JSON",
                        endActions = { if (source == Market.SRC_CUSTOM) BasicText("当前") },
                        onClick = { persist(Market.SRC_CUSTOM); dlg = false }
                    )
                    HxDivider()
                    BasicComponent(
                        title = "取消",
                        summary = "",
                        onClick = { dlg = false }
                    )
                }
            }
        }

        if (source == Market.SRC_CUSTOM) {
            Card(Modifier.fillMaxWidth()) {
                TextField(
                    state = urlState,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    label = "https://example.com/market.json"
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    persist(Market.SRC_CUSTOM)
                    msg = "地址已保存"
                }, modifier = Modifier.weight(1f)) { BasicText("保存地址") }
                Button(onClick = { refresh() }, modifier = Modifier.weight(1f)) {
                    BasicText(if (busy) "刷新中…" else "刷新清单")
                }
            }
        } else {
            Button(onClick = { refresh() }, modifier = Modifier.fillMaxWidth()) {
                BasicText(if (busy) "刷新中…" else "刷新清单")
            }
        }
        if (msg.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            InfoCard(msg)
        }
        InfoCard(
            "清单格式：{ \"items\": [ { \"id\", \"name\", \"summary\", \"version\", \"url\" } ] }\n\n" +
                    "· 数据源三选一：GitHub 官方 / GitHub 镜像加速 / 自定义地址。\n" +
                    "· 镜像用法：在 GitHub 链接前加前缀，例如 ghfast.top/。\n" +
                    "· 地址也可以填**一个列出了 .apk 的目录页**（GitHub Release 页等），\n" +
                    "  App 会自动扫出条目（代价是没有简介，只有文件名）。\n" +
                    "· apk 类型走 root 静默安装；link 类型用浏览器打开。\n" +
                    "· 蓝奏云不适合当数据源：只存文件、给不了应用信息，且分享页有反爬，\n" +
                    "  解析失败时会退回「用浏览器打开」作为人工下载入口。"
        )

        SectionTitle("条目（${items.size}）")
        if (items.isEmpty()) {
            InfoCard("清单是空的。切到「GitHub 官方源」点刷新试试。")
        }
        // ★ 2026-11-29 性能：这段不是 LazyColumn，全量渲染在条目多时会明显卡顿。
        //   先渲染前 40 条，剩下的点「显示更多」再加 —— 视觉上没有损失，首屏快很多。
        items.take(if (shownAll) Int.MAX_VALUE else 40).forEach { item ->
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(
                    title = item.name,
                    summary = listOfNotNull(
                        item.summary.takeIf { it.isNotBlank() },
                        item.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                        item.sizeText.takeIf { it.isNotBlank() },
                        item.category.takeIf { it.isNotBlank() }
                    ).joinToString(" · "),
                    endActions = {
                        when {
                            activeId == item.id -> BasicText(
                                "$pct%",
                                style = TextStyle(fontSize = 12.sp, color = MiuixTheme.colorScheme.primary)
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
}
