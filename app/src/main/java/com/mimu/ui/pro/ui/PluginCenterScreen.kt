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
    // ★ 2026-11-29：**应用内直接安装插件** —— 选一个 manifest.json 就装进去，
    //   不用再去网页上传/下载。真实插件包里 manifest 与资源放同一目录即可。
    val pickPlugin = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val n = PluginManager.installFromUri(ctx, uri)
        ver++
        msg = if (n == null) "安装失败：manifest 解析不出来"
        else "已安装：$n"
    }

    // ★ 2026-12-04 需求：支持上传 APP。
    //   这里的"上传"= 从本机选一个 APK 交给系统安装器（不是传到云端仓库）——
    //   插件与应用的安装在这个 App 里都是本机行为，不需要账号也不需要网络。
    //   Android 7+ 禁止 file:// 直传，所以先落一份到 cacheDir，再用 FileProvider 出 URI。
    val pickApk = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            val tmp = java.io.File(ctx.cacheDir, "upload_app.apk")
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                tmp.outputStream().use { outs -> ins.copyTo(outs) }
            } ?: return@runCatching false
            val share = androidx.core.content.FileProvider.getUriForFile(
                ctx, "${ctx.packageName}.fileprovider", tmp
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
                        onClick = { pickPlugin.launch("*/*") }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "上传应用",
                        summary = "选一个 APK，交给系统安装器",
                        onClick = { pickApk.launch("*/*") }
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
                        onClick = { pickPlugin.launch("application/json") }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "插件格式说明",
                        summary = "manifest.json 的 actions：settings / prop / shell",
                        onClick = {
                            msg = "示例：{\"type\":\"settings\",\"ns\":\"system\"," +
                                    "\"key\":\"screen_off_timeout\",\"value\":\"2147483647\"}"
                        }
                    )
                }
            }
        }
        }   // PullToRefresh
        }   // Box(padding)
    }
}
