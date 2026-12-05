package com.mimu.ui.pro.ui.wear

import android.content.Context
import android.content.Intent
import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Web
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.WifiDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * AiTools —— AI 自绘版补齐的六个功能页（WebView / 伪装 / 控制台 / 投屏 / 手电筒 / 计时）。
 *
 * 用的是 AI 版自己的组件（WCard / WRow / WButton / WSliderRow），不 import 任何 Wear 组件，
 * 保证两套手表的视觉语言不串味。业务全部走 core（Root / WifiDisplay），与另外两套一致。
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

    WPage("系统伪装", "resetprop · 重启回到真值", back) {
        WCard {
            WRow("型号", Icons.Rounded.Security, WC.accent, sub = model)
            WDivider()
            WRow("显示 ID", Icons.Rounded.Security, WC.accent, sub = display)
            WDivider()
            WRow("固件版本", Icons.Rounded.Security, WC.accent, sub = fota)
        }
        Spacer(Modifier.height(8.dp))
        WButton("伪装为 MIMU 3.2") {
            Root.exec(
                "resetprop ro.product.model 'M60t'\n" +
                        "resetprop ro.build.display.id 'MIMU 3.2'\n" +
                        "resetprop ro.fota.version 'MIMU 3.2'",
                onDone = { a.toast("已伪装") }
            )
            reload()
        }
        Spacer(Modifier.height(6.dp))
        WButton("还原真实值", primary = false) {
            Root.exec(
                "resetprop ro.product.model '$model'\n" +
                        "resetprop ro.build.display.id '$display'\n" +
                        "resetprop ro.fota.version '$fota'",
                onDone = { a.toast("已还原") }
            )
            reload()
        }
    }
}

// ---------------------------------------------------------------------
//  root 控制台
// ---------------------------------------------------------------------
@Composable
internal fun AConsole(a: MainActivity, back: () -> Unit) {
    var cmd by remember { mutableStateOf("getprop ro.product.model") }
    var out by remember { mutableStateOf("（还没有输出）") }
    var busy by remember { mutableStateOf(false) }

    WPage("root 控制台", "白名单命令直连 su", back) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(WC.card)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = cmd,
                onValueChange = { cmd = it },
                maxLines = 3,
                textStyle = TextStyle(fontSize = 12.sp, color = WC.text),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(8.dp))
        WButton(if (busy) "执行中…" else "执行") {
            val c = cmd.trim()
            if (c.isEmpty() || busy) return@WButton
            busy = true
            out = "执行中…"
            Root.exec(c) { r ->
                busy = false
                out = r.trim().ifEmpty { "（无输出）" }
            }
        }
        Spacer(Modifier.height(8.dp))
        WCard {
            Column(Modifier.padding(12.dp)) {
                BasicText(
                    text = out,
                    style = TextStyle(fontSize = 11.sp, lineHeight = 17.sp, color = WC.green)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------
//  无线投屏
// ---------------------------------------------------------------------
@Composable
internal fun ACast(a: MainActivity, back: () -> Unit) {
    var st by remember { mutableStateOf<WifiDisplay.State?>(null) }
    var probed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            st = WifiDisplay.read(a)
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

    val state = st
    val status = when {
        !probed -> "检测中…"
        state == null -> "系统未提供无线显示"
        state.activeName != null -> "已连接 · ${state.activeName}"
        state.connecting -> "正在连接…"
        else -> "未连接"
    }

    WPage("无线投屏", "WFD · 投到电视 / 车机", back) {
        WCard {
            WRow(
                title = status,
                icon = Icons.Rounded.Cast,
                tint = if (state?.activeName != null) WC.green else WC.accent,
                sub = if (state?.scanning == true) "系统正在扫描" else "点击打开系统投屏页",
                showChevron = true,
                onClick = { openCast() }
            )
        }
        val devices = state?.devices.orEmpty()
        if (devices.isEmpty()) {
            WHint("暂无接收端")
        } else {
            WSection("已发现")
            WCard {
                devices.take(4).forEachIndexed { i, d ->
                    if (i > 0) WDivider()
                    WRow(
                        title = d.name ?: "未知设备",
                        icon = Icons.Rounded.Cast,
                        tint = WC.accent,
                        sub = if (d.available) "可用" else "不可用",
                        showChevron = true,
                        onClick = { openCast() }
                    )
                }
            }
        }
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
            WButton("重新打开") { on = true }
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
//  计时
// ---------------------------------------------------------------------
@Composable
internal fun ATimer(a: MainActivity, back: () -> Unit) {
    var minutes by remember { mutableStateOf(5) }
    var left by remember { mutableStateOf(5 * 60) }
    var running by remember { mutableStateOf(false) }

    fun buzz() {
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

    LaunchedEffect(running) {
        while (running && left > 0) {
            delay(1000)
            left -= 1
            if (left == 0) {
                running = false
                buzz()
            }
        }
    }

    val mm = (left / 60).toString().padStart(2, '0')
    val ss = (left % 60).toString().padStart(2, '0')

    WPage("计时", "倒计时 · 结束震动", back) {
        WCard {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BasicText(
                    text = "$mm:$ss",
                    style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Light, color = WC.text)
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = if (running) "运行中" else "就绪",
                    style = TextStyle(fontSize = 11.sp, color = WC.sub)
                )
            }
        }
        if (!running) {
            Spacer(Modifier.height(6.dp))
            WCard {
                WSliderRow("时长", minutes, 1..60, " 分") {
                    minutes = it
                    left = it * 60
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                WButton(if (running) "暂停" else "开始") {
                    if (running) {
                        running = false
                    } else {
                        if (left <= 0) left = minutes * 60
                        running = true
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                WButton("重置", primary = false) {
                    running = false
                    left = minutes * 60
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        WHint("铃声用系统震动代替；到 0 会自动停并震一下。")
    }
}
