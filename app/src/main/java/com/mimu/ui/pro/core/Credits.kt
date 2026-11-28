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
data class Credit(val name: String, val detail: String, val license: String)

data class CreditGroup(
    val title: String,
    val note: String,
    val items: List<Credit>,
    /** 是否计入「第三方开源组件」总数（AI 模型不计入）。 */
    val openSource: Boolean = true
)

object Credits {

    // ── 界面与运行时（编译期 / 运行期 Kotlin & Compose 依赖） ──
    private val runtime = CreditGroup(
        title = "界面与运行时库",
        note = "打进 APK 或被编译期直接引用的库",
        items = listOf(
            // ★ 2026-11-21 灵动通知重做时的设计参考，按用户要求列出来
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

    // ── Hook 与模块框架 ──
    private val hook = CreditGroup(
        title = "Hook 与模块框架",
        note = "LSPosed 模块入口、Hook API 与运行时框架",
        items = listOf(
            Credit(
                "YukiHookAPI · api",
                "com.highcapable.yukihookapi:api 1.2.1\nKotlin Xposed 框架，负责模块入口与生命周期",
                "Apache-2.0"
            ),
            Credit(
                "YukiHookAPI · ksp-xposed",
                "com.highcapable.yukihookapi:ksp-xposed 1.2.1\nKSP 生成 assets/xposed_init 的 legacy 入口类",
                "Apache-2.0"
            ),
            Credit(
                "Xposed API 82",
                "de.robv.android.xposed:api:82（compileOnly）\nrovo89 legacy 兼容层，API 100 回落引擎",
                "Apache-2.0"
            ),
            Credit(
                "libxposed API 101",
                "io.github.libxposed:api:101.0.1（compileOnly）\n现代入口 MimuXposedModule + 责任链 Hook",
                "Apache-2.0"
            ),
            Credit(
                "XposedBridge",
                "rovo89 Xposed 的运行时桥接层，由框架注入，不打进 APK",
                "Apache-2.0"
            ),
            Credit(
                "LSPosed",
                "zygisk_lsposed：模块加载、作用域与注入的运行时框架",
                "GPL-3.0"
            ),
            Credit(
                "Magisk / KernelSU",
                "root 与 resetprop：系统属性、性能档位、模块注册的运行时基础",
                "GPL-3.0"
            )
        )
    )

    // ── 编译与构建工具链 ──
    private val toolchain = CreditGroup(
        title = "编译与构建工具链",
        note = "从源码到已签名 APK 完整经过的工具（含构建脚本用到的命令行工具）",
        items = listOf(
            Credit("Gradle", "9.8.2 · Kotlin DSL 构建系统", "Apache-2.0"),
            Credit(
                "Android Gradle Plugin",
                "com.android.application 9.4.1\ncompileSdk 37 / minSdk 24 / R8 minify / 资源合并",
                "Apache-2.0"
            ),
            Credit(
                "Kotlin Gradle Plugin",
                "org.jetbrains.kotlin.plugin.compose 2.4.21\njvmToolchain 21 → jvmTarget 17",
                "Apache-2.0"
            ),
            Credit("Compose Compiler", "2.4.21 · Compose 编译器插件", "Apache-2.0"),
            Credit(
                "KSP",
                "com.google.devtools.ksp 2.3.12\n注解处理，生成 Hook 入口与 xposed_init",
                "Apache-2.0"
            ),
            Credit("R8 / D8", "AGP 内置：代码压缩、混淆、dex 化", "BSD-3-Clause"),
            Credit("AAPT2", "Android SDK Build Tools 36.0.0 · 资源编译与链接", "Apache-2.0"),
            Credit(
                "apksigner / zipalign",
                "Android SDK Build Tools 36.0.0 · APK 签名与对齐",
                "Apache-2.0"
            ),
            Credit("Android SDK Build Tools", "36.0.0 · 打包工具集", "Apache-2.0"),
            Credit("ADB / platform-tools", "安装、logcat、screencap、pull/push 验证链路", "Apache-2.0"),
            Credit(
                "OpenJDK 21",
                "D:/DevTools/jdk/jdk-21 · Gradle / Kotlin / apksigner 的 JVM",
                "GPL-2.0 with Classpath Exception"
            ),
            Credit(
                "proguard-android-optimize.txt",
                "AGP 附带的默认 R8 规则，与本项目 proguard-rules.pro 合并",
                "Apache-2.0"
            ),
            Credit(
                "Git for Windows / MSYS2",
                "构建与注册脚本的 shell 环境（bash / cygpath / coreutils）",
                "GPL-2.0 / GPL-3.0"
            ),
            Credit(
                "Python 3 + sqlite3",
                "scripts/register-lsposed.sh 里读写 modules_config.db",
                "PSF License / Public Domain"
            ),
            Credit("GNU coreutils / sed / grep / awk", "构建与设备脚本中的文本处理", "GPL-3.0")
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
                "libxposed/api · Javadoc / LSPosed Wiki",
                "API 101 入口规范、HookBuilder 责任链、module.prop 格式的权威说明",
                "Apache-2.0"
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
            )
        ),
        openSource = false
    )

    // ── 开发期使用过的 AI 模型 ──
    // ★ 2026-11-14 用户要求：这里只写模型名字，不写「谁干了什么」这类过程描述，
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
            // ★ 2026-11-27 用户要求补录：开发期间也用过腾讯混元
            Credit("腾讯混元 3（Hunyuan 3）", "", "模型服务"),
            Credit("腾讯混元 4（Hunyuan 4）", "", "模型服务")
        ),
        openSource = false
    )

    val groups: List<CreditGroup> = listOf(runtime, hook, toolchain, references, design, ai)

    /** 真实计入的第三方开源组件 / 工具数量（不含设计参考与 AI 模型）。 */
    val openSourceCount: Int = groups.filter { it.openSource }.sumOf { it.items.size }

    /** 只数真正的模型；末尾的「子代理」条目单独列出，不冒充模型。 */
    val aiModelCount: Int = ai.items.count { it.license == "模型服务" }

    val designCount: Int = design.items.size
}
