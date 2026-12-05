package com.mimu.ui.pro.ui

import androidx.compose.foundation.layout.fillMaxWidth
import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.mimu.ui.pro.core.PluginManager
import com.mimu.ui.pro.core.PluginStore

/**
 * PluginCenterScreen —— 插件中心（Beta2.6）。
 *
 * 插件是**声明式**的：manifest.json 描述动作，App 用自己权限执行，
 * 插件拿不到额外能力（见 core/PluginManager.kt）。
 * 这一页只做三件事：列出已装插件、启用/停用、执行一次。
 */
@Composable
fun PluginCenterScreen(a: Context, onOpen: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ver by remember { mutableStateOf(0) }
    var msg by remember { mutableStateOf("") }
    // ── 在线仓库（2026-11-29）──
    // 插件不再内置：清单从仓库拉，包里带什么就装什么。
    var remote by remember { mutableStateOf(PluginStore.cached(ctx)) }
    var storeMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    fun pull() {
        if (loading) return
        loading = true
        storeMsg = "正在拉取…"
        PluginStore.refresh(ctx) { ok, tip, list ->
            loading = false
            storeMsg = tip
            if (ok) remote = list
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { pull() }
    val list = remember(ver) { PluginManager.installed(ctx) }

    // ══════════════════════════════════════════════════════════════════
    //  上传入口（2026-12-05 重做）
    // ══════════════════════════════════════════════════════════════════
    //  ★ 为什么原来是"点了没反应"：
    //    ① 用的是系统选择器 ActivityResultContracts.GetContent()。这块表上装的文件
    //       管理器很少，拉起后常常什么都不显示，直接回到原页面 —— 看起来就是没反应。
    //       主题导入早就踩过同一个坑，所以那边改成了内置浏览器，这里却没跟上。
    //    ② 「上传应用」更隐蔽：它把 APK 写到 cacheDir **根目录**，而 FileProvider
    //       只声明了 cache/update —— getUriForFile 抛 IllegalArgumentException，
    //       被 runCatching 吞掉，最后只剩一句"这个文件装不了"。
    //  现在两处都走**内置文件浏览器**，路径与 file_paths.xml 对齐。
    var browsing by remember { mutableStateOf("") }   // ""=不在浏览 / "plugin" / "apk"

    /** 插件包：单个 manifest.json，或带资源的 .zip。 */
    fun installPluginFrom(path: String) {
        val local = com.mimu.ui.pro.core.FileBrowser.copyToCache(
            ctx, path, if (path.endsWith(".zip", true)) "picked_plugin.zip" else "picked_plugin.json"
        )
        if (local == null) {
            msg = "读不到这个文件（没权限也没有 root）"
            return
        }
        val n = PluginManager.installFromFile(ctx, local)
        ver++
        msg = if (n == null) "安装失败：包里找不到可用的 manifest.json" else "已安装：$n"
    }

    /** 应用包：拷进 cache/upload 再交给系统安装器（目录必须与 file_paths.xml 一致）。 */
    fun installApkFrom(path: String) {
        val ok = runCatching {
            val local = com.mimu.ui.pro.core.FileBrowser.copyToCache(ctx, path, "picked.apk")
                ?: return@runCatching false
            // 移到 FileProvider 声明过的子目录，否则取 URI 会直接抛异常
            val dir = java.io.File(ctx.cacheDir, "upload").apply { mkdirs() }
            val dst = java.io.File(dir, "upload_app.apk")
            if (!local.renameTo(dst)) {
                local.inputStream().use { ins -> dst.outputStream().use { outs -> ins.copyTo(outs) } }
            }
            if (!dst.isFile || dst.length() == 0L) return@runCatching false
            val share = androidx.core.content.FileProvider.getUriForFile(
                ctx, "${ctx.packageName}.fileprovider", dst
            )
            ctx.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                    setDataAndType(share, "application/vnd.android.package-archive")
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            true
        }.getOrDefault(false)
        msg = if (ok) "已交给系统安装器" else "这个文件装不了，换一个 APK 试试"
    }

    if (browsing.isNotEmpty()) {
        if (browsing == "plugin") {
            FileBrowserScreen(
                filterSuffixes = listOf(".json", ".zip"),
                hint = "选 manifest.json，或选打包好的 .zip 插件包",
                onBack = { browsing = "" },
                onPick = { p -> browsing = ""; installPluginFrom(p) }
            )
        } else {
            FileBrowserScreen(
                filterSuffix = ".apk",
                hint = "选一个 APK，选完会拉起系统安装器",
                onBack = { browsing = "" },
                onPick = { p -> browsing = ""; installApkFrom(p) }
            )
        }
        return
    }

    Scaffold { pad ->
        // ★ 2026-12-04 需求：下滑加载环，用 miuix 官方 PullToRefresh。
        //   它自带下拉手势、环形指示器与"下拉刷新/松开刷新"文案，
        //   比自己拿 SwipeRefresh 拼一套更贴合 MIMUX 的观感。
        //   刷新动作复用已有的 pull()（拉在线清单），不会重复请求。
        androidx.compose.foundation.layout.Box(Modifier.padding(pad)) {
        top.yukonga.miuix.kmp.basic.PullToRefresh(
            isRefreshing = loading,
            onRefresh = { pull() },
            // ★ 2026-12-05 需求：只要那个加载动画，不要文字。
            //   PullToRefresh 默认带 "Pull to refresh / Release to refresh / Refreshing"
            //   三行英文（库内建文案），在这个界面上既多余又不统一。
            //   传三个空串就等于"只留环形指示器"。
            refreshTexts = listOf("", "", "")
        ) {
        LazyColumn {
            // ★ 2026-12-04 需求：上传插件与 APP 的入口，放在最上面 ——
            //   这是"往里加东西"的动作，应该比"看已装了什么"更早看到。
            item { SmallTitle("上传") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(
                        title = "上传插件",
                        summary = "选一个插件包（manifest.json 或 zip）",
                        onClick = { browsing = "plugin" }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "上传应用",
                        summary = "选一个 APK，交给系统安装器",
                        onClick = { browsing = "apk" }
                    )
                }
            }
            item { SmallTitle("已安装") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    if (list.isEmpty()) {
                        BasicComponent(
                            title = "还没有插件",
                            summary = "下面可以装两个示例，看看格式长什么样",
                            onClick = { }
                        )
                    } else {
                        list.forEachIndexed { i, p ->
                            if (i > 0) HorizontalDivider()
                            BasicComponent(
                                title = p.name,
                                summary = p.summary.ifBlank { "v${p.version}" },
                                endActions = {
                                    // 界面类插件（screen 非空）没有"启用"概念，不显示开关
                                    if (p.screen.isBlank()) {
                                        Switch(
                                            checked = PluginManager.isOn(ctx, p.id),
                                            onCheckedChange = { v ->
                                                PluginManager.setOn(ctx, p.id, v)
                                                ver++
                                            }
                                        )
                                    }
                                },
                                onClick = {
                                    if (p.screen.isNotBlank()) {
                                        // ★ 界面插件：直接进对应页面（主题制作器）
                                        onOpen(p.screen)
                                    } else if (!PluginManager.isOn(ctx, p.id)) {
                                        msg = "先在右边启用"
                                    } else {
                                        scope.launch {
                                            val r = withContext(Dispatchers.IO) {
                                                PluginManager.run(ctx, p)
                                            }
                                            msg = r.joinToString("\n") { x ->
                                                val head = if (x.ok) "✓" else "✗"
                                                val tail = if (x.actual.isNotBlank())
                                                    " → 当前值 ${x.actual}" else ""
                                                "$head ${x.command}$tail"
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            if (msg.isNotBlank()) {
                item {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    )
                }
            }

            // ★ 2026-11-29：执行历史（最近 5 条），重开应用也还在
            item { SmallTitle("最近执行") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    val his = PluginManager.history(ctx)
                    if (his.isEmpty()) {
                        BasicComponent(title = "还没有记录", summary = "执行一次插件就会出现在这里", onClick = { })
                    } else {
                        his.forEachIndexed { i, line ->
                            if (i > 0) HorizontalDivider()
                            BasicComponent(title = line, summary = "", onClick = { })
                        }
                    }
                }
            }

            item { SmallTitle("在线插件") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(
                        title = if (loading) "正在拉取…" else "刷新在线清单",
                        summary = storeMsg.ifBlank {
                            if (remote.isEmpty()) "还没拉过" else "共 ${remote.size} 个插件"
                        },
                        onClick = { pull() }
                    )
                    if (remote.isEmpty() && !loading) {
                        HorizontalDivider()
                        BasicComponent(
                            title = "拉不到清单",
                            summary = "检查网络，或稍后再试（走 GitHub 与镜像）",
                            onClick = { pull() }
                        )
                    }
                    remote.forEach { r ->
                        HorizontalDivider()
                        val has = PluginStore.isInstalled(ctx, r.id)
                        BasicComponent(
                            title = r.name + if (has) "  · 已安装" else "",
                            summary = buildString {
                                append(r.summary.ifBlank { "v${r.version}" })
                                append(" · v").append(r.version)
                                if (r.author.isNotBlank()) append(" · ").append(r.author)
                                if (r.sizeKb > 0) append(" · ").append(r.sizeKb).append("KB")
                            },
                            // 已装的点一下直接进页面（界面类插件）；没装的点一下安装
                            onClick = {
                                if (has) {
                                    if (r.screen.isNotBlank()) onOpen(r.screen)
                                    else msg = "「${r.name}」已安装，在上面启用"
                                } else {
                                    msg = "正在安装「${r.name}」…"
                                    PluginStore.install(ctx, r) { ok, tip ->
                                        msg = tip
                                        ver++
                                    }
                                }
                            }
                        )
                    }
                }
            }

            item { SmallTitle("获取插件") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(
                        title = "安装示例插件",
                        summary = "屏幕常亮 · 省电模式（内置，无需联网）",
                        onClick = {
                            val n = PluginManager.installSamples(ctx)
                            ver++
                            msg = "已安装 $n 个示例插件"
                        }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "从文件安装",
                        summary = "选一个 manifest.json 直接装进来",
                        onClick = { browsing = "plugin" }
                    )
                    HorizontalDivider()
                    // ★ 2026-12-05 需求：插件中心原来只有一句"manifest.json 的 actions：
                    //   settings / prop / shell"，等于没写 —— 看到这句还是不知道从哪下手。
                    //   现在给一整页说明（应用内可读，不用联网）。
                    BasicComponent(
                        title = "插件开发指南",
                        summary = "字段、示例、能做什么、注意事项",
                        onClick = { onOpen(R_PLUGIN_GUIDE) }
                    )
                }
            }
        }
        }   // PullToRefresh
        }   // Box(padding)
    }
}
