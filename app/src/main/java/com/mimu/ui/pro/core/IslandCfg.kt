package com.mimu.ui.pro.core

/**
 * IslandCfg —— MIMU Pro(App 进程) 与 IslandHook(SystemUI 进程) 之间的唯一契约。
 *
 * 为什么要走 SystemProperties 而不是 SharedPreferences / Settings：
 *   · SystemUI 是 uid 1000，读不到 /data/data/com.mimu.ui.pro 的私有目录；
 *   · Settings.System 需要 WRITE_SETTINGS 授权，模块侧还要额外申请；
 *   · SystemProperties 由 root 用 resetprop 写入，SystemUI 用隐藏 API 读，
 *     这条链路在本项目里已经由 LaunchAnimHook 验证过可用。
 *   · persist.* 属性开机保留，且 Hook 每次刷新都重读 —— 调完滑块**立即生效**，
 *     不需要重启 SystemUI。
 *
 * ★ 本类不允许引用任何 Compose / MainActivity / Root 类型：
 *   它会被 SystemUI 进程在 zygote fork 之后装载，静态初始化碰 Android UI 类
 *   会直接把状态栏带崩（历史事故）。这里只有字符串常量和纯 Kotlin 数据类。
 */
object IslandCfg {

    const val P_ON = "persist.mimupro.island_on"
    const val P_MAX = "persist.mimupro.island_max"
    const val P_ITEM = "persist.mimupro.island_item"
    const val P_PEEK = "persist.mimupro.island_peek"
    const val P_MARGIN = "persist.mimupro.island_margin"
    const val P_TEXT = "persist.mimupro.island_text"
    const val P_TIMEOUT = "persist.mimupro.island_timeout"
    const val P_IGNORE_SYS = "persist.mimupro.island_ignore_sys"
    const val P_MEDIA = "persist.mimupro.island_media"
    const val P_ACTIONS = "persist.mimupro.island_actions"
    const val P_PROGRESS = "persist.mimupro.island_progress"
    // ── 2026-11-28 新增：宽度 / 透明度 / 自定义背景 ──
    const val P_WIDTH = "persist.mimupro.island_width"
    const val P_ALPHA = "persist.mimupro.island_alpha"
    const val P_BG_ON = "persist.mimupro.island_bg_on"
    const val P_BG_MODE = "persist.mimupro.island_bg_mode"
    const val P_BG_PATH = "persist.mimupro.island_bg_path"
    // ── 2026-11-29：应用在前台时，不在岛上显示它的通知 ──
    const val P_HIDE_FG = "persist.mimupro.island_hide_fg"
    // ── 2026-11-29：展开态的卡片高度**单独一个值**，不再和收起态共用 ──
    const val P_ITEM_X = "persist.mimupro.island_item_x"
    /** 无操作自动隐藏：秒，0 = 不自动隐藏。默认 30。 */
    const val P_AUTO_HIDE = "persist.mimupro.island_auto_hide"
    /** 3.1.1：快充加速开关（ChargeBoost 写入，SystemUI 灵动岛读取，充电时显示快充标志）。 */
    const val P_CHARGE_BOOST = "persist.mimupro.charge_boost"
    /** 3.1.1：当前性能档位（PerfEngine 写入，灵动岛读取 3/4 时启用电流异常监测）。 */
    const val P_PERF_MODE = "persist.mimupro.perf_mode"
    /** 2027-01-01：激进模式安全提醒总开关（1=开启，0=关闭；关闭后不再弹任何故障提醒）。 */
    const val P_PERF_ALERT = "persist.mimupro.perf_alert"
    /** 2027-01-01：灵动岛浅色主题（独立开关，默认关）。 */
    const val P_LIGHT = "persist.mimupro.island_light"
    /** 2027-01-01：灵动岛青音液态玻璃（独立开关，默认关；开启后覆盖深色/浅色材质）。 */
    const val P_QYIN = "persist.mimupro.island_qyin"
    /** 2027-01-01：应用排除列表（逗号分隔；SystemUI 读不到 App 私有目录，落共享文件）。 */
    const val P_EXCLUDE = "persist.mimupro.island_exclude"
    const val EXCLUDE_FILE = "/data/local/tmp/mimu_island_exclude.txt"

