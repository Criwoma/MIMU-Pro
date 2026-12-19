plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.mimu.ui.pro"
    // ★ 2026-12-12：API 37 之后官方开始出次版本平台包（37.0 / 37.1 / 37.2），
    //   只写主号会落到 37.0。新版界面库要求 37.2，所以次版本号单独给出来。
    compileSdk = 37
    compileSdkMinor = 2
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.mimu.ui.pro"
        minSdk = 25
        targetSdk = 36
        // ★ 2026-11-28 Beta2：
        //   · 5 个大功能（开发者选项浮层 / 关于页按风格拆分 / 手表版与 AI 版
        //     三风格齐全 / AI 版整块明暗色板 / 补齐两条丢失的路由）
        //   · 10 个修复（进不去开发者选项、均衡档频率算错、AI 浅色只换背景、
        //     AI 底栏浅色失形、外观页文案自相矛盾、底栏透字、浅色下低对比度灰、
        //     关于页旧机型名与框架名、界面文案里的技术栈词、AI 底栏贴底裁切）
        //   按铁律 1（5 个大功能或 10 个修复）达标，从 Beta1 升到 Beta2。
        // ★ 2026-11-29 Beta2.2：
        //   使用者明确要求「不要迭代这么快」——这一轮是小版本推进，不是大版本：
        //     · 新能力：设置页搜索（仅首页注入）、毛玻璃接入开源库、
        //       更新检查读全量发行版、灵动岛尺寸/透明度/背景、官网与控制台数据驱动
        //     · 修复：更新永远显示旧版本、岛展开卡顿、搜索框重复注入
        //   命名规则：只有**大功能**才进位到 Beta3；这类修正走 Beta2.x。
        //   versionCode 仍然 +1（安装器靠它判断升级，跟名字无关）。
        // ★ 2026-11-29 Beta2.2.1：
        //   按使用者定的规则「没有大功能就在 Beta2.2 后面再加一位」——
        //   这次只是把版本比较抽成独立组件（core/Version.kt）并修 2.10 vs 2.1 的判定，
        //   属于修正，不进位到 Beta2.3，更不能跳到 Beta3。
        // ★ 2026-11-29 Beta2.4：主题中心 / 插件入口 / 用户上传仓库
        //   版本规则（使用者定）：**只有修 bug 走末位 +1；其余一律升第二位/第一位**。
        //   本版新增应用图标、第一屏改版、侧边栏整体搬到系统界面进程 —— 属于功能级，
        //   所以从 2.2.x 升到 2.3。
        //
        // ★★★ 2026-12-04 Beta3 —— 版本号规则整体重定，以上规则全部作废 ★★★
        //
        //   出了什么问题：
        //     11-29 单日从 Beta2 一路涨到 Beta2.10，一天之内出现 23 个版本号；
        //     中间还有 2.2.5 → 2.25.1 → 2.25.5 → 又退回 2.3 的错乱（笔误 + 回退）；
        //     GitHub 上堆了 15 个发行版全在 Beta2.x，versionCode 也跳号（13→15、17→19…）。
        //   根因：旧规则把「每一次提交」都当成「一个新版本」，改个图标就发一版。
        //
        //   新规则（攒量发版，使用者 2026-12-04 选定）：
        //     · versionName 只在【发版】时变；日常开发只涨 versionCode
        //       （安装器判断升级看的是 versionCode，跟名字无关）
        //     · 攒够【3 个新功能】或【8 个 bug 修复】才发一版，minor 位 +1
        //     · 单个 bug 修复【不再单独升号】，未发布的修复一律并入下一批
        //     · 已发布的版本必须热修时，才临时用 Beta3.1 这种号，下次发版归并
        //     · major 位只在架构级调整 / 对外阶段变化时 +1
        //
        //   本版直接定 Beta3（而不是 Beta2.11）：2.x 已经产生 15 个发行版且编号混乱，
        //   这批又新增了主题包导入导出、主题制作器、插件仓库、文件浏览器、Root 控制台
        //   共 5 个功能，满足「3 个新功能」的发版门槛，就此收口重开 3.x。
        // ★ 2026-12-05 第五批（仍属 Beta3，versionName 不变）：
        //   毛玻璃总开关修到真的生效、侧边栏＋改成就地弹应用列表、侧边栏启动加动效、
        //   上传插件/上传应用修到能用、插件开发指南。
        //   （市场清单最后落在**公开**仓库 MIMU-Market，客户端直连 raw 读取，
        //     不经任何中转服务 —— 原先这里写的「私有仓库中转」是中途方案，已作废。）
        //   Beta3 至今**从未发布过**，这批改动并入 Beta3，所以只涨 versionCode。
        // ★ 2026-12-05 第六批（仍属 Beta3，versionName 不变）：
        //   全部是缺陷修复，无新功能：su 真超时、侧边栏列表双源打架、面板窗口吃不
        //   到面板外的点击、下载分段不校验长度、主题包临时文件早删、多处主线程 IO。
        //   修复数已过 8 条门槛，但 Beta3 本身还没发过，所以仍并入 Beta3，只涨 versionCode。
        // ★ 2026-12-05 第七批（仍属 Beta3，versionName 不变）：
        //   侧边栏「加了应用却看不到」的根因（面板缓存复用前不核对内容）、
        //   图标改为直接拖动排序（去掉长按三选项菜单）、投稿改走仓库 Issue 表单
        //   （不再需要 Cloudflare Worker 那套自建服务）。
        //   Beta3 仍未发布，继续并入，只涨 versionCode。
        // ★ 2026-12-05 第七批补充（仍属 Beta3）：
        //   设置页勾选应用后又被旧数据覆盖回去（setApps 写完之后又按属性里的旧值同步了一遍）。
        //   同一个 versionCode 不能对应两份不同的包，所以继续 +1。
        // ★ 2026-12-05 第八批（仍属 Beta3）：
        //   侧边栏整体重写（数据只剩一份属性、面板不缓存、拖动排序）；
        //   设置捷径改成一行一个开关；MIMUX 按钮统一为主色（原先全是次要灰）；
        //   开发者选项接入与其它页面一致的转场（原先只有淡入淡出，很生硬）。
        //   versionCode 继续 +1。
        // ★ 2026-12-05 起改规矩：**一批只涨一次，别一天涨十几个号**。
        //   之前每改一点就 +1，一天从 29 涨到 36，设备上留了一串没人分得清的号。
        //   现在：一批改动只占一个号，发版前不再动；同一批里再改内容就覆盖这一版。
        // ★ 2026-12-05 第九批（仍属 Beta3）：
        //   侧边栏面板收窄职责 —— 只显示与启动，加号/拖动/移除全部撤掉，
        //   管理统一回应用内「设置 → 侧边栏」（一行一个开关）；
        //   按钮文字颜色改为跟随 ButtonColors（禁用态也跟着变浅）。
        //   侧边栏开关状态改为以属性为准（用户看到过"开关开着却没把手"）。
        // ★ 2026-12-05 收口：versionCode 定为 30，**一批只占一个号**。
        //   之前一路 29 → 36，一天十几个号，设备上留了一串没人分得清的版本，
        //   那是"每改一次就 +1"的惯性，不是节奏。
        //   现在：只在发版时动；同一批里再改内容就覆盖这一版，不再+1。
        // ★ 2026-12-05 收口（bug 修复轮）：版本名按语义化走，修复版用 3.0.X。
        //   versionCode 与名字一一对应（3.0.1 → 301），只在这一批开始时确定一次。
        // ★ 2026-12-06 第十批：内部版本号回到"每版 +1"的计法。
        //   上一个正式版是 34；3.0.1 那轮曾改成语义编码 301，实际用起来两头别扭 ——
        //   装机验证时一旦装过更大的号就再也装不回去，而且和版本名对不上。
        //   所以恢复计数：35 → 36 → 37，发版时 +1，同一批内改内容不重复加。
        //   版本名这一轮不涨（仍 3.0.1），下一轮统一决定。
        // ★ 2026-12-11 修复轮（3.0.1 → 3.0.2）：设置进程冷启动要等十几秒。
        //   根因是**装机用的验证包没开 R8**，dex 51MB，设置进程每次冷启动都要把
        //   整个模块 dex 挂进自己的 ClassLoader；换成 R8 包后 dex 只剩 4MB。
        //   同批还做了 hook 按进程裁剪（设置进程从装 13 组降到 4 组）。
        //   修复版按语义化走末位，所以 versionName 进 3.0.2。
        // ★ 2026-12-12 第二批（仍属 3.0.2，版本名不变）：
        //   ① 清理未使用的 import 与死代码；
        //   ② 插件系统整条链路移出仓库（入口早就撤了，界面与运行时无人调用）；
        //   ③ 权限询问窗改为本应用的无障碍服务接管，不再注入系统权限页；
        //   ④ 审核台的「通过 / 下载」按钮宽度塌陷导致点不动，已修；下载不再依赖 root。
        // ★ 2026-12-12 第三批（仍属 3.0.2，版本名不变）：
        //   界面库升到 0.9 线（模块拆分为 miuix-ui / miuix-preference，编译目标提到 37.2），
        //   同时清掉界面上残留的框架专有名。这批只动依赖与文案，功能不变。
        //   3.0.2 至今没有正式发行，这批并入同一版，只涨 versionCode。
        // ★ 2026-12-18 大改动轮（版本号直接升到 3.0.8）：
        //   关于页去诊断化、致谢只保留真实开源仓库、使用向导视觉化重写、
        //   启动 Root 闸门弹窗、启动/向导自动检测权限并拉起系统授权窗口。
        // ★ 2026-12-18：3.0.8 尚未对外发布，与随后的向导浮空化、移除自带字体、官网改版
        //   合并成同一版对外，版本名提到 3.0.9，versionCode 同步 +1。
        // ★ 2026-12-19 大更新：市场迁 Cloudflare Pages、投稿去链接、设置整理、
        //   灵动岛全新重写（苹果形态 + 毛玻璃实时模糊 + 行为开关）、权限窗改 Hook 自绘、
        //   无障碍保活移入实验性。版本名提到 3.1.0，versionCode 同步 +1。
        versionCode = 41
        versionName = "3.1.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // KSP 生成的 xposed_init 要打进 assets（legacy 入口 / API 100 回落用）
    sourceSets["main"].assets.srcDir("$buildDir/generated/ksp/main/resources")
    // ★ libxposed API 101 现代入口的三件套，必须作为 Java resources 打进 APK
    sourceSets["main"].resources.srcDir("src/main/resources")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // ★ 2026-11-20 低内存调优：**关掉 release 构建的 lint**。
    //   为什么关：
    //     · `lintVitalAnalyzeRelease` 会 fork 一个**独立 JVM**，默认堆就能到 1~2G，
    //       是「构建时吃 2.8G」里最不划算的一块 —— 它只是静态检查，
    //       在我们这种「一天构建十几次」的节奏里，收益远小于它吃掉的内存。
    //     · 这台机器内存本来就紧，构建时整机卡顿主要就是它 + 并行 worker。
    //   需要 lint 的时候单独跑 `gradle :app:lintRelease` 即可，不用每次装配都跑。
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.kotlin_module",
            "META-INF/LICENSE*", "META-INF/NOTICE*"
        )
    }

    buildTypes {
        release {
            // ★ 必须开：LSPosed 在每个被注入进程里都会加载模块 dex，
            //   未混淆时 dex 42MB，实测冷启动被拖到 21 秒、开机直接 start timeout。
            // ★ 2026-12-06：加一个 -PnoMinify 开关。
            //   这台机器只有 7.7GB 内存，R8 一跑就因物理内存不足被系统杀掉
            //   （JVM 日志：insufficient memory / mmap failed）。
            //   装机自测用 -PnoMinify 出包；**正式发版必须带 R8**，别把这个开关当成默认值。
            //
            // ★★ 2026-12-11 实测补充（这条最要紧，别再看漏）：
            //   开着 -PnoMinify 出的包 **dex 是 51MB**（三个 dex，material-icons-extended
            //   的 2132 个图标全在里头），R8 之后只有 **4MB**（缩小 92%）。
            //   装上那个 51MB 的包，每次冷启设置 / 桌面都要把它整个挂进目标进程，
            //   使用者看到的就是「点设置要等十几秒」。
            //   所以：**-PnoMinify 只能用来编译自测（看界面、跑逻辑），
            //   绝不能留在设备上**；装机验证一律用带 R8 的包。
            //   一眼判断：产物 APK 超过 6MB 就是没开 R8，别装。
            isMinifyEnabled = !project.hasProperty("noMinify")
            if (project.hasProperty("noMinify")) {
                logger.warn(
                    "⚠️  -PnoMinify 已启用：产出的是未混淆包，dex 约 51MB。" +
                            "只可用于编译自测，**不要装机**（会让设置/桌面冷启动慢十几秒）。"
                )
            }
            isShrinkResources = false   // 资源名要留给 getIdentifier("ic_launcher") 查
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

kotlin {
    // 工具链 21，字节码目标钉回 17，与 compileOptions 对齐
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // ★ 2026-12-12：Miuix 升到 0.9 线。
    //   0.9 起拆了模块：通用控件在 miuix-ui，带列表行的偏好组件在 miuix-preference
    //   （原来的 SuperSwitch / SuperArrow 搬到这里并改了名），旧坐标 miuix-android 停在 0.8.8。
    //   选 0.9.5-rc06：当前最新发布。它要求 compileSdk 37.2，平台包已装上；
    //   
    //   minSdk 仍是 24，这块表是 API 27，够用。
    implementation("top.yukonga.miuix.kmp:miuix-ui:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-preference:0.9.5-rc06")
    // ★ 2026-11-29 需求「毛玻璃直接用别人开源做好的库」：
    //   Haze 是 Compose 圈里做得最完整的毛玻璃库（Chris Banes 维护）。
    //   ★ 注意：真模糊走 RenderEffect，**要求 API 31+**；这块表是 API 27，
    //     Haze 会自动降级成"半透明 + 着色"（和我们现在手写的一层玻璃等价）。
    //     所以引入它是为了"新设备/新系统上直接就是真模糊"，老设备观感不变。
    implementation("dev.chrisbanes.haze:haze:1.6.10")
    implementation("androidx.activity:activity-ktx:1.9.3")
    // 情绪测量页要在 Compose 里请求 BODY_SENSORS（rememberLauncherForActivityResult）
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material:material-icons-extended:1.7.6")
    // 手表版：官方 Wear Compose（ScalingLazyColumn / Chip / ToggleChip）
    implementation("androidx.wear.compose:compose-material:1.7.1")
    // ★ 2026-11-28 需求「按钮和返回键都用 MD3 官方规范」：
    //   material3 是 Wear 的新一代组件库（Card / Button / IconButton / SwitchButton / Slider），
    //   形状、按压变形、无障碍语义都由官方实现，别再手拼。
    implementation("androidx.wear.compose:compose-material3:1.7.1")

    // YukiHookAPI：只用来生成 legacy assets/xposed_init 入口
    implementation("com.highcapable.yukihookapi:api:1.2.1")
    ksp("com.highcapable.yukihookapi:ksp-xposed:1.2.1")

    // legacy API（rovo89 / XposedBridge）：API 100 回落引擎 + 老框架兼容层
    compileOnly("de.robv.android.xposed:api:82")

    // ★ libxposed API 101：现代入口 MimuXposedModule + Engine101。
    //   必须 compileOnly —— 运行时由 LSPosed 2.x 提供，打进 APK 会与框架类冲突。
    //   官方 Maven 有 101.0.0 / 101.0.1 / 102.0.0，这里钉 101.0.1（target=101）。
    compileOnly("io.github.libxposed:api:101.0.1")
}
