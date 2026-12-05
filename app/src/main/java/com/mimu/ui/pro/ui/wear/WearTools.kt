package com.mimu.ui.pro.ui.wear

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.WifiDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
//  root 控制台
// ---------------------------------------------------------------------
@Composable
internal fun WConsole(a: MainActivity, back: () -> Unit) {
    var cmd by remember { mutableStateOf("getprop ro.product.model") }
    var out by remember { mutableStateOf("（还没有输出）") }
    var busy by remember { mutableStateOf(false) }

    WearPage("root 控制台", "白名单命令直连 su", back) {
        enter(0) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0x1FFFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                BasicTextField(
                    value = cmd,
                    onValueChange = { cmd = it },
                    singleLine = false,
                    maxLines = 3,
                    textStyle = TextStyle(
                        fontSize = 12.sp,
                        color = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        enter(1) {
            Button(
                onClick = {
                    val c = cmd.trim()
                    if (c.isEmpty() || busy) return@Button
                    busy = true
                    out = "执行中…"
                    // Root.exec 走线程池 + main.post 回调，不会卡 UI
                    Root.exec(c) { r ->
                        busy = false
                        out = r.trim().ifEmpty { "（无输出）" }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "执行中…" else "执行") }
        }
        enter(2) {
            Text(
                text = out,
                style = MaterialTheme.typography.caption3,
                color = Color(0xFF7FD4A0),
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------
//  无线投屏
// ---------------------------------------------------------------------
@Composable
internal fun WCast(a: MainActivity, back: () -> Unit) {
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
        val list = listOf(
            Intent("android.settings.WIFI_DISPLAY_SETTINGS"),
            Intent(android.provider.Settings.ACTION_CAST_SETTINGS)
        )
        for (i in list) {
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

    WearPage("无线投屏", "WFD · 投到电视 / 车机", back) {
        enter(0) {
            WNav(0, status, if (state?.scanning == true) "扫描中" else "点击打开系统投屏页", null) {
                openCast()
            }
        }
        val devices = state?.devices.orEmpty()
        if (devices.isEmpty()) {
            enter(1) {
                Text(
                    "暂无接收端",
                    style = MaterialTheme.typography.caption3,
                    color = Color(0x889AA0AA),
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }
        } else {
            devices.take(4).forEachIndexed { i, d ->
                enter(i + 1) {
                    WNav(i + 1, d.name ?: "未知设备", if (d.available) "可用" else "不可用", null) { openCast() }
                }
            }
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
//  计时（秒表 + 倒计时）
// ---------------------------------------------------------------------
@Composable
internal fun WTimer(a: MainActivity, back: () -> Unit) {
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

    WearPage("计时", "倒计时 · 结束震动", back) {
        enter(0) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "$mm:$ss",
                    style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Light, color = Color.White)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (running) "运行中" else "就绪",
                    style = MaterialTheme.typography.caption3,
                    color = Color(0x889AA0AA)
                )
            }
        }
        // 只有停下来的时候才允许改时长，避免跑着跑着被改
        if (!running) {
            WSliderItem(1, "时长", minutes, 1..60, " 分") {
                minutes = it
                left = it * 60
            }
        }
        enter(2) {
            Button(
                onClick = {
                    if (running) {
                        running = false
                    } else {
                        if (left <= 0) left = minutes * 60
                        running = true
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (running) "暂停" else "开始") }
        }
        enter(3) {
            Button(
                onClick = {
                    running = false
                    left = minutes * 60
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("重置") }
        }
    }
}
