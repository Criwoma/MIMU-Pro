package com.mimu.ui.pro.core

/**
 * Credits —— 全项目第三方开源组件与开发辅助模型的唯一数据源。
 *
 * 两套界面（手表适配版 / MIMUX）都从这里读，避免两处各写一份、越改越不一致。
 *
 * ★ 统计口径：只列本项目真实用到 / 构建链真实经过 / 运行时真实依赖的项；
 *   镜像源、设备 ROM 本身这类"服务或环境"不混入开源组件计数。
 * ★ AI 模型单独一组，属于开发辅助，不是 APK 依赖，也不随包分发。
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
    /** 是否计入「第三方开源组件」总数（AI 模型不计入）。 */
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
        "Haze" to "https://github.com/chrisbanes/haze",
        "Jetpack Compose" to "https://github.com/androidx/androidx",
        "AndroidX AppCompat" to "https://github.com/androidx/androidx",
        "AndroidX Activity" to "https://github.com/androidx/androidx",
        "AndroidX Lifecycle / SavedState" to "https://github.com/androidx/androidx",
        "Material Icons Extended" to "https://github.com/google/material-design-icons",
        "Kotlin Standard Library" to "https://github.com/JetBrains/kotlin",
        "kotlinx-coroutines" to "https://github.com/Kotlin/kotlinx.coroutines",
        "AOSP · Android 8.1 framework" to "https://github.com/aosp-mirror/platform_frameworks_base",
        "AOSP · frameworks/av/wifi-display" to "https://github.com/aosp-mirror/platform_frameworks_av"
    )

    /** 先查表；表里没有就看说明里有没有现成的 github.com/owner/repo。 */
    fun repoOf(name: String, detail: String): String {
        REPOS[name]?.let { return it }
        val m = Regex("github\\.com/([\\w.-]+/[\\w.-]+)").find(detail) ?: return ""
        return "https://github.com/" + m.groupValues[1].removeSuffix(".")
    }


    // ── 界面与运行时（编译期 / 运行期 Kotlin & Compose 依赖） ──
    private val runtime = CreditGroup(
        title = "界面与运行时库",
        note = "打进 APK 或被编译期直接引用的库",
        items = listOf(
            // ★ 2026-11-21 灵动通知重做时的设计参考，按需求列出来
            Credit(
                "Apple iPhone 灵动通知（Dynamic Island）",
                "窄胶囊 + 次要活动圆 + 弹簧展开的交互范式",
                "设计参考"
            ),
            Credit(
                "miuix for Compose",
                "top.yukonga.miuix.kmp:miuix-android 0.8.8\nMIMUX 那套界面的视觉语言来源：配色、圆角、组件",
                "Apache-2.0"
            ),
            // ★ 2026-11-29：这一版引入了毛玻璃库，按 Apache-2.0 必须列出来。
            // ★ 2026-11-29：这一轮新用到的东西，一并列入致谢
            Credit(
                "AndroidX AppCompat",
                "androidx.appcompat:appcompat 1.6.1\n管理端上传器（独立包）的界面基座",
                "Apache-2.0"
            ),
            Credit(
                "Cloudflare Workers",
                "后台口令校验与设备黑名单（服务端运行时）",
                "服务"
            ),
            Credit(
                "GitHub REST API",
                "发行版检查、市场清单、用户上传",
                "服务"
            ),
            Credit(
                "Haze",
                "dev.chrisbanes.haze:haze 1.6.10\n玻璃材质的模糊层实现；系统不支持实时模糊时自动降级为半透明合成",
                "Apache-2.0"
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
                "协程与 Flow：实时状态轮询、天气刷新、root 命令异步化",
                "Apache-2.0"
            ),
            Credit(
                "Android SDK Platform 37",
                "android.jar（compileSdk 37，compileOnly）\nframework API 与 org.json 等平台类",
                "Apache-2.0"
            )
        )
    )



    // ── 平台与参考项目 ──
    private val references = CreditGroup(
        title = "平台与参考项目",
        note = "实现路线与字段含义的参考来源",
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
            ),
            Credit(
                "Android SDK 公开样例与 AOSP 工具源码",
                "adb / cmd package compile / dumpsys 输出格式与调试方法",
                "Apache-2.0"
            )
        )
    )

    // ── 设计参考（非代码依赖，不计入开源组件数） ──
    private val design = CreditGroup(
        title = "设计参考",
        note = "非代码依赖，仅作为视觉与动效的设计依据",
        items = listOf(
            Credit(
                "Apple HIG · Designing Fluid Interfaces",
                "弹簧、速度交接、可中断性、ease-out、材质与纵深；保留的 iOS 动效语言的设计依据",
                "设计文档 · 非代码"
            ),
            Credit(
                "watchOS HIG / Wear OS Design",
                "纯黑 OLED 底、44pt 行高、单列垂直滚动、5.2% 侧边距、48dp 触控目标；手表适配版的尺寸与配色依据",
                "设计文档 · 非代码"
            ),
            // ★ 2026-11-29：主题制作器 / 内置文件浏览器 / 网页主题编辑器
            //   都是本项目自研（没有套用第三方文件管理器或主题编辑器代码），
            //   这里作为"自己写的模块"记录一笔，方便后来者知道它们从哪来。
            Credit(
                "MIMU 自研 · 主题制作器 / 文件浏览器 / 网页主题编辑器",
                "theme_maker 插件、FileBrowserScreen；" +
                        "配色校验规则与 .mimu-theme 打包逻辑同源（ThemeCenter）",
                "本项目自研"
            )
        ),
        openSource = false
    )

    // ── 开发期使用过的 AI 模型 ──
    // ★ 2026-11-14 需求：这里只写模型名字，不写「谁干了什么」这类过程描述，
    //   也不再出现具体厂商/版本代称（原来那条整条删掉）。
    private val ai = CreditGroup(
        title = "辅助模型",
        note = "开发期的代码生成与排错辅助；不是 APK 依赖，不随包分发",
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

    val groups: List<CreditGroup> = listOf(runtime, references, design)

    /** 真实计入的第三方开源组件 / 工具数量（不含设计参考与 AI 模型）。 */
    val openSourceCount: Int = groups.filter { it.openSource }.sumOf { it.items.size }

    /** 只数真正的模型；末尾的「子代理」条目单独列出，不冒充模型。 */
    val aiModelCount: Int = ai.items.count { it.license == "模型服务" }

    val designCount: Int = design.items.size
}
