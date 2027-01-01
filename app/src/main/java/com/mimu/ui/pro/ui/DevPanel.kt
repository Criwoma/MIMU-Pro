package com.mimu.ui.pro.ui

import com.mimu.ui.pro.ui.design.LiquidCard

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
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
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.hook.EmotionHook
import com.mimu.ui.pro.ui.design.MxButton
import com.mimu.ui.pro.ui.design.Hx
import com.mimu.ui.pro.ui.design.HxPage
import com.mimu.ui.pro.ui.design.HxRow
import com.mimu.ui.pro.ui.design.HxSwitch
import com.mimu.ui.pro.ui.design.HxSwitchRow
import com.mimu.ui.pro.ui.design.LiquidLook
import com.mimu.ui.pro.ui.watch.LocalWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * DevPanel —— **开发者选项**（三套界面共用的一份实现）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么把它从 AppRoot 里搬出来，做成三棵树外面的浮层
 * ══════════════════════════════════════════════════════════════════════
 *  使用者 2026-11-28 的原话：「开发者选项 WmD 三风格应该也得能进去」。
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
 *     而那正是使用者最不能接受的"功能残缺"（见 FeatureCatalog 的注释）。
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
internal const val DEV_PASSWORD_SHA256 =
    "829f00a11ddfdebb51b67a913981eddb7937c3f8f01f4140415a24ff1cc29609"

/** 校验密码是否为开发者/实验性市场入口的特定密码。 */
internal fun isDevPassword(input: String): Boolean =
    input.isNotEmpty() && sha256Hex(input.trim()) == DEV_PASSWORD_SHA256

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

/** 分组标题：跟 MIMUX 设置页同一套（官方 SmallTitle + 统一间距，转调 HxSectionTitle）。 */
@Composable
private fun DevSection(text: String) {
    com.mimu.ui.pro.ui.design.HxSectionTitle(text)
}

/** 一项一枚圆角胶囊卡（MIMUX 的列表形态）。 */
@Composable
private fun DevCard(content: @Composable () -> Unit) {
    LiquidCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = LocalWatch.current.cardRadius
    ) { content() }
    Spacer(Modifier.height(LocalWatch.current.itemGap))
}

/** 运行环境实时快照：一次 su 同时拿到 root / 框架 / 模块启用三件事。 */
private fun readEnvSnapshot(): String {
    val raw = Root.execAndWait(
        "echo R=\$(id -u 2>/dev/null);" +
                "echo L=\$(ls -d /data/adb/lspd /data/adb/modules/zygisk_lsposed 2>/dev/null | wc -l);" +
                "echo M=\$(grep -l com.mimu.ui.pro /data/adb/lspd/config/*.db 2>/dev/null | wc -l)"
    )
    fun num(key: String): Int =
        Regex("$key=\\s*(\\d+)").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    val hasRoot = num("R") == 0
    val lsp = num("L") > 0
    val mod = num("M") > 0
    return if (!hasRoot) {
        "Root　　　✗ 未授权\n" +
                "模块环境　─ 未检测（需要 Root）\n" +
                "系统设置　✗ 不可用\n\n" +
                "没有 Root：性能选择写不了 sysfs，模块环境无法启动，" +
                "系统设置里不会出现 MIMU Pro 入口。"
    } else {
        "Root　　　✓ 已授权\n" +
                "模块环境　" + (if (lsp) "✓ 已安装" else "✗ 未安装") + "\n" +
                "系统设置　" + when {
            !lsp -> "✗ 不可用"
            !mod -> "✗ 未在管理器中启用"
            else -> "✓ 就绪（重新进入设置后生效）"
        }
    }
}

