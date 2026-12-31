package com.mimu.ui.pro.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 功能目录 —— 三套界面**共用同一份清单**。
 *
 * 之前每套界面各写一份首页列表，结果手表版缺「系统伪装 / root 控制台 / 计时 / 手电筒 /
 * 投屏 / WebView」，功能看起来残缺。现在改成：
 *
 *   · 这里定义全部功能项与分类（唯一事实来源）；
 *   · MIMUX 用它渲染分组标题 + 卡片；
 *   · 手表版用它渲染「分类页 → 功能页」两级导航（一个分类一页、一个功能一页）；
 *   · AI 自绘版用它渲染分类网格 → 功能卡片。
 *
 * 加一个功能只改这里 + 各风格补一个页面，不会再出现「某个风格没这个功能」。
 */
data class Feature(
    /** 路由 key，与各风格 when(route) 分支一一对应。 */
    val route: String,
    val title: String,
    val summary: String,
    val icon: ImageVector
)

data class FeatureGroup(
    val key: String,
    val title: String,
    /**
     * 底栏用的短名（2 个字）。
     * 手表屏只有 368px 宽，5 个底栏项平均 70px，放不下「系统增强」这种四字名，
     * 所以分类名和底栏标签分开：title 给页面标题，short 给底栏。
     */
    val short: String,
    /** 分类页 / 分组标题下的一句话说明。 */
    val summary: String,
    val icon: ImageVector,
    /**
     * 这一格"点进去直接是什么页面"。
     *
     * ★ 市场只有一个入口，以前是"标签 → 一行「市场」→ 再点一次"两层，
     *   等于让人多点一次；把页面直接挂在这一格上，标签本身就是入口。
     *   为空的分类照旧走「分类页 → 功能列表」。
     */
    val direct: String? = null,
    val items: List<Feature>
)

object Catalog {

    // ── 系统增强：都是「跟系统较劲」的能力，放一起 ──
    private val SYSTEM = FeatureGroup(
        key = "sys",
        title = "系统增强",
        short = "系统",
        summary = "性能 · 快充 · 侧边栏 · 搜索 · 捷径",
        icon = Icons.Rounded.Bolt,
        items = listOf(
            // ★ 2026-12-19 需求：无障碍保活挪进「设置 → 实验性」（不再放系统增强）。
            // 2026-11-29：任意命令 + su 授权状态（之前 root 失败只能靠猜）
            Feature("root-console", "命令行", "执行系统命令 · 查看 Root 授权状态", Icons.Rounded.Build),
            Feature("perf", "性能选择", "三档性能模式 · 按需调节运行频率", Icons.Rounded.Bolt),
            // 可选功能：直接写充电 IC 的 force_chg_cur（需要 Root，不需要 Hook）
            Feature("chargeboost", "快充加速", "提升充电速度 · 需 Root 权限", Icons.Rounded.Bolt),
            // ★ 2026-11-28 需求：灵动岛已经稳定，从开发者选项**移出来**当正式功能。
            //   它本来就是这套 App 的招牌（「有通知就浮出来」），藏在开发者选项里没道理。
            Feature("island", "灵动岛", "苹果形态 · 实时模糊 · 有消息才弹出 · 相机指示灯", Icons.Rounded.Notifications),
            // ★ 2026-12-04 修复：这里原来还有一条 Feature("console", "root 控制台"),
            //   和上面的 root-console 是同一个东西 —— 列表里出现两行一模一样的入口，
            //   点进去也是同一页。已删掉重复项，只保留 root-console。
            Feature("sidebar", "侧边栏", "右侧边缘把手 · 双列快捷入口", Icons.Rounded.Menu),
            // ★ 2026-12-04 需求：无线投屏从「应用与投屏」搬进「系统增强」。
            //   那个分类删掉了 WebView 锁定与系统伪装之后只剩投屏一项，
            //   单独占一个底栏格子不划算；投屏本身就是"跟系统较劲"，归这里更顺。
            Feature("cast", "无线投屏", "在应用内搜索并连接设备", Icons.Rounded.Cast),
            // ★ 2026-12-31：系统设置搜索单独成为一个功能选项卡（页内只有开关），
            //   不再以一行开关的形式平铺在系统增强分类页顶部。
            Feature("settings-search", "系统设置搜索", "系统设置主页悬浮搜索入口 · 独立搜索页", Icons.Rounded.Search),
            // ★ 2026-12-31：设置捷径从「设置」移入「系统增强」，并重做界面与实用性。
            Feature("shortcut", "设置捷径", "把常用应用放到系统设置首页，直达不绕路", Icons.Rounded.Settings),
            // ★ 2026-12-19 需求：权限窗（全屏权限确认）曾挪到「系统增强」。
            // 2026-12-20：系统已原生拥有权限窗口，不再需要 MIMU 自绘权限窗；
            // 入口隐藏，PermissionDialogHook / PermSheetScreen 代码保留不删。
            // Feature("perm-sheet", "权限窗", "全屏权限确认界面 · 一键开启", Icons.Rounded.Visibility)
        )
    )

