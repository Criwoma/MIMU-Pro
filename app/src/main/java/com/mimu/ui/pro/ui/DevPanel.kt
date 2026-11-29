package com.mimu.ui.pro.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.core.TestNotiReceiver
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.ui.design.Hx
import com.mimu.ui.pro.ui.design.HxPage
import com.mimu.ui.pro.ui.design.HxRow
import com.mimu.ui.pro.ui.design.HxSwitch
import com.mimu.ui.pro.ui.watch.LocalWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * DevPanel —— **开发者选项**（三套界面共用的一份实现）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么把它从 AppRoot 里搬出来，做成三棵树外面的浮层
 * ══════════════════════════════════════════════════════════════════════
 *  用户 2026-11-28 的原话：「开发者选项 WmD 三风格应该也得能进去」。
 *
 *  以前它只是 MIMUX 那棵树里的两个路由（`dev` / `devgate`）：
 *    · 手表适配版、AI 自绘版**根本没有这个入口** —— 关于页的长按回调是空实现，
 *      长按版本条什么都不发生（`AboutContent(a)` 没传 onDev）；
 *    · 更要紧的是「改错了把自己锁在外面」：AI 版的外观页只能切回手表版/MIMUX，
 *      手表版的外观页只能切回 MIMUX —— 想回到某套界面全靠记忆路线，
 *      而开发者选项恰恰是"什么都能调"的那一页，却只有一套界面进得去。
 *
 *  现在它挂在 [MainActivity] 的 Compose 根上（见 DevHost），
 *  **在 AnimatedContent 之上**、与当前是哪套界面无关：
 *    · 三套界面的关于页都长按版本条 → 同一个密码门 → 同一个面板；
 *    · 面板里新增「界面风格」分组，三套风格都能**直接从这里进去**；
 *    · 面板内部要保持 MIMUX 的版式（它是工具页，不是皮肤）——
 *      所以外面统一套 `ProvideWatchStyle(false) + MiuixTheme(mimuxColors())`，
 *      这样不管从哪套界面打开，看到的是同一张表。
 *
 *  ⚠️ 单独一套实现的意义：功能不会因为"这套界面没写"而消失。
 *     三套界面各写一份开发者选项，迟早会出现"手表版少一个调试开关"，
 *     而那正是用户最不能接受的"功能残缺"（见 FeatureCatalog 的注释）。
 */

/** 开发者选项的解锁状态（落盘，退出 App 不丢）。 */
internal const val DEV_UNLOCKED = "dev_unlocked"

/**
 * 开发者选项密码的 **SHA256 哈希**（2026-11-27 开源前改动）。
 *
 * ★ 为什么存哈希而不是明文：
 *   原先是明文常量 "1120"，开源后任何人翻源码就能进开发者选项 —— 锁形同虚设。
 *   现在只存哈希，输入密码时算一次 SHA256 比对即可。
 *
 * ⚠️ SHA256 是单向哈希，**不可逆、不能"解密"**：
 *   不是"存密文再解出来比"，而是"输入 → 算哈希 → 和这里存的哈希比"。
 *   效果等价（密码错就进不去），但仓库里不再出现明文。
 *
 * 对应明文由项目维护者保管，不写进代码。
 */
private const val DEV_PASSWORD_SHA256 =
    "829f00a11ddfdebb51b67a913981eddb7937c3f8f01f4140415a24ff1cc29609"

/** 计算字符串的 SHA256 十六进制（小写），用于开发者密码校验。 */
internal fun sha256Hex(input: String): String = try {
    val md = java.security.MessageDigest.getInstance("SHA-256")
    md.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
} catch (_: Throwable) {
    ""
}

// =====================================================================
//  外壳
// =====================================================================

/**
 * DevShell —— 面板的外壳：背景 + 顶栏（返回箭头 + 标题）。
 *
 * 顶栏形态与 AppRoot 完全一致（30dp 左内缩，圆角屏左上角是弧面，
 * 贴角放标题会被裁掉），这样从 MIMUX 打开时看不出"换了一层"。
 */
