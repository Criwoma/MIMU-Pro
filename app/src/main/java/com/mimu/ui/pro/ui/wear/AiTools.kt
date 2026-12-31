package com.mimu.ui.pro.ui.wear

import android.content.Context
import android.content.Intent
import android.media.MediaRouter
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Web
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.WifiDisplay
import com.mimu.ui.pro.ui.GlassState
import com.mimu.ui.pro.ui.design.LiquidLook
import com.mimu.ui.pro.ui.design.qyinLiquidGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AiTools —— AI 自绘版的功能页（WebView / 伪装 / 控制台 / 投屏 / 手电筒 / 计时）。
 *
 * 用 AI 版自己的组件（WCard / WRow / AiCapsule / WSliderRow），不 import 任何 Wear 组件，
 * 保证两套手表的视觉语言不串味。业务全部走 core（Root / WifiDisplay），与另外两套一致。
 *
 * ★ 2026-12-06 这一轮的重点（按需求原话「去掉表单，不是把功能去掉，而是把功能接入」）：
 *   控制台 / 投屏 / 计时这三页以前是同一个占位页 —— 只说"这个功能需要表单输入，
 *   切到 MIMUX 去用"，等于把入口留着、把功能拿走。现在三页各自变成真正的操作页：
 *     · 控制台：不让打字，改成五个预置动作，点一下执行、结果可滚动
 *     · 投屏：MediaRouter 拿路由列表 + 系统 WFD 扫描，点设备连接、点按钮断开
 *     · 计时：秒表 + 倒计时，全部按钮操作，1/3/5/10 分钟预设
 *   原则是**手表上不出现键盘**：键盘一弹就吃掉半屏，剩下的缝看不到结果。
 */

// ---------------------------------------------------------------------
//  WebView 锁定
// ---------------------------------------------------------------------
@Composable
internal fun AWebView(a: MainActivity, back: () -> Unit) {
    var info by remember { mutableStateOf("读取中…") }
    LaunchedEffect(Unit) {
        // dumpsys 走 su，不能放在组合期的主线程上
        info = withContext(Dispatchers.IO) {
            Root.execAndWait("dumpsys webviewupdate | grep -m1 'Current WebView package'")
        }.trim().ifEmpty { "未知" }
    }

    WPage("WebView", "锁定系统默认实现", back) {
        WCard {
            WRow("当前实现", Icons.Rounded.Web, WC.green, sub = info.trim())
            WDivider()
            WRow(
                "锁定为系统默认", Icons.Rounded.Web, WC.accent,
                sub = "切回系统自带版本",
                onClick = {
                    Root.exec(
                        "cmd webviewupdate set-webview-implementation com.google.android.webview",
                        onDone = { out -> a.toast(out.ifBlank { "已切回系统默认" }) }
                    )
                }
            )
            WDivider()
            WRow(
                "查看可用实现", Icons.Rounded.Web, WC.accent,
                sub = "列出可切换的包",
                onClick = {
                    Root.exec("cmd webviewupdate get-allowed-packages", onDone = { out ->
                        a.toast(out.take(100).ifBlank { "无可用实现" })
                    })
                }
            )
        }
        WHint("切换后正在用 WebView 的应用会重启，属正常现象。")
    }
}