    // ── 应用与投屏：整组已移除（2026-12-04）──
    // ★ 需求：删掉「WebView 锁定」与「系统伪装」，剩下的「无线投屏」搬进系统增强。
    //   于是这个分类空了 —— 与其留一个空格子，不如把底栏还给其余四类。
    //   删掉的三个功能对应的路由与页面也一并清理了（见 AppRoot / SubScreens），
    //   不留"点了没反应"的死条目。
    //
    // ★ 2026-11-20 历史备注（已随本组删除而失效）：「市场」曾从这里撤下，
    //   只保留在开发者选项里；现在市场有自己的底栏入口。

    // ── 外观与动效 ──
    private val LOOK = FeatureGroup(
        key = "look",
        title = "外观与动效",
        short = "外观",
        summary = "风格 · 动效 · 护眼",
        icon = Icons.Rounded.Settings,
        items = listOf(
            Feature("appearance", "界面风格", "手表版 / AI 风格 / MIMUX", Icons.Rounded.Settings),
            Feature("eyecare", "护眼模式", "降低蓝光 · 柔和护眼", Icons.Rounded.Visibility),
            // ★ 2026-11-29 需求：加载态整体下线（含三环闸门与这个入口），
            //   不再对外暴露任何"启动加载"相关设置。
            // ★ 2026-11-28 需求：**iOS 动效整块下线**。
            //   那个 RRO 模块在新固件上会导致 system_server 反复崩溃（历史事故），
            //   代码和入口一起移除，不留"点了没反应"的死条目。
        )
    )

    // ── 日常工具：已按需求整组移除（2026-11-29），只留 root 控制台（在系统增强里）──
    // ★ 2026-11-29 按需求：整组「日常工具」删除（情绪/天气/计时/手电筒），
    //   只保留 root 控制台，并把它并进「系统增强」—— 它本来就是系统级工具，
    //   单独占一个底栏分类不划算（底栏从 5 格回到 4 格，每格更宽更好点）。
    // ── 设置：底栏的最后一格 ──
    // ★ 2026-11-20 需求的三件事：
    //   ① 「设置」从顶栏齿轮回归成底栏 tab（不再是藏在右上角的入口）；
    //   ② 「关于」和「诊断与测试」不能再各自独立成一页 —— 合并成「关于」一个入口，
    //      进去以后用可折叠的分类承载（默认全收起，点开哪类看哪类）；
    //   ③ 设置页本身 = 运行环境 + 外观 + 底栏 + 启动 + 关于，
    //      由 ui/AppRoot.kt 里的 SettingsScreen 直接渲染，不走 CategoryScreen。
    /**
     * 市场：底栏第五格（2026-11-29）。
     *
     * 为什么单独一格：「市场 / 主题」是两个会持续生长的东西，
     * 塞进「系统增强」里会被日常设置淹没。底栏多一格换来的直达，划算。
     */
    /**
     * 市场：底栏单独一格，点进去就是市场页本身（不是"一行入口再点一次"）。
     */
    private val MARKET = FeatureGroup(
        key = "market",
        title = "市场",
        short = "市场",
        summary = "应用 · 主题 · 用户上传",
        icon = Icons.Rounded.Link,
        direct = "market",
        items = emptyList()
    )

