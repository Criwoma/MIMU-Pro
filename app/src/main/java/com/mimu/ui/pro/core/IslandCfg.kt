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

    const val DEF_ON = 1
    const val DEF_MAX = 3
    /** 卡片高度是原来小卡片(46dp)的两倍 —— 用户明确要求「做成两倍大」。 */
    const val DEF_ITEM = 92        // dp
    /** 堆叠时下面每张卡片露出来的高度，越大越像扇形牌堆。 */
    const val DEF_PEEK = 14        // dp
    const val DEF_MARGIN = 40      // dp —— 收起态左右各留 40dp（用户：就这个宽度，别再收窄）
    const val DEF_TEXT = 15        // sp
    /** 普通通知在灵动通知里停留 5 秒后自动消失。 */
    const val DEF_TIMEOUT = 5      // 秒
    /** 忽略 USB 调试 / 开发者选项 / LSPosed 状态这类系统常驻提示。 */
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
        val progress: Boolean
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
        progress = intProp(P_PROGRESS, DEF_PROGRESS, 0, 1) == 1
    )
}