@Composable
private fun RuntimeEnvSection() {
    val c = MiuixTheme.colorScheme
    var envText by remember { mutableStateOf("检测中…") }
    LaunchedEffect(Unit) {
        while (true) {
            envText = withContext(Dispatchers.IO) { readEnvSnapshot() }
            delay(3_000L)
        }
    }
    DevCard {
        BasicText(
            text = envText,
            modifier = Modifier.padding(16.dp),
            style = TextStyle(
                fontSize = 12.sp,
                lineHeight = 20.sp,
                color = c.onSurfaceVariantSummary
            )
        )
    }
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
        if (isDevPassword(state.text.toString())) {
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
        // ★ 需求：进入时**只显示输入密码**，不要再解释这里有什么。
        Spacer(Modifier.height(12.dp))
        LiquidCard(Modifier.fillMaxWidth()) {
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
        MxButton(text = "解锁", onClick = { tryUnlock() },
            modifier = Modifier.fillMaxWidth())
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
    onLock: () -> Unit,
    onOpenAdb: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    // ── 调试区要用的状态 ──
    var debug by remember { mutableStateOf(a.prefs().getBoolean("debug_log", false)) }
    var showPref by remember { mutableStateOf(false) }
    var prefText by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    // 2026-12-31：应用内「液态外观」开关从三套外观页隐藏，收进开发者选项。
    var devLiquidLook by remember { mutableStateOf(LiquidLook.isOn(a)) }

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

        // ★ 2026-12-04 需求：常驻。
        //   原来的规则是"长按关于页的版本条才进得来"，每次都要先摸到那个隐藏手势。
        //   打开常驻之后，设置页顶部会直接出现「开发者选项」入口 ——
        //   和安卓系统设置里"开发者选项"是一个道理：一旦开启，它就是设置里的常驻一级项。
        //   状态落盘，关掉即恢复隐藏。
        var devPersist by remember {
            mutableStateOf(a.prefs().getBoolean("dev_persist", false))
        }
        HxSwitch(
            title = "常驻开发者选项",
            summary = if (devPersist) {
                "已常驻 · 设置页会出现「开发者选项」入口，不必再长按版本号"
            } else {
                "关闭时只能靠长按关于页的版本号进入"
            },
            checked = devPersist,
            onCheckedChange = { v ->
                devPersist = v
                a.prefs().edit().putBoolean("dev_persist", v).apply()
            }
        )

        // ★ 2026-12-04 需求：删除「界面风格」整块。
        //   它原来是三套界面的直达入口，但设置 → 外观里已经有同样的一组，
        //   两处并存只会让人不确定哪个才是"真正生效的那个"。
        //   保留外观页那份（那才是使用者日常会去的地方）。

        // ★ 2026-11-28 需求：
        //   ① 灵动岛已经稳定 → 移到「系统增强」分类里当正式功能（见 FeatureCatalog）；
        //   ② 这里原本还有一条「检查更新」—— 和设置页里的「应用更新」是同一个东西，
        //      两个入口只会让人分不清哪个才是正式的。整组「实验功能」就此删掉。

        DevSection("运行环境")
        RuntimeEnvSection()

        // 2026-12-31：液态外观入口从外观页移到这里；仅保留开发者可见。
        DevSection("外观实验")
        DevCard {
            HxSwitchRow(
                title = "液态外观",
                summary = if (devLiquidLook) {
                    "已开启 · 应用内卡片/列表/弹层使用青音液态玻璃（悬浮底栏不接入液态玻璃）"
                } else {
                    "关闭 · 保持普通卡片样式（默认）"
                },
                checked = devLiquidLook,
                onCheckedChange = { v ->
                    devLiquidLook = v
                    LiquidLook.write(a, v)
                    GlassState.version++
                }
            )
        }

        DevSection("工具")
        HxRow(
            title = "ADB调试",
            summary = "通过 ADB 命令直接打开或切换应用页面",
            onClick = onOpenAdb
        )

        var emotionUnlock by remember {
            mutableStateOf(a.prefs().getBoolean("emotion_unlock_on", true))
        }
        LaunchedEffect(Unit) {
            if (!a.prefs().contains("emotion_unlock_on")) {
                a.prefs().edit().putBoolean("emotion_unlock_on", true).apply()
                Root.setProp(EmotionHook.P_ON, 1)
            }
        }
        DevSection("兼容性调试")
        DevCard {
            HxSwitchRow(
                title = "设备授权兼容",
                summary = if (emotionUnlock) {
                    "兼容设备授权检测较严格的组件；关闭后恢复原始校验"
                } else {
                    "已关闭；组件使用原始授权校验"
                },
                checked = emotionUnlock,
                onCheckedChange = { value ->
                    emotionUnlock = value
                    a.prefs().edit().putBoolean("emotion_unlock_on", value).apply()
                    Root.setProp(EmotionHook.P_ON, if (value) 1 else 0)
                }
            )
        }
        // ★ 2026-12-04 需求：删除「注入」整块（只读展示引擎/入口/作用域）。
        //   这些信息属于排障用的内部状态，日常看它没有意义；
        //   真出问题时翻日志（persist.mimupro.engine / entry）更准。

        // ─────────────────────────────────────────────────────────────
        //  调试
        // ─────────────────────────────────────────────────────────────
        //  ★ 需求：调试类和不成熟的东西都收到这里，
        //    不要散落在日常设置页里 —— 那一页只留"使用者需要且看得懂"的开关。
        DevSection("运行日志")
        DevCard {
            // ★ 2026-12-18：原来是 BasicComponent + 裸 Switch 手拼（尺寸/配色与别处不一致），
            //   统一成 HxSwitchRow —— 整行可点、开关配色走全应用同一份映射。
            HxSwitchRow(
                title = "运行日志",
                summary = "将运行状态写入日志，便于排查问题",
                checked = debug,
                onCheckedChange = { setDebug(it) }
            )
            HxDivider()
            BasicComponent(
                title = if (showPref) "收起设置项内容" else "查看设置项内容",
                summary = if (showPref) "点一下收起" else "读取当前设置项内容",
                onClick = { if (showPref) showPref = false else loadPref() }
            )
            HxDivider()
            BasicComponent(
                title = "重载设置",
                summary = "更新设置快捷方式后重新加载",
                onClick = {
                    Root.exec(
                        "am force-stop com.android.settings",
                        dedupKey = "dev:restart-settings"
                    ) {
                        msg = "已重新加载，下次进入设置时生效"
                    }
                }
            )
        }

        if (showPref) {
            Spacer(Modifier.height(6.dp))
            LiquidCard(Modifier.fillMaxWidth()) {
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
                summary = "会重置外观、灵动岛、性能档、启动动画等全部设置",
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
 *   使用者看到的应该是"长什么样、能干什么"，而不是技术栈。
 */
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
    // 开发者选项内部子页：空 = 主面板；"adb" = ADB调试页
    var devSub by remember { mutableStateOf("") }
    var lastStage by remember { mutableStateOf(0) }
    LaunchedEffect(stage) {
        if (stage != 0) {
            shown = stage
            // 每次从关闭状态重新打开开发者选项都从面板首页开始
            if (lastStage == 0) devSub = ""
        }
        lastStage = stage
    }

    // ★ 2026-12-05：入场/退场与其它页面统一。
    //   这里原来只写了 fadeIn/fadeOut —— 进开发者选项是整屏直接亮起来，
    //   而进任何别的页都是右侧推入，手感断层。
    //   现在走 UiTransitions.overlayEnter / overlayExit：同一套弹簧、同一方向
    //   （从右侧推入、向右退出），位移略小，因为它是"盖上来的一层"，不是换了一页。
    AnimatedVisibility(
        visible = stage != 0,
        enter = UiTransitions.overlayEnter(),
        exit = UiTransitions.overlayExit()
    ) {
        // 密码门 → 面板 → ADB调试 子页也给一次淡入；直接替换的话，输完密码会看到内容瞬间换掉。
        val pageKey = when {
            shown == 1 -> "gate"
            devSub == "adb" -> "adb"
            else -> "panel"
        }
        Crossfade(targetState = pageKey, animationSpec = UiMotion.out(com.mimu.ui.pro.core.MotionSpec.STANDARD_MS.toInt())) { page ->
            when (page) {
                "gate" -> DevShell(title = "需要密码", onBack = { a.closeDev() }) {
                    DevGateContent(onUnlock = { a.unlockDev() })
                }
                "adb" -> DevShell(title = "ADB调试", onBack = { devSub = "" }) {
                    AdbDebugContent(a)
                }
                else -> DevShell(title = "开发者选项", onBack = { a.closeDev() }) {
                    DevPanelContent(
                        a = a,
                        go = { route ->
                            // 先关面板，再让当前风格树跳到目标页 ——
                            // 反过来的话会看到面板后面那棵树先动一下，很怪。
                            a.closeDev()
                            a.requestRoute(route)
                        },
                        onLock = { a.lockDev() },
                        onOpenAdb = { devSub = "adb" }
                    )
                }
            }
        }
    }
}