    private val SETTINGS = FeatureGroup(
        key = "settings",
        title = "设置",
        short = "设置",
        summary = "关于 · 设置向导 · 生效范围 · 更新 · 实验性",
        icon = Icons.Rounded.Settings,
        items = listOf(
            // 关于 + 诊断已经合成一页，不再拆成两个 Feature
            Feature("about", "关于", "版本 · 运行状态 · 致谢", Icons.Rounded.Info),
            // 2026-12-31 重做：设置向导v2，对外仍显示「设置向导」
            Feature("guide", "设置向导", "四步完成初始化与权限检查", Icons.Rounded.Info),
            // 2026-12-06：作用域说明（模块要进哪些进程、为什么）
            Feature("scope", "生效范围", "需要启用的系统组件 · 一键前往", Icons.Rounded.Info),
            // 2026-11-20 新增：GitHub Releases 更新检查
            Feature("update", "应用更新", "检查并安装最新版本", Icons.Rounded.Refresh),
            // ★ 2026-12-18：实验性功能收进独立入口 —— 步数改写从设置组挪进「实验性」子页。
            // ★ 2026-12-20：主题中心、动态壁纸一并收进「实验性」。
            Feature("experimental", "实验性", "尚未完善，可能不稳定", Icons.Rounded.Build),
        )
    )

    // ★ 2026-12-04：APPS 组已删（WebView 锁定 / 系统伪装移除，投屏并入系统增强）。
    // ★ 2026-12-06：市场保留独立一格，但那一格里不再放"市场"这个条目 ——
    //   点标签直接进市场页（见 FeatureGroup.direct），少一次跳转。
    //   底栏仍是四格：系统 / 外观 / 市场 / 设置。
    val groups: List<FeatureGroup> = listOf(SYSTEM, LOOK, MARKET, SETTINGS)

    /** 扁平的全部功能项（AI 版网格 / 搜索用）。 */
    val all: List<Feature> = groups.flatMap { it.items }

    fun group(key: String): FeatureGroup? = groups.firstOrNull { it.key == key }

    fun find(route: String): Feature? = all.firstOrNull { it.route == route }

    /**
     * 二级页的标题。
     *
     * ★ 为什么不把这些也塞进 [groups]：它们不是首页直达的入口（例如主题制作器，
     *   要从主题中心再进一层），塞进清单会让首页多出几个"点了还要再点"的卡片。
     *   但顶栏必须能写出名字 —— 之前三套界面的顶栏对这几个路由都兜底成「功能」，
     *   一眼看上去像串页了。
     */
    private val SUB_TITLES = mapOf(
        "theme-center" to "主题中心",
        "theme-maker" to "主题制作器",
        // ★ 2026-12-18：实验性及其内部的步数改写不在首页分组里，这里补上顶栏标题。
        "experimental" to "实验性",
        "walk-steps" to "步数同步"
    )

    /** 顶栏标题：分类页用分类名，功能页用功能名，二级页用 [SUB_TITLES]。 */
    fun titleOf(route: String): String {
        if (route.isEmpty()) return "MIMU Pro"
        if (route.startsWith(CAT_PREFIX)) {
            return group(route.removePrefix(CAT_PREFIX))?.title ?: "功能"
        }
        return find(route)?.title ?: SUB_TITLES[route] ?: "功能"
    }

    /** 分类页的路由前缀：cat:sys / cat:apps ... */
    const val CAT_PREFIX = "cat:"

    fun catRoute(key: String) = CAT_PREFIX + key
}