@Composable
private fun DevShell(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    val c = MiuixTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            // 不透明底色：浮层必须完全盖住底下那棵树，
            // 否则半透明会看到被压住的界面在动（切风格时尤其明显）
            .background(c.background)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(LocalWatch.current.headerHeight)
                .padding(start = 30.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = rememberVectorPainter(Icons.AutoMirrored.Filled.ArrowBack),
                contentDescription = "返回",
                colorFilter = ColorFilter.tint(c.onSurface),
                modifier = Modifier
                    .size(30.dp)
                    .clickable(onClick = onBack)
                    .padding(4.dp)
            )
            Spacer(Modifier.width(8.dp))
            BasicText(
                text = title,
                style = TextStyle(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface
                )
            )
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** 分组标题：跟 MIMUX 设置页同一套（官方 SmallTitle + 统一间距）。 */
@Composable
private fun DevSection(text: String) {
    SmallTitle(
        text = text,
        modifier = Modifier.padding(start = 4.dp, top = Hx.sectionGap, bottom = Hx.titleGap)
    )
}

/** 一项一枚圆角胶囊卡（MIMUX 的列表形态）。 */
@Composable
private fun DevCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = LocalWatch.current.cardRadius
    ) { content() }
    Spacer(Modifier.height(LocalWatch.current.itemGap))
}

// =====================================================================
//  密码门
// =====================================================================

/**
 * DevGateContent —— 进开发者选项前的一步验证。
 *
 * 只有一个输入框和一个按钮，不做多余装饰：
 * 这个页面的唯一任务是"把不该进来的人挡在外面"，越简单越不容易出错。
 *
 * 输对了直接 [onUnlock]；输错了只提示、不锁、不清空 ——
 * 手表上重新敲一遍很烦，保留已输入的字符更友好。
 *
 * ★ 必须可滚动：368×448 的表盘减去顶栏只剩 370px，
 *   说明卡 + 输入框 + 按钮 + 键盘弹起后的可视区很容易顶出去，
 *   不滚动的话「解锁」按钮会被挤到屏幕外面，等于没法解锁（自查时发现的）。
 */
@Composable
private fun DevGateContent(onUnlock: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val state = rememberTextFieldState("")
    var err by remember { mutableStateOf("") }

    fun tryUnlock() {
        if (sha256Hex(state.text.toString().trim()) == DEV_PASSWORD_SHA256) {
            err = ""
            onUnlock()
        } else {
            err = "密码不对，再试一次"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LocalWatch.current.pageInset)
    ) {
        // ★ 用户要求：进入时**只显示输入密码**，不要再解释这里有什么。
        Spacer(Modifier.height(12.dp))
        Card(Modifier.fillMaxWidth()) {
            TextField(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                label = "密码"
            )
        }

        if (err.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = err,
                style = TextStyle(fontSize = 11.sp, color = c.error)
            )
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { tryUnlock() },
            modifier = Modifier.fillMaxWidth()
        ) {
            BasicText("解锁")
        }
    }
}

// =====================================================================
//  面板
// =====================================================================

/**
 * DevPanelContent —— 开发者选项本体。
 *
 * 进入方式（三套界面一致）：
 *   任意界面 → 设置/关于 → **长按版本条 0.6 秒** → 密码 → 这里
 *
 * [go] 由宿主注入：面板在整棵树外面，它没法直接改树的 route，
 * 所以只能"发一个跳转请求"（MainActivity.requestRoute），由当前风格树自己落地。
 */