// ---------------------------------------------------------------------
//  系统伪装
// ---------------------------------------------------------------------
@Composable
internal fun ASpoof(a: MainActivity, back: () -> Unit) {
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

    WPage("机型信息修改", "机型信息显示 · 重启后恢复原值", back) {
        WCard {
            WRow("型号", Icons.Rounded.Security, WC.accent, sub = model)
            WDivider()
            WRow("显示 ID", Icons.Rounded.Security, WC.accent, sub = display)
            WDivider()
            WRow("固件版本", Icons.Rounded.Security, WC.accent, sub = fota)
        }
        Spacer(Modifier.height(8.dp))
        AiCapsule("设为演示机型 MIMU 3.2") {
            Root.exec(
                "resetprop ro.product.model 'M60t'\n" +
                        "resetprop ro.build.display.id 'MIMU 3.2'\n" +
                        "resetprop ro.fota.version 'MIMU 3.2'",
                onDone = { a.toast("已切换为演示机型") }
            )
            reload()
        }
        Spacer(Modifier.height(6.dp))
        AiCapsule("恢复原始机型", primary = false) {
            Root.exec(
                "resetprop ro.product.model '$model'\n" +
                        "resetprop ro.build.display.id '$display'\n" +
                        "resetprop ro.fota.version '$fota'",
                onDone = { a.toast("已恢复原始信息") }
            )
            reload()
        }
    }
}

// ---------------------------------------------------------------------
//  root 控制台（预置动作，不要键盘）
// ---------------------------------------------------------------------

/**
 * 预置动作表。
 *
 * ★ 为什么是这几条：
 *   在手表上"想敲什么命令"这件事本身就不成立 —— 这块屏上没有历史、没有补全，
 *   用户真正会做的永远是「我是 root 吗 / 现在多快 / 内存还有多少 /
 *   界面卡住了重启 SystemUI / 刚才那次崩了什么」。
 *   与其给一个需要打字的空壳，不如把这五件事各做成一枚胶囊。
 *
 * ★ 为什么命令里要 echo 分隔：
 *   一次 su 只 fork 一个进程，但输出是拼在一起的；`id` / `free` 的输出里本来就有换行，
 *   靠"每段自带标题"（getprop 那种 key=value 风格）才读得清是谁的结果。
 */
private val CONSOLE_PRESETS: List<Pair<String, String>> = listOf(
    "身份信息" to "id",
    "CPU 频率" to "for f in /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq; " +
            "do echo \"\$f = \$(cat \$f) kHz\"; done",
    "内存占用" to "free -m 2>/dev/null || head -5 /proc/meminfo",
    // 只 kill 掉 SystemUI 进程，系统会自动把它拉起来 —— 这是修"状态栏/下拉面板卡住"最常用的一招
    "重启系统界面" to "killall com.android.systemui 2>/dev/null || " +
            "pkill -f com.android.systemui 2>/dev/null; echo done",
    "异常记录" to "logcat -b crash -d -t 120 2>/dev/null | tail -40"
)

