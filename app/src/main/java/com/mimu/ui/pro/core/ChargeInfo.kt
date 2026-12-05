package com.mimu.ui.pro.core

/**
 * ChargeInfo —— 充电 / 电池实时读数（只读，不改功率）。
 *
 * ★ 上一版为什么「没用」：
 *   读的是 `/sys/class/power_supply/battery/adjust_cur_max` —— 这个节点在这台机器上
 *   **恒为 420**（展锐充电 IC 自己维护，使用者态写不动、读也读不出变化），
 *   于是界面永远显示「1.8 W · 420 mA」，换充电器也不会变。
 *   （写 430/450/500/800 全被忽略，chg_end_cur 只影响充满判定 —— 都试过。）
 *
 * ★ 现在读真实值：
 *   current_now（µA，实际充/放电流，负数=放电）、voltage_now（µV）、
 *   capacity（%）、status（Charging/Discharging/Full）。
 *   功率按「电压 × 电流」算，充放电都看得出来，换线换头立刻有区别。
 *
 * ★ 为什么要 root：power_supply 这些节点对普通应用是 Permission denied（SELinux）。
 */
object ChargeInfo {

    data class State(
        val ma: Int,          // 实际电流，负数是放电
        val volts: Float,     // 电池电压（V）
        val watts: Float,     // 功率（W），放电为负
        val capacity: Int,    // 电量 %
        val status: String    // Charging / Discharging / Full / Not charging
    ) {
        val charging: Boolean
            get() = status.equals("Charging", true) || status.equals("Full", true)
    }

    /** 读一次；失败（无 root / 节点缺失）返回 null。 */
    fun read(): State? {
        val raw = Root.execAndWait(
            "B=/sys/class/power_supply/battery;" +
                    "echo -n \"\$(cat \$B/current_now 2>/dev/null)|\";" +
                    "echo -n \"\$(cat \$B/voltage_now 2>/dev/null)|\";" +
                    "echo -n \"\$(cat \$B/capacity 2>/dev/null)|\";" +
                    "cat \$B/status 2>/dev/null"
        ).trim()

        val p = raw.split('|')
        if (p.size < 4) return null

        val ua = p[0].trim().toLongOrNull() ?: return null
        val uv = p[1].trim().toLongOrNull() ?: return null
        val cap = p[2].trim().toIntOrNull() ?: 0
        val status = p[3].trim().ifEmpty { "?" }
        if (uv <= 0L) return null

        val ma = (ua / 1000L).toInt()          // µA → mA
        val v = uv / 1_000_000f
        val w = v * ma / 1000f                 // V × A

        return State(ma, v, w, cap, status)
    }

    /** 一行给人看的文案，例如「充电 0.5 W · 122 mA · 4.38 V · 96%」。 */
    fun line(s: State?): String {
        // ★ 2026-11-28：读不到就返回空串。原来返回"电池信息不可读"，
        //   和状态卡新加的 BatteryManager 电量行重复，卡片上看着像出错。
        if (s == null) return ""
        val head = when {
            s.status.equals("Full", true) -> "已充满"
            s.charging -> "充电"
            else -> "放电"
        }
        // ★ 2026-12-04 精简：只保留功率。
        //   电流/电压/电量三个数挤在一行，14sp 之下已经要换行；
        //   而使用者真正关心的只有"现在充得多快"（功率），
        //   电压和电流是排障指标，需要时看诊断日志即可。
        return String.format(
            java.util.Locale.US,
            "%s %.1f W",
            head, kotlin.math.abs(s.watts)
        )
    }
}