@Composable
private fun DevPanelContent(
    a: MainActivity,
    go: (String) -> Unit,
    onLock: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    // ── 调试区要用的状态 ──
    var debug by remember { mutableStateOf(a.prefs().getBoolean("debug_log", false)) }
    var showPref by remember { mutableStateOf(false) }
    var prefText by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun setDebug(v: Boolean) {
        debug = v
        a.prefs().edit().putBoolean("debug_log", v).apply()
        Root.setProp("persist.mimupro.debug", if (v) 1 else 0)
    }

    fun loadPref() {
        prefText = try {
            val f = java.io.File(
                "/data/data/com.mimu.ui.pro/shared_prefs/mimu_settings.xml"
            )
            if (f.exists()) f.readText() else "(没有偏好文件)"
        } catch (t: Throwable) {
            "读取失败：${t.message}"
        }
        showPref = true
    }

    // ★ 页面骨架复用 HxPage：滚动、底部留白、左右边距三件事只在 design/Hx.kt 维护一处。
    //   浮层外面已经套了 ProvideWatchStyle(false)，所以这里的边距是 MIMUX 的 16dp。
    HxPage {
        // ── 总开关 ──
        // ★ 按 Android 的行为：顶部一个「开发者选项」开关，关掉就等于退出这个模式，
        //   下次要进来必须重新输密码；不关就一直是开着的（状态落盘）。
        HxSwitch(
            title = "开发者选项",
            summary = "已开启 · 退出本页后仍然保留，除非在这里关掉",
            // 这个是"总开关"，永远是 on 状态展示；拨一下就退出开发者选项。
            checked = true,
            onCheckedChange = { _ -> onLock() }
        )
        Spacer(Modifier.height(10.dp))

        // ── 界面风格（本次新增） ──
        // ★ 用户要求「开发者选项里三风格也得能进去」：
        //   这里放的就是三套界面的**直达入口** —— 不用先回到某个界面、
        //   再从它的设置页绕一圈。选完立刻关面板，直接看到新界面。
        DevSection("界面风格")
        DevCard {
            UiStyle.values().forEachIndexed { i, style ->
                if (i > 0) HxDivider()
                BasicComponent(
                    title = style.label,
                    summary = styleBlurb(style),
                    endActions = {
                        Switch(
                            checked = a.uiStyleState.value == style,
                            onCheckedChange = { v ->
                                if (v) {
                                    a.setUiStyle(style)
                                    a.closeDev()
                                }
                            }
                        )
                    },
                    // ★ onClick 必须显式写：MIMUX 的 BasicComponent 尾随 lambda
                    //   会绑到 endActions 上，不写 onClick 就永远不触发（踩过）。
                    onClick = {
                        a.setUiStyle(style)
                        a.closeDev()
                    }
                )
            }
        }

        // ★ 2026-11-28 用户要求：
        //   ① 灵动通知已经稳定 → 移到「系统增强」分类里当正式功能（见 FeatureCatalog）；
        //   ② 这里原本还有一条「检查更新」—— 和设置页里的「应用更新」是同一个东西，
        //      两个入口只会让人分不清哪个才是正式的。整组「实验功能」就此删掉。

        DevSection("工具")
        HxRow(
            title = "市场与后台",
            summary = "清单 · 下载安装 · 直链解析",
            onClick = { go("market") }
        )
        HxRow(
            title = "设置捷径",
            summary = "把应用挂进系统设置首页",
            onClick = { go("shortcut") }
        )

        DevSection("注入")
        // 只读展示：引擎与入口是启动时定死的，这里给个地方能一眼看到，
        // 不用每次都去日志里翻。
        // ★ 为什么不是直接问注入层要：引擎信息只活在**被注入的进程**里
        //   （system_server / systemui），App 自己的进程根本不知道。
        //   这里读的是注入层顺手落下的系统属性；没落下就如实写「见日志」，
        //   不编一个看起来很像的值。
        var hookText by remember { mutableStateOf("检测中…") }
        LaunchedEffect(Unit) {
            hookText = withContext(Dispatchers.IO) {
                val engine = Root.prop("persist.mimupro.engine")
                val entry = Root.prop("persist.mimupro.entry")
                buildString {
                    append("引擎　").append(engine.ifBlank { "见日志 MIMUPro" }).append('\n')
                    append("入口　").append(entry.ifBlank { "见日志 MIMUPro" }).append('\n')
                    append("作用域　systemui / settings / phone / system")
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            BasicText(
                text = hookText,
                modifier = Modifier.padding(16.dp),
                style = TextStyle(
                    fontSize = 11.5.sp,
                    lineHeight = 18.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            )
        }

        // ─────────────────────────────────────────────────────────────
        //  调试
        // ─────────────────────────────────────────────────────────────
        //  ★ 用户要求：调试类和不成熟的东西都收到这里，
        //    不要散落在日常设置页里 —— 那一页只留"用户需要且看得懂"的开关。
        DevSection("调试")
        DevCard {
            BasicComponent(
                title = "调试日志",
                summary = "把内部状态写入日志，排障用",
                endActions = { Switch(debug, { setDebug(it) }) },
                onClick = { setDebug(!debug) }
            )
            HxDivider()
            BasicComponent(
                title = if (showPref) "收起偏好原文" else "查看偏好原文",
                summary = if (showPref) "点一下收起" else "读 mimu_settings.xml 的当前内容",
                onClick = { if (showPref) showPref = false else loadPref() }
            )
            HxDivider()
            BasicComponent(
                title = "重启设置进程",
                summary = "改完设置捷径后强制重新注入",
                onClick = {
                    Root.exec(
                        "am force-stop com.android.settings",
                        dedupKey = "dev:restart-settings"
                    ) {
                        msg = "已重启设置进程，下次进设置会重新注入"
                    }
                }
            )
            HxDivider()
            BasicComponent(
                title = "连发 3 条测试通知",
                summary = "验证灵动通知堆叠与去重",
                onClick = {
                    repeat(3) { i ->
                        a.sendBroadcast(
                            Intent(TestNotiReceiver.ACTION)
                                .setClassName(a, "com.mimu.ui.pro.core.TestNotiReceiver")
                                .putExtra("t", "调试测试 ${i + 1}")
                                .putExtra("c", "第 ${i + 1} 条 · 堆叠检查")
                        )
                    }
                    msg = "已发 3 条测试通知"
                }
            )
        }

        if (showPref) {
            Spacer(Modifier.height(6.dp))
            Card(Modifier.fillMaxWidth()) {
                BasicText(
                    text = prefText,
                    modifier = Modifier.padding(12.dp),
                    style = TextStyle(
                        fontSize = 9.5.sp,
                        lineHeight = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                )
            }
        }

        // ─────────────────────────────────────────────────────────────
        //  危险操作
        // ─────────────────────────────────────────────────────────────
        DevSection("危险操作")
        DevCard {
            BasicComponent(
                // 手表上没有确认弹窗（368px 宽的弹窗会盖掉半个屏），
                // 所以用「点一次变文案、再点一次才执行」的二次确认。
                title = if (confirmClear) "再点一次确认清空" else "清空所有偏好",
                summary = "会重置外观、灵动通知、性能档、启动动画等全部设置",
                onClick = {
                    if (!confirmClear) {
                        confirmClear = true
                        msg = "再点一次才会真的清空"
                    } else {
                        confirmClear = false
                        a.prefs().edit().clear().apply()
                        msg = "已清空，重启 App 后生效"
                    }
                }
            )
        }

        if (msg.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                text = msg,
                style = TextStyle(fontSize = 11.sp, color = c.primary)
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

/**
 * 一套界面的「一句话特点」。
 *
 * ★ 不写实现细节（用什么库、什么组件）—— 那属于源码，不属于界面文案。
 *   用户看到的应该是"长什么样、能干什么"，而不是技术栈。
 */
private fun styleBlurb(s: UiStyle): String = when (s) {
    UiStyle.WATCH -> "为这块圆屏单独排的版 · 弧形滚动 · 大圆角行"
    UiStyle.AI -> "手绘风格 · 三列网格 · 深色大胆配色"
    UiStyle.MIUIX -> "经典设置式列表 · 功能最全 · 浅色"
}

// =====================================================================
//  宿主
// =====================================================================

/**
 * DevHost —— 把开发者选项叠在**任意一套界面**上面。
 *
 * ★ 放在 MainActivity 的 Compose 根上（不是任何一棵树里）：
 *   这样它和"当前是哪套风格"完全解耦 —— 三套界面看到的是同一张表、
 *   同一个密码、同一份状态，不会出现某套界面少一块。
 *
 * stage 的含义见 [MainActivity.openDev]：0 关闭 / 1 密码门 / 2 面板。
 */
@Composable
fun DevHost(a: MainActivity) {
    val stage = a.devStage.value

    // ★ 退场动画期间 stage 已经是 0，内容不能跟着立刻消失 ——
    //   否则会看到"面板先变空白、再淡出"。
    //   用一个「最后一次非零的 stage」保住内容，动画结束后它自然不再被组合。
    var shown by remember { mutableStateOf(0) }
    LaunchedEffect(stage) { if (stage != 0) shown = stage }

    AnimatedVisibility(
        visible = stage != 0,
        // 浮层进出要快：它不是"读新内容"，是"开门/关门"，超过 200ms 就钝了
        // ★ 2026-11-29 动画统一：时长改为全局常量（进 HINT_MS / 出 PRESS_MS），
        //   和 App 里其它面板用同一套节奏，不再各处写 160/120 这种"随手数"。
        enter = fadeIn(tween(com.mimu.ui.pro.core.MotionSpec.HINT_MS.toInt())),
        exit = fadeOut(tween(com.mimu.ui.pro.core.MotionSpec.PRESS_MS.toInt()))
    ) {
        if (shown == 1) {
            DevShell(title = "需要密码", onBack = { a.closeDev() }) {
                DevGateContent(onUnlock = { a.unlockDev() })
            }
        } else {
            DevShell(title = "开发者选项", onBack = { a.closeDev() }) {
                DevPanelContent(
                    a = a,
                    go = { route ->
                        // 先关面板，再让当前风格树跳到目标页 ——
                        // 反过来的话会看到面板后面那棵树先动一下，很怪。
                        a.closeDev()
                        a.requestRoute(route)
                    },
                    onLock = { a.lockDev() }
                )
            }
        }
    }
}

