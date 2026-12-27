package com.mimu.ui.pro.core

/**
 * Credits —— 全项目第三方**开源仓库**的唯一数据源（三套界面的关于页都从这里读）。
 *
 * ★ 2026-12-18 收口口径：
 *   关于页的「开源致谢」只列**真实开源仓库**（有仓库地址、有开源许可证、确实被本项目
 *   用到或参考过代码/实现）。以下三类一律不列：
 *     · 设计参考 / 设计文档（Apple HIG、watchOS HIG 之类根本不是开源项目）；
 *     · 本项目自研模块（自己写的不算「第三方开源」）；
 *     · 在线服务（Cloudflare Workers、GitHub REST API 这类是服务，不是开源仓库）。
 *   列错会让使用者以为这些也是开源项目，比漏列更糟。
 * ★ AI 模型单独一组，属于开发辅助，不是 APK 依赖，也不随包分发，不进入展示分组。
 */
data class Credit(val name: String, val detail: String, val license: String) {
    /**
     * 对应的 GitHub 仓库地址；没有就返回空串。
     *
     * 关于页据此决定这一条能不能点开 —— 像 AOSP、AndroidX 这种一个名字背后
     * 是一整个仓库组的，统一指到它的主仓库，比"点了没反应"好。
     */
    val repoUrl: String get() = Credits.repoOf(name, detail)
}

data class CreditGroup(
    val title: String,
    val note: String,
    val items: List<Credit>,
    /** 是否计入「开源仓库」总数（AI 模型等不计入）。 */
    val openSource: Boolean = true
)

object Credits {

    /**
     * 名称 → 仓库地址。
     *
     * 只写"能确定是哪一个仓库"的项；找不到的宁可留空不显示箭头，
     * 也不猜一个地址出来 —— 点开是 404 比不能点更差。
     */
    private val REPOS = mapOf(
        "miuix for Compose" to "https://github.com/miuix-kotlin-multiplatform/miuix",
        "Jetpack Compose" to "https://github.com/androidx/androidx",
        "AndroidX AppCompat" to "https://github.com/androidx/androidx",
        "AndroidX Activity" to "https://github.com/androidx/androidx",
        "AndroidX Lifecycle / SavedState" to "https://github.com/androidx/androidx",
        "Material Icons Extended" to "https://github.com/google/material-design-icons",
        "Kotlin Standard Library" to "https://github.com/JetBrains/kotlin",
        "kotlinx-coroutines" to "https://github.com/Kotlin/kotlinx.coroutines",
        "Wear Compose" to "https://github.com/androidx/androidx",
        "YukiHookAPI" to "https://github.com/HighCapable/YukiHookAPI",
        "XposedBridge API" to "https://github.com/rovo89/XposedBridge",
        "libxposed API" to "https://github.com/libxposed/api",
        "AOSP · Android 8.1 framework" to "https://github.com/aosp-mirror/platform_frameworks_base",
        "AOSP · frameworks/av/wifi-display" to "https://github.com/aosp-mirror/platform_frameworks_av",
        "Flux Mirror" to "https://github.com/infiniteflux/Flux_Mirror",
        "青音液态玻璃" to "https://github.com/Qyin24/qyin-liquid-glass"
    )

    /** 先查表；表里没有就看说明里有没有现成的 github.com/owner/repo。 */
    fun repoOf(name: String, detail: String): String {
        REPOS[name]?.let { return it }
        val m = Regex("github\\.com/([\\w.-]+/[\\w.-]+)").find(detail) ?: return ""
        return "https://github.com/" + m.groupValues[1].removeSuffix(".")
    }


