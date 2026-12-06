package com.mimu.ui.pro.ui.wear

import android.content.Context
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.WifiDisplay
import com.mimu.ui.pro.ui.watch.LocalWatchDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WearTools —— 手表版里原来缺的那几个功能页（WebView / 伪装 / 控制台 / 投屏 / 手电筒 / 计时）。
 *
 * 之前手表版只有 11 个页面，MIMUX 有 15+，使用者看到的就是「这个风格功能残缺」。
 * 现在这 6 个补齐，全部走同一套 core API（`Root` / `WifiDisplay`），行为与 MIMUX 一致，
 * 只是按手表的尺寸重排：一屏一件事，按钮整行，字号不超过 13sp。
 */

// ---------------------------------------------------------------------
//  WebView 锁定
// ---------------------------------------------------------------------
@Composable
internal fun WWebView(a: MainActivity, back: () -> Unit) {
    var info by remember { mutableStateOf("读取中…") }

    LaunchedEffect(Unit) {
        // dumpsys 走 su，不能放在组合期的主线程上
        info = withContext(Dispatchers.IO) {
            Root.execAndWait("dumpsys webviewupdate | grep -m1 'Current WebView package'")
        }.trim().ifEmpty { "未知" }
    }

    WearPage("WebView", null, back) {
        enter(0) {
            Text(
                text = info,
                style = MaterialTheme.typography.caption2,
                color = Color(0xFFB9C0CC),
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
        enter(1) {
            Button(
                onClick = {
                    Root.exec(
                        "cmd webviewupdate set-webview-implementation com.google.android.webview",
                        onDone = { out -> a.toast(out.ifBlank { "已切回系统默认" }) }
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("锁定为系统默认") }
        }
        enter(2) {
            Button(
                onClick = {
                    Root.exec("cmd webviewupdate get-allowed-packages", onDone = { out ->
                        a.toast(out.take(100).ifBlank { "无可用实现" })
                    })
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("查看可用实现") }
        }
        item {
            Text(
                "切换后正在用 WebView 的应用会重启，属正常现象。",
                style = MaterialTheme.typography.caption3,
                color = Color(0x889AA0AA),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------
//  系统伪装
// ---------------------------------------------------------------------
@Composable
internal fun WSpoof(a: MainActivity, back: () -> Unit) {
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

    WearPage("系统伪装", "改 resetprop，重启后回到真值", back) {
        enter(0) {
            Text(
                "型号　$model\n显示 ID　$display\n固件　$fota",
                style = MaterialTheme.typography.caption2,
                color = Color(0xFFB9C0CC),
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
        enter(1) {
            Button(
                onClick = {
                    Root.exec(
                        "resetprop ro.product.model 'M60t'\n" +
                                "resetprop ro.build.display.id 'MIMU 3.2'\n" +
                                "resetprop ro.fota.version 'MIMU 3.2'",
                        onDone = { a.toast("已伪装") }
                    )
                    reload()
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("伪装为 MIMU 3.2") }
        }
        enter(2) {
            Button(
                onClick = {
                    Root.exec(
                        "resetprop ro.product.model '$model'\n" +
                                "resetprop ro.build.display.id '$display'\n" +
                                "resetprop ro.fota.version '$fota'",
                        onDone = { a.toast("已还原") }
                    )
                    reload()
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("还原真实值") }
        }
    }
}

// ---------------------------------------------------------------------
//  root 控制台（2026-12-06 重做：预置操作，不再要求键入命令）
// ---------------------------------------------------------------------

/**
 * 一条预置操作。
 *
 * ★ 为什么把"控制台"做成预置清单、而不是输入框：
 *   这块表只有 ~204dp 宽，软键盘一弹就吃掉三分之二屏幕，剩下的一条缝连
 *   半行命令都放不下；`cat /sys/devices/system/cpu/cpu0/cpufreq/...` 这种路径
 *   在手表键盘上根本敲不出来。使用者要的其实不是"能敲任意命令"，
 *   而是**这几件事能在这里当场做完** —— 所以固化成按钮，点一下就执行。
 *   （真要敲任意命令，MIMUX 的完整控制台还在，那是手机/大屏场景。）
 *
 * ★ cmd 里的 `\$` 是**刻意转义**的：Kotlin 字符串里不转义的话
 *   `$c` 会被当成模板变量，命令发到 shell 时就成了空字符串。
 */
private data class WearConsoleAction(
    val label: String,
    val cmd: String,
    /** 去重键：Root.exec 按 key 只保留最后一次投递，同一操作连点不会堆进程 */
    val key: String
)

private val WEAR_CONSOLE_ACTIONS = listOf(
    WearConsoleAction(
        label = "身份",
        cmd = "id; echo; getprop ro.product.model; getprop ro.build.version.release",
        key = "wear:console:id"
    ),
    WearConsoleAction(
        label = "CPU 频率",
        // 逐个核读 scaling_cur_freq（单位 kHz）。用 [ -r ] 跳过不存在的核，
        // 免得在某些核心被热插拔下线时刷一屏 "No such file"。
        cmd = "for c in 0 1 2 3 4 5 6 7; do f=/sys/devices/system/cpu/cpu\$c/cpufreq/scaling_cur_freq; " +
                "[ -r \$f ] && echo \"cpu\$c \$(cat \$f)\"; done",
        key = "wear:console:cpu"
    ),
    WearConsoleAction(
        label = "内存",
        // 只取四个关键项：总量/空闲/可用/交换 —— 手表上一屏能读完
        cmd = "grep -E 'MemTotal|MemFree|MemAvailable|SwapFree' /proc/meminfo",
        key = "wear:console:mem"
    ),
    WearConsoleAction(
        label = "存储",
        cmd = "df -h /data 2>/dev/null | tail -1 | sed 's/  */ /g'",
        key = "wear:console:disk"
    ),
    WearConsoleAction(
        label = "重启界面",
        // killall 在 8.1 上走 toybox，个别固件没有 killall 就回落到 pkill
        cmd = "killall com.android.systemui 2>/dev/null || pkill -f com.android.systemui; echo 已请求重启界面",
        key = "wear:console:sysui"
    ),
    WearConsoleAction(
        label = "崩溃日志",
        // 优先读 crash 缓冲（只有崩溃）；取不到就退回主日志里 grep 关键字
        cmd = "logcat -d -b crash -t 40 2>/dev/null || " +
                "logcat -d -t 800 2>/dev/null | grep -aE 'FATAL EXCEPTION|AndroidRuntime' | tail -20",
        key = "wear:console:crash"
    )
)

@Composable
internal fun WConsole(a: MainActivity, back: () -> Unit) {
    var out by remember { mutableStateOf("点下面的按钮就能执行，结果会显示在这里。") }
    var busy by remember { mutableStateOf(false) }

    fun run(act: WearConsoleAction) {
        if (busy) return
        busy = true
        out = "${act.label}：执行中…"
        // Root.exec 自带单线程队列 + 主线程回调，这里不用自己切线程，也不会卡 UI
        Root.exec(act.cmd, dedupKey = act.key) { r ->
            busy = false
            val body = r.trim()
            val shown = if (body.isEmpty()) {
                "（没有输出 —— 多半是 su 没授权，或这台固件没有这条命令）"
            } else {
                body
            }
            out = act.label + "：\n" + shown
        }
    }

    val dark = LocalWatchDark.current
    val boxBg = if (dark) Color(0x14FFFFFF) else Color(0x0A000000)
    // 终端味儿的绿字：深色用亮绿，浅色压到深绿（否则浅底上根本读不出）
    val boxFg = if (dark) Color(0xFF9CE89A) else Color(0xFF1B5E20)

    WearPage("root 控制台", if (busy) "执行中…" else "预置操作 · 点一下就执行", back) {
        // ★ 六个操作排成两列三行（而不是一列六个全宽）：
        //   一列六个要把整块屏占满，输出就被挤到屏幕外面，得先滑一下才看得到结果。
        //   两列之后三行只有 ~120dp，输出块在同一屏里就能露头。
        WEAR_CONSOLE_ACTIONS.chunked(2).forEachIndexed { row, pair ->
            enter(row) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pair.forEach { act ->
                        WearCapsuleButton(
                            text = act.label,
                            primary = false,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) { run(act) }
                    }
                    // 奇数个时补一个空位，保证左对齐（现在恰好是 6 个，留着不影响）
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(boxBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                // ★ 等宽字体 + 限长：su 的输出可能几十行，
                //   截到 2500 字既能看清最近的，又不会让这一项高到滚不动。
                Text(
                    text = out.take(2500),
                    style = MaterialTheme.typography.caption3,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = boxFg
                )
            }
        }
    }
}

// ---------------------------------------------------------------------
//  无线投屏（2026-12-06 重做：应用内直接连/断，不再只是"跳设置页"）
// ---------------------------------------------------------------------

/**
 * 列表里的一台"可投的屏"。
 *
 * @param address Miracast 接收端地址，连接时交给 DisplayManager
 */
private data class WearCastTarget(
    val name: String,
    val detail: String,
    val address: String
)

/**
 * 无线投屏。
 *
 * ★ 为什么设备列表走 [WifiDisplay]（DisplayManager）而**不是** MediaRouter：
 *   任务书里建议用 `android.media.MediaRouter` / `MediaRouteSelector` 枚举 route，
 *   但这套 SDK（compileSdk 37）里这两个类已经被整体删除了 —— 直接引用会
 *   编译不过（实测报 "Unresolved reference 'MediaRouter'"）。反过来看，
 *   这台表是 Android 8.1，投屏接收端本来就由 system_server 里的
 *   WifiDisplayAdapter 统一维护，DisplayManager.getWifiDisplayStatus() 拿到的
 *   availableDisplays 就是"系统此刻扫到的那几块屏"，与 MediaRouter 的
 *   remote-display 路由是同一份数据源 —— 用哪条都能拿到同一批名字。
 *   所以这里走 DisplayManager 一路：拿到名字、地址，还能直接发起连接。
 *
 * ★ 为什么不再"点一下跳系统投屏页"：需求要的就是在应用内点选设备。
 *   现在点"连接"直接调 DisplayManager.connectWifiDisplay（root 提权后反射），
 *   连不上当场显示原因，不用来回跳页面。
 *
 * ★ 为什么要每 1.5 秒轮询、而不注册回调：
 *   WFD 的状态没有对普通应用开放的监听接口（WifiDisplayStatus 只能拉取），
 *   1.5 秒一次的反射读取开销很小（不走 su，只读系统服务），比不做实时状态强。
 */
@Composable
internal fun WCast(a: MainActivity, back: () -> Unit) {
    var state by remember { mutableStateOf<WifiDisplay.State?>(null) }
    var probed by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun rescan() {
        scope.launch(Dispatchers.IO) {
            // 扫描要 root（requestWifiDisplayScan 是系统接口），必须离开主线程
            val ok = WifiDisplay.rescan(a, true)
            withContext(Dispatchers.Main) {
                msg = if (ok) "正在重新扫描…" else "系统拒绝了扫描请求（没有投屏权限）"
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            // 反射读 DisplayManager：放 IO 线程更稳（个别固件这一调用偏慢会拖 UI）
            state = withContext(Dispatchers.IO) { WifiDisplay.read(a) }
            probed = true
            delay(1500)
        }
    }

    fun connect(t: WearCastTarget) {
        msg = ""
        scope.launch(Dispatchers.IO) {
            // WifiDisplay.connect 内部会先 pm grant 再反射 connectWifiDisplay，
            // 全是 su 调用 —— 必须在后台线程
            val ok = WifiDisplay.connect(a, t.address)
            withContext(Dispatchers.Main) {
                msg = if (ok) "已发出连接请求：${t.name}" else "连接失败（权限被拒或设备已离线）"
            }
        }
    }

    fun disconnect() {
        scope.launch(Dispatchers.IO) {
            val ok = WifiDisplay.disconnect(a)
            withContext(Dispatchers.Main) {
                msg = if (ok) "已断开" else "断开失败（系统没有无线显示服务）"
            }
        }
    }

    val cur = state
    val activeName = cur?.activeName
    val status = when {
        !probed -> "检测中…"
        cur == null -> "这台机器没有无线显示服务"
        activeName != null -> "已连接 · $activeName"
        cur.connecting -> "正在连接…"
        else -> "未连接"
    }
    // 系统扫到的接收端直接映射成列表项（名字 / 状态 / 地址）
    val targets = remember(cur) {
        cur?.devices.orEmpty().map { d ->
            WearCastTarget(
                name = d.name,
                detail = if (d.available) "Miracast · 可连接" else "Miracast · 此刻不可用",
                address = d.address
            )
        }
    }

    WearPage("无线投屏", if (cur?.scanning == true) "扫描中 · 投到电视 / 车机" else "投到电视 / 车机", back) {
        // ── 状态行 + 断开 ──
        enter(0) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.body1,
                        fontSize = 15.sp,
                        color = WM3.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (msg.isNotBlank()) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.caption3,
                            fontSize = 11.5.sp,
                            color = WM3.sub,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                // 只有连着（或正在连）才需要"断开"，否则这一格是空的
                if (activeName != null || cur?.connecting == true) {
                    Spacer(Modifier.width(6.dp))
                    WearCapsuleButton(
                        text = "断开",
                        primary = false,
                        modifier = Modifier.width(62.dp)
                    ) { disconnect() }
                }
            }
        }

        // ── 设备列表 / 明确告知"没有" ──
        if (targets.isEmpty()) {
            enter(1) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(WM3.card)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "没有找到可投的屏幕",
                        style = MaterialTheme.typography.body1,
                        fontSize = 14.sp,
                        color = WM3.title
                    )
                    // ★ 明确写"没有"，并给出下一步怎么做 ——
                    //   上一版这里写"暂无接收端"，使用者不知道是没扫到还是功能坏了。
                    Text(
                        text = "先确认电视 / 车机已打开无线显示并处于可被发现状态，再点下面的重新扫描。",
                        style = MaterialTheme.typography.caption3,
                        fontSize = 11.5.sp,
                        color = WM3.sub
                    )
                }
            }
        } else {
            // 只列前 4 台：手表屏一屏放不下更多，且再多也选不过来
            targets.take(4).forEachIndexed { i, t ->
                enter(i + 1) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(WM3.card)
                            .padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = t.name,
                                style = MaterialTheme.typography.body1,
                                fontSize = 14.sp,
                                color = WM3.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = t.detail,
                                style = MaterialTheme.typography.caption3,
                                fontSize = 11.sp,
                                color = WM3.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        WearCapsuleButton(
                            text = "连接",
                            primary = t.detail.contains("可连接"),
                            enabled = t.detail.contains("可连接"),
                            modifier = Modifier.width(62.dp)
                        ) { connect(t) }
                    }
                }
            }
        }

        enter(9) {
            WearCapsuleButton(
                text = "重新扫描",
                primary = false,
                modifier = Modifier.fillMaxWidth()
            ) { rescan() }
        }
        item {
            Text(
                text = "投屏链路由系统的无线显示服务承担；两台设备要在同一个 Wi-Fi 下。",
                style = MaterialTheme.typography.caption3,
                fontSize = 11.sp,
                color = WM3.sub,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------
//  手电筒（屏幕常亮 + 白屏 + 最高亮度）
// ---------------------------------------------------------------------
@Composable
internal fun WTorch(a: MainActivity, back: () -> Unit) {
    var on by remember { mutableStateOf(true) }

    // 进页面就把屏幕调到最亮并常亮，离开时原样还原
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
        WearPage("手电筒", "已关闭", back) {
            enter(0) {
                Button(onClick = { on = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("重新打开")
                }
            }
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
        Text(
            text = "点击任意处关闭",
            style = TextStyle(fontSize = 11.sp, color = Color(0xFF9AA0A6)),
            modifier = Modifier.padding(bottom = 18.dp)
        )
    }
}

// ---------------------------------------------------------------------
//  计时（秒表 + 倒计时，2026-12-06 重做：全按钮操作）
// ---------------------------------------------------------------------

/** 响铃 —— 这块表没有可用的扬声器通道，只能用震动告诉你时间到了。 */
private fun buzz(ctx: Context) {
    try {
        val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        // 两段 250ms 中间停 150ms：比一整段 500ms 更容易被感知成"提示"而不是"来电"
        val pattern = longArrayOf(0, 250, 150, 250)
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    } catch (_: Throwable) {
    }
}

/** 秒表格式 mm:ss.d（十分之一秒，和 100ms 的刷新精度对得上）。 */
private fun fmtStopwatch(ms: Long): String {
    val t = ms.coerceAtLeast(0L)
    val m = t / 60_000
    val s = (t % 60_000) / 1000
    val d = (t % 1000) / 100
    return "%02d:%02d.%d".format(m, s, d)
}

/** 倒计时格式 mm:ss。 */
private fun fmtCountdown(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    return "%02d:%02d".format(s / 60, s % 60)
}

/**
 * 秒表 / 倒计时。
 *
 * ★ 为什么全部用按钮、不给输入框：倒计时实际只用得上几个常用值（泡面 3 分钟、
 *   眯一会儿 10 分钟），四个预设比在手表上敲数字快得多；而且软键盘一弹，
 *   正在走的计时数字会被盖住 —— 计时器最不能丢的就是"还剩多少"。
 *
 * ★ 为什么用 SystemClock.elapsedRealtime 算差值，而不是每秒 `left -= 1`：
 *   `delay(1000)` 在休眠 / 低电量时会被系统拉长，累加几分钟就差出十几秒。
 *   记一个"终点时间戳"、每次读"终点 - 现在"，误差永远是毫秒级。
 *   elapsedRealtime 含深睡时间 —— 表熄屏后计时照样走，这是秒表该有的行为。
 *
 * ★ 退出页面自动停：两个 LaunchedEffect 都挂在组合上，页面被移出组合时协程
 *   直接取消，计时随之停止；状态也被 remember 丢弃，不会在后台偷偷占 CPU。
 */
@Composable
internal fun WTimer(a: MainActivity, back: () -> Unit) {
    // 0 = 秒表，1 = 倒计时
    var tab by remember { mutableStateOf(0) }

    // ── 秒表：累计值 + 本段起点 ──
    var swRun by remember { mutableStateOf(false) }
    var swAccum by remember { mutableStateOf(0L) }
    var swBase by remember { mutableStateOf(0L) }
    var swNow by remember { mutableStateOf(0L) }

    LaunchedEffect(swRun) {
        while (swRun) {
            swNow = SystemClock.elapsedRealtime()
            // 100ms：再快屏幕也刷不出来，反而白耗电
            delay(100)
        }
    }

    // ── 倒计时：剩余毫秒 + 终点时间戳 ──
    val defaultMs = 5 * 60_000L
    var cdLeft by remember { mutableStateOf(defaultMs) }
    var cdRun by remember { mutableStateOf(false) }
    var cdEnd by remember { mutableStateOf(0L) }
    // 到点只震一次：不加这个，暂停再开始会重复震
    var fired by remember { mutableStateOf(false) }

    LaunchedEffect(cdRun) {
        if (!cdRun) return@LaunchedEffect
        while (cdRun) {
            val rest = cdEnd - SystemClock.elapsedRealtime()
            cdLeft = rest.coerceAtLeast(0L)
            if (rest <= 0L) {
                cdRun = false
                if (!fired) {
                    fired = true
                    buzz(a)
                }
                break
            }
            delay(200)
        }
    }

    val swMs = swAccum + if (swRun) (swNow - swBase).coerceAtLeast(0L) else 0L
    // 向上取整：剩 0.4 秒时显示 00:01 而不是 00:00（否则最后一秒像卡住了）
    val cdSec = (cdLeft + 999) / 1000

    val running = if (tab == 0) swRun else cdRun
    val name = if (tab == 0) "秒表" else "倒计时"
    val big = if (tab == 0) fmtStopwatch(swMs) else fmtCountdown(cdSec)

    WearPage("计时", if (running) "$name · 运行中" else "$name · 就绪", back) {
        // ── 秒表 / 倒计时 切换 ──
        enter(0) {
            WearCapsuleTabs(
                left = "秒表",
                right = "倒计时",
                selectedLeft = tab == 0,
                onLeft = { tab = 0 },
                onRight = { tab = 1 }
            )
        }
        item {
            Box(
                Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = big,
                    // ★ 颜色改成跟随明暗：上一版写死 Color.White，浅色主题下就是白字白底
                    style = TextStyle(
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Light,
                        color = WM3.title
                    )
                )
            }
        }

        if (tab == 0) {
            enter(1) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WearCapsuleButton(
                        text = if (swRun) "暂停" else "开始",
                        primary = true,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (swRun) {
                            // 暂停：把这一段并进累计值，再停表
                            swAccum += SystemClock.elapsedRealtime() - swBase
                            swRun = false
                        } else {
                            swBase = SystemClock.elapsedRealtime()
                            swRun = true
                        }
                    }
                    WearCapsuleButton(
                        text = "复位",
                        primary = false,
                        // 运行时不允许复位，免得手一抖把正在计的时间清掉
                        enabled = !swRun,
                        modifier = Modifier.weight(1f)
                    ) {
                        swAccum = 0L
                        swNow = 0L
                    }
                }
            }
            item {
                Text(
                    text = "点开始计时，暂停后可继续累加；复位清零。",
                    style = MaterialTheme.typography.caption3,
                    fontSize = 11.sp,
                    color = WM3.sub,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        } else {
            // ── 预设时长：1 / 3 / 5 / 10 分钟，两列排 ──
            // ★ 为什么是两列而不是一行四个：屏只有 ~204dp 宽，
            //   一行四个每个只剩 ~42dp，"10 分钟"会把字挤成省略号。
            listOf(listOf(1, 3), listOf(5, 10)).forEachIndexed { ri, mins ->
                enter(ri + 1) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        mins.forEach { m ->
                            val ms = m * 60_000L
                            WearCapsuleButton(
                                text = "$m 分钟",
                                // 选中的那档高亮：一眼看出点的是哪个时长
                                primary = !cdRun && cdLeft == ms,
                                modifier = Modifier.weight(1f)
                            ) {
                                // 换档顺手把倒计时停掉、按新时长归位
                                cdRun = false
                                cdLeft = ms
                                fired = false
                            }
                        }
                    }
                }
            }
            enter(3) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WearCapsuleButton(
                        text = if (cdRun) "暂停" else "开始",
                        primary = true,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (cdRun) {
                            cdRun = false
                        } else {
                            if (cdLeft <= 0L) cdLeft = defaultMs
                            fired = false
                            cdEnd = SystemClock.elapsedRealtime() + cdLeft
                            cdRun = true
                        }
                    }
                    WearCapsuleButton(
                        text = "复位",
                        primary = false,
                        enabled = !cdRun,
                        modifier = Modifier.weight(1f)
                    ) {
                        cdRun = false
                        cdLeft = defaultMs
                        fired = false
                    }
                }
            }
        }
    }
}