@Composable
internal fun AConsole(a: MainActivity, back: () -> Unit) {
    var out by remember { mutableStateOf("（还没执行过动作。点上面任意一枚胶囊，结果会显示在这里。）") }
    var busy by remember { mutableStateOf("") }
    val sc = rememberScrollState()
    val scope = rememberCoroutineScope()

    fun run(label: String, cmd: String) {
        if (busy.isNotEmpty()) return          // 一次只跑一条：su 是单线程队列，堆着没有意义
        busy = label
        out = "▶ $label\n执行中…"
        Root.exec(cmd) { r ->
            // 输出拼上动作名：连点两次不同动作时，一眼能看出这段是谁的结果
            out = "▶ $label\n" + r.trim().ifEmpty { "（无输出）" }
            busy = ""
        }
    }

    // 新输出到来时自动滚到底 —— 控制台最有用的信息永远在最后一行（错误 / 崩溃栈尾）
    LaunchedEffect(out) { sc.animateScrollTo(sc.maxValue) }

    WPage(
        title = "命令行",
        subtitle = if (busy.isEmpty()) "预置动作 · 点一下执行" else "正在执行：$busy",
        onBack = back,
        // 输出区自己滚，页面整体不滚 —— 两个滚动方向都打开的话，手指在输出上滑会先滚整页
        scroll = false
    ) {
        CONSOLE_PRESETS.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, cmd) ->
                    AiCapsule(
                        text = label,
                        modifier = Modifier.weight(1f),
                        primary = false,
                        danger = label == "重启系统界面",
                        enabled = busy.isEmpty()
                    ) { run(label, cmd) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiCapsule("清空输出", Modifier.weight(1f), primary = false) {
                out = "（已清空）"
            }
            AiCapsule("回到顶部", Modifier.weight(1f), primary = false) {
                // 只动滚动位置，不清输出 —— 崩溃栈往往开头才是"哪一行出的错"
                scope.launch { sc.animateScrollTo(0) }
            }
        }
        Spacer(Modifier.height(8.dp))

        // 输出区：固定占剩余高度、内部滚动。卡片底色用 cardHi —— 这里是"日志"，
        // 比正文卡片浅一档，读起来不会以为是可点的列表。
        val ctx = LocalContext.current
        val liquid = remember(GlassState.version) { LiquidLook.isOn(ctx) }
        val outShape = RoundedCornerShape(16.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(outShape)
                .then(
                    if (liquid) Modifier.qyinLiquidGlass(WC.cardHi, 0.22f, outShape)
                    else Modifier.background(WC.cardHi)
                )
                .padding(10.dp)
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(sc)) {
                BasicText(
                    text = out,
                    style = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp, color = WC.text)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------
//  无线投屏
// ---------------------------------------------------------------------

/**
 * 投屏列表的一行。
 *
 * @param connect 发起连接（**会阻塞，必须在 IO 线程调用**，WFD 那条路要走 su）。
 */
private data class CastRow(
    val name: String,
    val sub: String,
    val active: Boolean,
    val connect: () -> Boolean
)

/**
 * 组装设备列表：系统 WFD 扫到的接收端 + MediaRouter 的路由，去重后按"能连的先"排。
 *
 * ★ 为什么要两个来源：
 *   MediaRouter 是官方给的"有哪些可投放目标"的入口（电视 / 车机 / 蓝牙音箱都会登记），
 *   但它在这台机器上不一定登记 Miracast 接收端；而系统 WFD 扫描拿得到真实接收端和地址，
 *   地址又是 root 直连（displaymanager.connectWifiDisplay）唯一需要的东西。
 *   两个都读，按名字去重 —— 有地址的优先，因为那条路在本机验证过。
 *
 * ★ 为什么只留 playbackType == REMOTE：
 *   MediaRouter 里还挂着本机扬声器、A2DP 耳机这类"本地播放"路由，
 *   对"投屏"这件事是噪音；REMOTE 才是"在别的设备上播放"。
 */
private fun castRows(a: MainActivity, st: WifiDisplay.State?): List<CastRow> {
    val rows = mutableListOf<CastRow>()
    val devices = st?.devices.orEmpty()

    devices.forEach { d ->
        rows += CastRow(
            name = d.name,
            sub = if (d.available) "Miracast · 直接连接" else "暂不可用 · 点一下重试",
            active = st?.activeName == d.name,
            connect = { WifiDisplay.connect(a, d.address) }
        )
    }

    val router = runCatching {
        a.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
    }.getOrNull()

    // ★ 为什么是 getRouteCount + getRouteAt 而不是 getRoutes：
    //   getRoutes() 在编译用的 SDK stub 里不是公开方法（@hide），直接调编译不过；
    //   而 getRouteCount() / getRouteAt(int) 两个是公开 API，逐个取等价于列表。
    val allRoutes = runCatching {
        val n = router?.routeCount ?: 0
        (0 until n).mapNotNull { router?.getRouteAt(it) }
    }.getOrDefault(emptyList())

    val defaultRoute = runCatching { router?.defaultRoute }.getOrNull()
    val selected = runCatching {
        router?.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO)
    }.getOrNull()

    val routes = allRoutes.filter { r ->
        r !== defaultRoute &&
                // 只留"在别的设备上播放"的路由：本机扬声器 / 耳机对"投屏"是噪音
                runCatching { r.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE }
                    .getOrDefault(false)
    }

    routes.forEach { r ->
        val name = runCatching { r.getName(a).toString() }.getOrDefault("").trim()
        if (name.isEmpty()) return@forEach
        // 已经在 WFD 列表里出现过的同一台设备，不再重复一行
        if (devices.any { it.name == name || it.name.contains(name) || name.contains(it.name) }) {
            return@forEach
        }
        rows += CastRow(
            name = name,
            sub = "MediaRouter 路由",
            active = r === selected,
            connect = {
                if (router == null) false else runCatching {
                    router.selectRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO, r)
                    true
                }.getOrDefault(false)
            }
        )
    }
    return rows
}