    // ── 界面与运行时（编译期 / 运行期真实依赖的开源库） ──
    private val runtime = CreditGroup(
        title = "界面与运行时库",
        note = "编译期或运行期直接引用的开源仓库",
        items = listOf(
            Credit(
                "miuix for Compose",
                // ★ 2026-12-18 更正：界面库已升到 0.9 线（拆成 miuix-ui / miuix-preference），
                //   旧说明里还写着 0.8.8 的 miuix-android 坐标，与当前依赖不符。
                "top.yukonga.miuix.kmp:miuix-ui / miuix-preference 0.9.5-rc06\nMIMUX 那套界面的视觉语言来源：配色、圆角、组件",
                "Apache-2.0"
            ),
            Credit(
                "AndroidX AppCompat",
                "androidx.appcompat:appcompat 1.6.1\n兼容包基座（管理端上传器的界面依赖）",
                "Apache-2.0"
            ),
            Credit(
                "青音液态玻璃",
                "github.com/Qyin24/qyin-liquid-glass\nQyin Liquid Glass 3.0.1（Android core：GlassLens / GlassStyle / GlassShader / GlassMotion）\nSystemUI 控制中心与通知栏的液态玻璃折射网格、轮廓光影与动态背景接入；直接复用其源码",
                "MIT"
            ),
            Credit(
                "Jetpack Compose",
                "androidx.compose.*（foundation / runtime / animation / ui）\n声明式 UI 运行时与动画框架，两套界面共同底座",
                "Apache-2.0"
            ),
            Credit(
                "AndroidX Activity",
                "androidx.activity:activity-ktx 1.9.3\nComponentActivity：ComposeView 的 Lifecycle 宿主",
                "Apache-2.0"
            ),
            Credit(
                "AndroidX Lifecycle / SavedState",
                "activity-ktx 的传递依赖：LifecycleOwner、ViewModelStoreOwner、SavedStateRegistryOwner",
                "Apache-2.0"
            ),
            Credit(
                "Material Icons Extended",
                "androidx.compose.material:material-icons-extended 1.7.6\n界面矢量图标来源",
                "Apache-2.0"
            ),
            Credit(
                "Kotlin Standard Library",
                "org.jetbrains.kotlin:kotlin-stdlib 2.4.21\n语言运行时",
                "Apache-2.0"
            ),
            Credit(
                "kotlinx-coroutines",
                "协程与 Flow：实时状态轮询、天气刷新、Root 命令异步化",
                "Apache-2.0"
            ),
            Credit(
                "Wear Compose",
                "androidx.wear.compose:compose-material / compose-material3 1.7.1\n手表版界面组件（ScalingLazyColumn / Chip / ToggleChip / Card / Button / Slider）",
                "Apache-2.0"
            ),
            Credit(
                "YukiHookAPI",
                "com.highcapable.yukihookapi:api 1.2.1\nXposed 模块入口生成与 Hook 封装（ksp-xposed 1.2.1 生成 assets/xposed_init）",
                "Apache-2.0"
            ),
            Credit(
                "XposedBridge API",
                "de.robv.android.xposed:api 82（compileOnly）\n旧版 Xposed / LSPosed 兼容入口的编译期 API，运行时由框架提供",
                "Apache-2.0"
            ),
            Credit(
                "libxposed API",
                "io.github.libxposed:api 101.0.1（compileOnly）\n现代 libxposed API 101 入口（MimuXposedModule / Engine101）的编译期 API",
                "Apache-2.0"
            )
        )
    )

    // ── 开源参考项目（有仓库、有许可证的参考实现） ──
    private val references = CreditGroup(
        title = "参考开源项目",
        note = "实现路线与字段含义参考过的开源仓库（仅借鉴思路，未直接复用其代码）",
        items = listOf(
            Credit(
                "AOSP · Android 8.1 framework",
                "StatusBar / NotificationData / WindowManager / WifiDisplayStatus 等隐藏 API 的行为依据",
                "Apache-2.0"
            ),
            Credit(
                "AOSP · frameworks/av/wifi-display",
                "WFD 协议栈（RTSP / RTP / HDCP）与 WifiDisplayStatus 字段含义",
                "Apache-2.0"
            ),
            Credit(
                "Flux Mirror",
                "github.com/infiniteflux/Flux_Mirror\nMiracast 路线参考：反射读状态、连接交给系统。仅借鉴思路，未复用其代码",
                "GPL-3.0"
            )
        )
    )

    // ── 开发期使用过的 AI 模型（仅内部记录，不在关于页展示） ──
    // ★ 2026-11-14 需求：这里只写模型名字，不写「谁干了什么」这类过程描述，
    //   也不再出现具体厂商/版本代称（原来那条整条删掉）。
    private val ai = CreditGroup(
        title = "辅助模型",
        note = "开发期的代码生成与排错辅助；不属于安装包依赖，不随包分发",
        items = listOf(
            Credit("DeepSeek-V4.1-Flash", "", "模型服务"),
            Credit("GLM-5.3-Flash", "", "模型服务"),
            Credit("Xiaomi MiMo-V2.6-Pro", "", "模型服务"),
            Credit("Space-Bunny", "", "模型服务"),
            Credit("MiniMax-M3.1-Flash", "", "模型服务"),
            // ★ 2026-11-27 需求补录：开发期间也用过腾讯混元
            Credit("腾讯混元 3（Hunyuan 3）", "", "模型服务"),
            Credit("腾讯混元 4（Hunyuan 4）", "", "模型服务")
        ),
        openSource = false
    )

    /**
     * 关于页展示的分组。
     * ★ 2026-12-18：设计参考（Apple HIG / watchOS HIG）与自研模块已移除 ——
     *   用户明确指出它们不是开源项目，不能混进「开源致谢」。
     */
    val groups: List<CreditGroup> = listOf(runtime, references)

    /** 真实计入的第三方开源仓库数量（不含 AI 模型）。 */
    val openSourceCount: Int = groups.filter { it.openSource }.sumOf { it.items.size }

    /** 只数真正的模型；末尾的「子代理」条目单独列出，不冒充模型。 */
    val aiModelCount: Int = ai.items.count { it.license == "模型服务" }
}
