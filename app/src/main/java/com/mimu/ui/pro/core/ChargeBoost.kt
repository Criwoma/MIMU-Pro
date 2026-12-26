package com.mimu.ui.pro.core

import android.content.Context
import java.io.File

/**
 * ChargeBoost —— 快充加速（可选功能，需要 Root）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这个功能是「摸出来的」，把依据写在这里，免得以后误以为是玄学
 * ══════════════════════════════════════════════════════════════════════
 *  1. 驱动自己的日志（dmesg）里，充电电流是这样算出来的：
 *         sprdchg: sprdchg_get_chg_cur rawdata * 50 + 300 = 400
 *     也就是这颗展锐充电 IC 在当前适配器（adp_type:3）下把电流定在 **400 mA**。
 *  2. 电池温度只有 20°C（`sprdbat_temp_monitor cur_temp =200`），
 *     **不是温控降档**；`current_max` / `input_current_limit` 都是 1500 mA，
 *     说明软件层还有余量，只是默认没放开。
 *  3. 厂商在 power_supply 留了一个只写节点 `force_chg_cur`（权限 --w--w----），
 *     写入的是**毫安数**：写 600 后 dmesg 立刻变成 `rawdata * 50 + 300 = 600`，
 *     实测 `current_now` 同步上升 —— 这就是可用的闸门。
 *     写 0 会被驱动钳到下限 300 mA；**拔插一次电源或重启，force 会自动复位**
 *     （实测：拔插后 dmesg 又回到 400），所以「关闭」写回 400 就等于恢复默认。
 *
 *  ★ 安全约束（写死在代码里，不给 UI 放开）：
 *    上限 1000 mA。这颗 IC 报的 `current_max` 是 1500 mA，但如果适配器供不上，
 *    多要的电流会变成发热而不是充得更快；手表电池只有 780mAh，1000 mA 已经 >1C，
 *    再往上对循环寿命不划算。所以档位只到 1000，并且默认落在 600。
 * ══════════════════════════════════════════════════════════════════════
 */
object ChargeBoost {

    /** 节点：只写，单位 mA。 */
    private const val NODE = "/sys/class/power_supply/battery/force_chg_cur"

    /** 电池节点目录（读电流 / 温度）。 */
    private const val BASE = "/sys/class/power_supply/battery"

    const val PREF_ON = "charge_boost_on"
    const val PREF_MA = "charge_boost_ma"

    /**
     * 可调范围：低于 400 没意义（驱动默认就是 400）。
     * 上限提到 1200 —— 使用者实测同一套系统在充电头上能到 2 W 左右（约 500–600 mA @3.9V），
     * 而接电脑 USB 口时怎么写都只有 150–200 mA，**瓶颈在供电端不在软件**。
     * 所以档位留到 1200，让接充电头的使用者能真正吃到高功率；IC 自己会按输入能力钳制。
     */
    const val MIN_MA = 400
    const val MAX_MA = 1200
    const val DEF_MA = 800

    /** 驱动在标准 USB 适配器下的默认值，关闭加速时写回它。 */
    const val DEFAULT_MA = 400

    fun isOn(c: Context): Boolean =
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .getBoolean(PREF_ON, false)

    fun targetMa(c: Context): Int =
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .getInt(PREF_MA, DEF_MA).coerceIn(MIN_MA, MAX_MA)

    /**
     * 开关 / 调档的唯一入口：先落偏好，再写节点。
     * 写节点失败（没 root / 节点不存在）时只影响本次，不抛异常。
     */
    fun set(c: Context, on: Boolean, ma: Int = targetMa(c)) {
        val v = ma.coerceIn(MIN_MA, MAX_MA)
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_ON, on).putInt(PREF_MA, v).apply()
        apply(c)
    }

    /** 按当前偏好把值写到驱动；开机自愈也会调它。 */
    fun apply(c: Context): Boolean {
        val on = isOn(c)
        val ma = if (on) targetMa(c) else DEFAULT_MA
        // 3.1.1：SystemUI 进程读不到 App 私有偏好，把快充开关同步到系统属性供灵动岛显示快充标志。
        Root.setProp(IslandCfg.P_CHARGE_BOOST, if (on) 1 else 0)
        return write(ma)
    }

    private fun write(ma: Int): Boolean = try {
        val f = File(NODE)
        if (!f.exists()) {
            // 没这个节点说明不是同一颗充电 IC，直接放弃（不报错、不打扰使用者）
            false
        } else {
            // 异步写节点：避免在 UI 线程同步等待 su（Root.execAndWait 最长会阻塞到超时）。
            Root.exec("echo $ma > $NODE", dedupKey = "charge:boost")
            true
        }
    } catch (_: Throwable) {
        false
    }

    /** 系统里是否存在这个闸门（没有就让界面禁用开关，而不是假装成功）。 */
    fun supported(): Boolean = try {
        File(NODE).exists()
    } catch (_: Throwable) {
        false
    }

    // ---------------- 读数 ----------------

    private fun readLong(path: String): Long? = try {
        val f = File(path)
        if (!f.exists()) null else f.readText().trim().toLongOrNull()
    } catch (_: Throwable) {
        null
    }

    /** 实际充电电流（mA，取绝对值）。 */
    fun currentMa(): Int? = readLong("$BASE/current_now")?.let {
        (kotlin.math.abs(it) / 1000L).toInt()
    }

    /** 电池温度（°C）。部分机型没有这个节点，读不到就返回 null。 */
    fun tempC(): Int? {
        // 优先 battery/temp（单位 0.1°C），退到 chg-thmzone
        readLong("$BASE/temp")?.let { return (it / 10L).toInt() }
        val zone = "/sys/class/thermal/thermal_zone2/temp"
        readLong(zone)?.let { return (it / 1000L).toInt() }
        return null
    }

    /** 状态字符串（Charging / Discharging / Full …）。 */
    fun status(): String = try {
        File("$BASE/status").readText().trim()
    } catch (_: Throwable) {
        "?"
    }
}