@Composable
internal fun ACast(a: MainActivity, back: () -> Unit) {
    var st by remember { mutableStateOf<WifiDisplay.State?>(null) }
    var rows by remember { mutableStateOf<List<CastRow>>(emptyList()) }
    var probed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    /**
     * 轮询而不是 MediaRouter.Callback。
     *
     * ★ 原因：Callback 的抽象方法在 API 24 / 26 / 27 之间增删过（onRoutePresentChanged、
     *   onRoutePresentationDisplayChanged 之类），按一个较新的签名写，在 8.1 上仍要自己兜住
     *   "父类没有这个方法"的风险；而这里列表只有几行，1.5 秒读一次几乎零成本。
     *   WifiDisplay.read 是纯反射读状态，不起进程、不碰 su，可以放心放在主线程。
     */
    LaunchedEffect(Unit) {
        while (true) {
            val s = WifiDisplay.read(a)
            st = s
            rows = castRows(a, s)
            probed = true
            delay(1500)
        }
    }

    fun openCast() {
        for (i in listOf(
            Intent("android.settings.WIFI_DISPLAY_SETTINGS"),
            Intent(android.provider.Settings.ACTION_CAST_SETTINGS)
        )) {
            try {
                a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Throwable) {
            }
        }
        a.toast("本机没有投屏设置页")
    }

    fun refreshNow() {
        val s = WifiDisplay.read(a)
        st = s
        rows = castRows(a, s)
    }

    fun connect(row: CastRow) {
        if (busy.isNotEmpty()) return
        busy = row.name
        msg = ""
        scope.launch {
            // connect 内部可能要拉 su（WFD 直连要先 pm grant），必须在 IO 上
            val ok = withContext(Dispatchers.IO) { row.connect() }
            busy = ""
            msg = if (ok) "已向「${row.name}」发起连接，几秒内看上面的状态"
            else "发起失败，已打开系统投屏页"
            if (!ok) openCast()
            refreshNow()
        }
    }

    fun disconnect() {
        busy = "断开"
        scope.launch {
            val ok = withContext(Dispatchers.IO) { WifiDisplay.disconnect(a) }
            busy = ""
            msg = if (ok) "已断开" else "断开失败，请在系统投屏页里手动断开"
            refreshNow()
        }
    }

    fun rescan() {
        scope.launch {
            withContext(Dispatchers.IO) { WifiDisplay.rescan(a) }
            msg = "已请求系统重新扫描"
            refreshNow()
        }
    }

    // delegated 属性不能 smart cast，先取一次本地值
    val s = st
    val active = s?.activeName
    val status = when {
        !probed -> "检测中…"
        active != null -> "已连接 · $active"
        s == null -> "系统未提供无线显示，只列出 MediaRouter 路由"
        s.connecting -> "正在连接…"
        else -> "未连接"
    }

    WPage("无线投屏", status, back) {
        if (rows.isEmpty()) {
            WHint(
                if (!probed) "正在读取设备列表…"
                else "没有发现接收端。先把电视 / 车机的无线显示打开，再点下面「重新扫描」。"
            )
        } else {
            WCard {
                rows.forEachIndexed { i, r ->
                    if (i > 0) WDivider()
                    WRow(
                        title = r.name,
                        icon = Icons.Rounded.Cast,
                        tint = if (r.active) WC.green else WC.accent,
                        sub = if (busy == r.name) "正在发起连接…" else r.sub,
                        value = if (r.active) "已连接" else null,
                        showChevron = true,
                        // 点一下 = 连接（已连接的那行点一下会再推开一次，无害且能修"卡在连接中"）
                        onClick = { connect(r) }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiCapsule(
                text = if (active != null) "断开投屏" else "重新扫描",
                modifier = Modifier.weight(1f),
                danger = active != null,
                primary = active != null
            ) {
                if (active != null) disconnect() else rescan()
            }
            AiCapsule("系统投屏页", Modifier.weight(1f), primary = false) { openCast() }
        }

        if (msg.isNotBlank()) WHint(msg)
        WHint("列表左边是系统 WFD 扫到的接收端（点一下用 root 直连），右边来源是 MediaRouter 路由。")
    }
}

// ---------------------------------------------------------------------
//  手电筒
// ---------------------------------------------------------------------
@Composable
internal fun ATorch(a: MainActivity, back: () -> Unit) {
    var on by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        val win = a.window
        val old = win.attributes.screenBrightness
        try {
            val at = win.attributes
            at.screenBrightness = 1f
            win.attributes = at
            win.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Throwable) {
        }
        onDispose {
            try {
                val at = win.attributes
                at.screenBrightness = old
                win.attributes = at
                win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } catch (_: Throwable) {
            }
        }
    }

    if (!on) {
        WPage("手电筒", "已关闭", back) {
            AiCapsule("重新打开") { on = true }
        }
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .clickable { on = false },
        contentAlignment = Alignment.BottomCenter
    ) {
        BasicText(
            text = "点击任意处关闭",
            modifier = Modifier.padding(bottom = 20.dp),
            style = TextStyle(fontSize = 11.sp, color = Color(0xFF9AA0A6))
        )
    }
}

// ---------------------------------------------------------------------
//  计时：秒表 + 倒计时
// ---------------------------------------------------------------------

/** 震动一下（倒计时到点用）。8.1 上有 VibrationEffect，老版本回落到旧 API。 */
private fun buzz(a: MainActivity) {
    try {
        val v = a.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(500)
        }
    } catch (_: Throwable) {
    }
}

/** 毫秒 → mm:ss（或 mm:ss.T）。统一在这里格式化，秒表和倒计时的读数才不会一个小数位一个样。 */
private fun mmss(ms: Long, tenths: Boolean): String {
    val safe = ms.coerceAtLeast(0)
    val total = safe / 1000
    val head = "${(total / 60).toString().padStart(2, '0')}:${(total % 60).toString().padStart(2, '0')}"
    return if (tenths) "$head.${(safe % 1000) / 100}" else head
}

/**
 * 秒表：开始 / 暂停 / 复位。
 *
 * ★ 为什么计时用 elapsedRealtime 而不是"每秒把变量 +1"：
 *   每秒 +1 在低端 SoC 上会随调度抖动越走越偏（一分钟能差一两秒），
 *   而 elapsedRealtime 是单调时钟 —— 不管中间被挂起多久，读出来都是真实流逝的时间。
 *   代价只是 100ms 刷一次界面，这块屏完全吃得下。
 */
@Composable
private fun AStopwatch() {
    var accrued by remember { mutableStateOf(0L) }    // 之前累计的毫秒（暂停前的部分）
    var startedAt by remember { mutableStateOf(0L) }  // 本次计时起点
    var running by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(0L) }      // 当前读数

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        while (true) {
            shown = accrued + (SystemClock.elapsedRealtime() - startedAt)
            delay(100)
        }
    }

    fun pause() {
        if (!running) return
        accrued += SystemClock.elapsedRealtime() - startedAt
        shown = accrued
        running = false
    }

    fun start() {
        if (running) return
        startedAt = SystemClock.elapsedRealtime()
        running = true
    }

    fun reset() {
        running = false
        accrued = 0
        shown = 0
    }

    WCard {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(
                text = mmss(shown, tenths = true),
                style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Light, color = WC.text)
            )
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = when {
                    running -> "计时中"
                    shown > 0 -> "已暂停"
                    else -> "就绪"
                },
                style = TextStyle(fontSize = 11.sp, color = WC.sub)
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AiCapsule(
            text = if (running) "暂停" else if (shown > 0) "继续" else "开始",
            modifier = Modifier.weight(1f)
        ) { if (running) pause() else start() }
        AiCapsule("复位", Modifier.weight(1f), primary = false) { reset() }
    }
}