    const val DEF_ON = 1
    const val DEF_MAX = 3
    /** 卡片高度是原来小卡片(46dp)的两倍 —— 使用者明确要求「做成两倍大」。 */
    const val DEF_ITEM = 92        // dp —— 收起态
    /**
     * 展开态卡片高度（dp）。
     *
     * ★ 为什么必须独立：收起态是"一眼扫过"的胶囊，92dp 刚好；
     *   展开后要放歌名 + 歌手 + 进度条 + 三个播放键，92dp 塞不下 ——
     *   之前两者共用一个值，结果展开后内容被压扁，控件几乎看不见。
     */
    // ★ 实测：132dp 仍然装不下媒体卡（封面 46 + 标题 + 歌手 + 进度 + 三个播放键），
    //   卡片底部把控件整行裁掉了。164dp 才够；上限放宽到 240 给大字号留余量。
    const val DEF_ITEM_X = 164
    const val DEF_AUTO_HIDE = 30
    const val MIN_AUTO_HIDE = 5
    const val MAX_AUTO_HIDE = 120
    const val MIN_ITEM_X = 110
    const val MAX_ITEM_X = 240
    /** 堆叠时下面每张卡片露出来的高度，越大越像扇形牌堆。 */
    const val DEF_PEEK = 14        // dp
    const val DEF_MARGIN = 40      // dp —— 收起态左右各留 40dp（实测这个宽度最舒服，别再收窄）
    const val DEF_TEXT = 15        // sp
    /** 普通通知在灵动岛里停留 5 秒后自动消失。 */
    const val DEF_TIMEOUT = 5      // 秒
    /** 忽略 USB 调试 / 开发者选项 / Vector 状态这类系统常驻提示。 */
    const val DEF_IGNORE_SYS = 1
    /** 媒体大卡片（封面 / 歌名 / 播放暂停 / 切歌）—— 接网易云手表版的 MediaSession。 */
    const val DEF_MEDIA = 1
    /** 普通通知卡上直接放通知自带的快捷操作按钮。 */
    const val DEF_ACTIONS = 1
    /** 媒体卡片的播放进度条。 */
    const val DEF_PROGRESS = 1

    const val MIN_MAX = 1
    const val MAX_MAX = 6
    const val MIN_ITEM = 40
    const val MAX_ITEM = 180
    const val MIN_PEEK = 4
    const val MAX_PEEK = 36
    const val MIN_MARGIN = 0
    const val MAX_MARGIN = 80
    const val MIN_TEXT = 10
    const val MAX_TEXT = 22
    const val MIN_TIMEOUT = 2
    const val MAX_TIMEOUT = 30

    /** 卡片宽度（dp）。0 = 自动（按左右 margin 算），>0 = 固定宽度。 */
    const val DEF_WIDTH = 0
    const val MIN_WIDTH = 200
    const val MAX_WIDTH = 368

    /** 整体不透明度（%）。100 = 完全不透；越低越"透"到背后内容。 */
    const val DEF_ALPHA = 100
    const val MIN_ALPHA = 40
    const val MAX_ALPHA = 100

    const val DEF_BG_ON = 0

    /**
     * 自定义背景的三种呈现：
     *   0 不透明  —— 背景图完全盖住，文字压在上面（最清楚）
     *   1 半透明  —— 背景图 + 暗色蒙版，能隐约看到桌面（最"灵动"）
     *   2 纯背景  —— 只用背景图，不带暗色蒙版（图亮时字可能看不清，使用者自选）
     */
    const val DEF_BG_MODE = 1
    /** 默认开启：正在使用对应应用时，不在岛上重复显示它自己的通知/媒体。 */
    const val DEF_HIDE_FG = 1
    const val DEF_LIGHT = 0
    const val DEF_QYIN = 0
    const val MIN_BG_MODE = 0
    const val MAX_BG_MODE = 2

    /**
     * 背景图落盘位置：SystemUI 是 system uid，读不到 App 私有目录，所以放在共享位置。
     *
     * ★ 2026-12-04 修复「自定义背景选了没反应」：
     *   文件一直在这儿（权限 644、ls 看得见），可 SystemUI 就是打不开 ——
     *   因为 `/data/local/tmp` 的默认标签是 `shell_data_file`，只有 shell 域能读。
     *
     *   试过改放 `/data/system/`，但那个目录 root 也写不进去（SELinux 拒绝），
     *   所以正解是**留在原地、把文件标签改成 `system_data_file`**：
     *   SystemUI 属于 system 域，读这个标签天经地义。
     *   写入时由 [com.mimu.ui.pro.ui.IslandBg.importImage] 负责 chcon。
     */
    const val BG_FILE = "/data/local/tmp/mimu_island_bg.png"

    /** 旧版本残留路径（与 [BG_FILE] 相同，保留常量是为了清理逻辑读起来清楚）。 */
    const val BG_FILE_LEGACY = "/data/local/tmp/mimu_island_bg.png"

