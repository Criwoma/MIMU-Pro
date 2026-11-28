package com.mimu.ui.pro.core

/**
 * A11yCfg —— 无障碍守护的配置契约（App 进程与 system_server 共享）。
 *
 * ★ 为什么用 SystemProperties 而不是 SharedPreferences：
 *   App 侧写、system_server 侧读，两条进程没有共享的 SharedPreferences
 *   （模块的 provider 在 App 进程里，system_server 读不到实时值）。
 *   persist.* 属性由 init 持久化，重启后仍在，且反射读取零依赖。
 *
 * ★ 这个文件会被 R8 处理，但字段值是字符串常量、被 hook 侧按属性名读，
 *   所以 proguard-rules.pro 里对 core.IslandCfg 那种 keep 这里也要有。
 */
object A11yCfg {

    /** 总开关：1 守护，0 完全不干预（hook 仍在，但第一时间 return）。 */
    const val P_ON = "persist.mimupro.a11y_guard"

    /** 守护轮询间隔（毫秒），给 UI 一个可调值。 */
    const val P_INTERVAL = "persist.mimupro.a11y_interval"

    /**
     * 是否启用**轮询保活**。默认 0（关闭）。
     *
     * ★ 2026-11-15 变更：原来的做法是每 2.5 秒读一次设置、发现被清就写回（保活）。
     *   用户要求「不要保活」—— 现在默认只保留**同步写拦截**：系统一清就被当场挡回，
     *   不需要定时轮询。这个开关留着做兜底（某些 ROM 清空不走 NameValueTable）。
     */
    const val P_KEEPALIVE = "persist.mimupro.a11y_keepalive"

    const val DEF_ON = 1
    const val MIN_INTERVAL = 1000
    const val MAX_INTERVAL = 15000
    const val DEF_INTERVAL = 2500

    /** system_server 侧落盘的快照 / 抓取记录（App 用 root 读）。 */
    const val F_SNAPSHOT = "/data/system/mimu_a11y_snapshot.txt"
    const val F_TRACE = "/data/system/mimu_a11y_trace.txt"

    /**
     * 守护心跳（约 30 秒写一次，内容是「时间 + 轮次 + 快照状态」）。
     * 用来回答「守护还活着吗」：文件不更新 = 守护线程没了；
     * 文件在更新但设置照样被清 = 守护在跑但没拦住。两种情况排查方向完全不同。
     */
    const val F_HEARTBEAT = "/data/system/mimu_a11y_heartbeat.txt"

    /** 无障碍相关的两个 Settings.Secure key。 */
    const val K_SERVICES = "enabled_accessibility_services"
    const val K_ENABLED = "accessibility_enabled"

    /** 属性没写过时 SystemProperties.get 返回空串，不能把空串当成"关"。 */
    fun isOn(v: String?): Boolean = when (v) {
        null, "" -> DEF_ON == 1
        else -> v == "1"
    }
}