/**
 * 倒计时：1 / 3 / 5 / 10 分钟预设 + 开始 / 暂停 / 复位。
 *
 * ★ 为什么记的是"截止时刻"而不是"剩余秒数自减"：
 *   自减依赖每一秒都准时醒；一旦被系统择机延迟，读数就和真实时间脱钩
 *   （表现为"倒计时 5 分钟，实际过了 6 分钟才震"）。记截止时刻则永远准。
 */
@Composable
private fun ACountdown(onDone: () -> Unit) {
    var minutes by remember { mutableStateOf(5) }
    var left by remember { mutableStateOf(5 * 60_000L) }
    var deadline by remember { mutableStateOf(0L) }
    var running by remember { mutableStateOf(false) }

    LaunchedEffect(running, deadline) {
        if (!running) return@LaunchedEffect
        while (true) {
            val rest = deadline - SystemClock.elapsedRealtime()
            left = rest.coerceAtLeast(0)
            if (rest <= 0) {
                running = false
                onDone()
                break
            }
            delay(100)
        }
    }

    fun pick(m: Int) {
        minutes = m
        running = false
        left = m * 60_000L
    }

    fun start() {
        if (running) return
        val from = if (left > 0) left else minutes * 60_000L
        left = from
        deadline = SystemClock.elapsedRealtime() + from
        running = true
    }

    fun pause() {
        if (!running) return
        left = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        running = false
    }

    fun reset() {
        running = false
        left = minutes * 60_000L
    }

    WCard {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(
                text = mmss(left, tenths = false),
                style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Light, color = WC.text)
            )
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = when {
                    running -> "倒计时中 · 到点震动"
                    left == 0L -> "时间到"
                    else -> "$minutes 分钟档 · 就绪"
                },
                style = TextStyle(fontSize = 11.sp, color = WC.sub)
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(1, 3, 5, 10).forEach { m ->
            AiCapsule(
                text = "$m 分",
                modifier = Modifier.weight(1f),
                primary = false,
                enabled = !running
            ) { pick(m) }
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AiCapsule(
            text = if (running) "暂停" else "开始",
            modifier = Modifier.weight(1f)
        ) { if (running) pause() else start() }
        AiCapsule("复位", Modifier.weight(1f), primary = false) { reset() }
    }
}

@Composable
internal fun ATimer(a: MainActivity, back: () -> Unit) {
    // 0 = 秒表，1 = 倒计时。两块分开记状态：它们的"剩余/累计"不是一回事，
    // 混在一个变量里切换模式时必然读出语义错误的数（这是上一版的问题）。
    var mode by remember { mutableStateOf(0) }

    WPage(
        title = "秒表 / 倒计时",
        subtitle = if (mode == 0) "秒表 · 从 0 往上走" else "倒计时 · 到 0 震动",
        onBack = back
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiCapsule("秒表", Modifier.weight(1f), primary = mode == 0) { mode = 0 }
            AiCapsule("倒计时", Modifier.weight(1f), primary = mode == 1) { mode = 1 }
        }
        Spacer(Modifier.height(10.dp))

        if (mode == 0) AStopwatch() else ACountdown { buzz(a) }

        WHint(
            if (mode == 0) "再按一次是暂停（读数停在原地），复位才回到 00:00。"
            else "点分钟数直接换档；没开始前换档会立刻把读数改到那一档。"
        )
    }
}