    /** SystemUI 能读的 SELinux 标签。 */
    const val BG_SE_LABEL = "u:object_r:system_data_file:s0"

    /** SystemUI 侧读取的运行时配置（全部保持原始单位，渲染时才转 px）。 */
    data class Style(
        val on: Boolean,
        val max: Int,
        val itemDp: Int,
        val peekDp: Int,
        val marginDp: Int,
        val         textSp: Int,
        val timeoutSec: Int,
        val ignoreSys: Boolean,
        val media: Boolean,
        val actions: Boolean,
        val progress: Boolean,
        // ── 2026-11-28 新增：宽度 / 透明度 / 自定义背景 ──
        val widthDp: Int = 0,
        val alphaPct: Int = 100,
        val bgOn: Boolean = false,
        val bgMode: Int = 1,
        val bgPath: String = BG_FILE,
        val hideFg: Boolean = false,
        val itemExpDp: Int = DEF_ITEM_X,
        val autoHideSec: Int = DEF_AUTO_HIDE,
        val light: Boolean = false,
        val qyinGlass: Boolean = false,
        val excluded: Set<String> = emptySet()
    )

    /** 反射拿隐藏 API，任何失败都回落到默认值，绝不抛给宿主进程。 */
    fun getProp(key: String, def: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, def) as? String)?.takeIf { it.isNotEmpty() } ?: def
    } catch (_: Throwable) {
        def
    }

    private fun intProp(key: String, def: Int, lo: Int, hi: Int): Int =
        getProp(key, def.toString()).toIntOrNull()?.coerceIn(lo, hi) ?: def

    fun readStyle(): Style = Style(
        on = intProp(P_ON, DEF_ON, 0, 1) == 1,
        max = intProp(P_MAX, DEF_MAX, MIN_MAX, MAX_MAX),
        itemDp = intProp(P_ITEM, DEF_ITEM, MIN_ITEM, MAX_ITEM),
        peekDp = intProp(P_PEEK, DEF_PEEK, MIN_PEEK, MAX_PEEK),
        marginDp = intProp(P_MARGIN, DEF_MARGIN, MIN_MARGIN, MAX_MARGIN),
        textSp = intProp(P_TEXT, DEF_TEXT, MIN_TEXT, MAX_TEXT),
        timeoutSec = intProp(P_TIMEOUT, DEF_TIMEOUT, MIN_TIMEOUT, MAX_TIMEOUT),
        ignoreSys = intProp(P_IGNORE_SYS, DEF_IGNORE_SYS, 0, 1) == 1,
        media = intProp(P_MEDIA, DEF_MEDIA, 0, 1) == 1,
        actions = intProp(P_ACTIONS, DEF_ACTIONS, 0, 1) == 1,
        progress = intProp(P_PROGRESS, DEF_PROGRESS, 0, 1) == 1,
        widthDp = intProp(P_WIDTH, DEF_WIDTH, 0, MAX_WIDTH),
        alphaPct = intProp(P_ALPHA, DEF_ALPHA, MIN_ALPHA, MAX_ALPHA),
        bgOn = intProp(P_BG_ON, DEF_BG_ON, 0, 1) == 1,
        bgMode = intProp(P_BG_MODE, DEF_BG_MODE, MIN_BG_MODE, MAX_BG_MODE),
        bgPath = getProp(P_BG_PATH, BG_FILE),
        hideFg = intProp(P_HIDE_FG, DEF_HIDE_FG, 0, 1) == 1,
        itemExpDp = intProp(P_ITEM_X, DEF_ITEM_X, MIN_ITEM_X, MAX_ITEM_X),
        // 0 是合法值（永不自动隐藏），所以下限单独处理
        autoHideSec = intProp(P_AUTO_HIDE, DEF_AUTO_HIDE, 0, MAX_AUTO_HIDE),
        light = intProp(P_LIGHT, DEF_LIGHT, 0, 1) == 1,
        qyinGlass = intProp(P_QYIN, DEF_QYIN, 0, 1) == 1,
        excluded = readExcluded()
    )

    /** 应用排除列表：优先读共享文件（无属性长度限制），再合并短属性。 */
    private fun readExcluded(): Set<String> = try {
        val sb = StringBuilder()
        val f = java.io.File(EXCLUDE_FILE)
        if (f.canRead()) sb.append(f.readText())
        val p = getProp(P_EXCLUDE, "")
        if (p.isNotEmpty()) sb.append('\n').append(p.replace(',', '\n'))
        sb.split('\n', ',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.indexOf('/') < 0 && it != "." && it != ".." }
            .toSet()
    } catch (_: Throwable) {
        emptySet()
    }
}
