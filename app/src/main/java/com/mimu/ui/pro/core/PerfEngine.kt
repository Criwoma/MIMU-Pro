package com.mimu.ui.pro.core

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.FileReader

/**
 * PerfEngine —— 性能模式。
 *
 * 三档当前配置（与下面 apply() 的实现一一对应）：
 *   0 省电  interactive · 四核在线 · top-app/foreground 0-3、background 0-1、system-background 0-2 · 上限 1.1GHz
 *   1 均衡  interactive · 四核在线 · cpuset 同省电 · 上限 1.3GHz
 *   2 性能  interactive · 四核在线 · 所有 cpuset 0-3 · 上限 1.6GHz（硬件天花板），
 *            hispeed_freq 1.4GHz + 短驻留，按负载升降、不钉频
 *
 * 性能档不用 performance governor：它会把频率钉死在最高频、四核持续满载，
 * 这台机器电池 780mAh、充电输入约 420mA，满载功耗高于输入 → 电压跌落 → 保护关机。
 *
 * 频率档位以设备实测为准：768/900/1100/1300/1400/1500/1600 MHz，
 * 写不在表里的值（例如 1000000）会被内核取整到相邻档，反而不可控。
 * 1.1GHz / 1.3GHz 都在表内（1100000 / 1300000）。
 *
 * 写入通过 root 直接改 sysfs / dev/cpuset，一次性拼成一段 sh 执行，
 * 避免十几次 su 往返。
 */
object PerfEngine {

    const val MODE_POWERSAVE = 0
    const val MODE_BALANCED = 1
    const val MODE_PERF = 2

    // ★ 对外一律用规范的档位名（2026-11-14 用户要求去掉「1.1G」这类口语写法）
    val MODE_NAME = arrayOf("节能", "均衡", "高性能")
    // ★ 频率以 2026-11-08 实测为准：cpuinfo_max_freq 四核全是 1600000，
    //   scaling_available_frequencies = 768/900/1100/1300/1400/1500/1600 MHz。
    //   性能档上限即硬件天花板 1.6GHz；1.1GHz / 1.3GHz 都在表内。
    //
    // ★ 省电档的教训（2026-11-08 卡死事故）：
    //   原来省电档把 top-app 限到 **0-1 两核 + 1.1GHz**，界面卡住、输入分发超时。
    //   卡死的根因是核数不是频率：现在四核仍全部在线、前台 0-3，只把
    //   background 限到 0-1；上限按 2026-11-12 的要求设为 1.1GHz。
    /**
     * 档位说明。
     *
     * ★ 2026-11-21 用户要求：**按设备实际最高频率自适应**，不能写死 1.1/1.3/1.6。
     *   原先这三行是照着本机（8541E，1.6GHz）抄的常量，换一台 1.4GHz 的表
     *   就会显示成"上限 1.3 GHz"实际却顶到 1.4，用户完全没法判断。
     *   现在改成 getter：每次读都按 cpuinfo_max_freq 现算，文案永远和真实硬件一致。
     *   调用方（MIMUX / 手表版 / AI 版一共 5 处）都用 MODE_DESC[i]，不用改。
     */
    val MODE_DESC: Array<String>
        get() {
            val max = hwMaxFreq()
            return arrayOf(
                "CPU 上限 ${ghz(ecoFreq(max))} · 前台四核 · 后台限 2 核",
                "CPU 上限 ${ghz(balFreq(max))} · 前台四核 · 后台限 2 核",
                "CPU 峰值 ${ghz(max)} · interactive 动态调频"
            )
        }

    /**
     * 硬件最高频（Hz）。
     *
     * 读不到（老内核没有 cpuinfo_max_freq）时退回 scaling_available_frequencies
     * 的最大值；再读不到才用 1.6GHz 兜底 —— 那是本机历史值，属于最后的安全网。
     */
    private fun hwMaxFreq(): Long {
        readFile(SYS_CPU + "cpu0/cpufreq/cpuinfo_max_freq").trim()
            .toLongOrNull()?.takeIf { it > 100_000 }?.let { return it }

        val avail = readFile(SYS_CPU + "cpu0/cpufreq/scaling_available_frequencies")
        avail.split(' ', '\n')
            .mapNotNull { it.trim().toLongOrNull() }
            .maxOrNull()?.takeIf { it > 100_000 }?.let { return it }

        return 1_600_000L
    }

    /**
     * 节能档 = 峰值 69%（1.6G→1.1G，1.4G→0.97→1.0G）。
     *
     * ★ 2026-11-28 修正：原来是**向下取整**到 100MHz ——
     *   1.6GHz × 81%（均衡档）= 1296000，直接整除 100000 得 1200000，
     *   界面就写成「上限 1.2 GHz」，而实际写进内核的也是 1.2G：
     *   比设计的 1.3G 少了整整一档，性能和文案一起错。
     *   现在改成**四舍五入**到最近的 100MHz（1296000 → 1.3G），
     *   文案与写入值仍然同一个来源，不会再出现"说的和做的不一样"。
     */
    private fun ecoFreq(max: Long): Long = roundTo100Mhz(max * 69 / 100)

    /** 均衡档 = 峰值 81%（1.6G→1.3G，1.4G→1.1G）。 */
    private fun balFreq(max: Long): Long = roundTo100Mhz(max * 81 / 100)

    /** 取到最近的 100MHz 档位（本机可用档位是 768/900/1100/1300/1400/1500/1600）。 */
    private fun roundTo100Mhz(f: Long): Long = (f + 50_000) / 100_000 * 100_000

    /** 频率 → "1.6 GHz" / "900 MHz" 这种人读的写法。 */
    private fun ghz(f: Long): String =
        if (f >= 1_000_000) String.format(java.util.Locale.US, "%.1f GHz", f / 1_000_000f)
        else "${f / 1000} MHz"

    private const val SYS_CPU = "/sys/devices/system/cpu/"
    private const val STATE_FILE = "/data/local/tmp/mimupro.state"
    private const val PREF = "mimu_perf"
    private const val KEY_MODE = "mode"

    // ---------------- 读 ----------------

    /** 当前档位：优先读 SharedPreferences，没存过再看 governor 是否 performance。 */
    fun readMode(c: Context): Int {
        val saved = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getInt(KEY_MODE, -1)
        if (saved in 0..2) return saved

        val gov = readFile(SYS_CPU + "cpu0/cpufreq/scaling_governor").trim()
        return if (gov == "performance") MODE_PERF else MODE_BALANCED
    }

    /** 实时主频（GHz，两位小数）。 */
    fun currentFreqGhz(): String {
        val raw = readFile(SYS_CPU + "cpu0/cpufreq/scaling_cur_freq").trim()
        val khz = raw.toLongOrNull() ?: return "--"
        return String.format(java.util.Locale.US, "%.2f", khz / 1_000_000f)
    }

    /** 在线核心数。 */
    fun onlineCores(): Int {
        var n = 0
        for (i in 0..3) {
            val v = readFile("${SYS_CPU}cpu$i/online").trim()
            if (v.isEmpty() || v == "1") n++   // cpu0 没有 online 节点，恒为在线
        }
        return n
    }

    /**
     * 当前 SoC 温度（摄氏度）。
     *
     * 从 /sys/class/thermal 里挑 type 含 cpu/soc/ap/tsens/gpu 的 zone，取最高值。
     * 部分 ROM 对普通应用不给读权限，读不到就返回 null（界面按「不显示」处理）。
     */
    fun cpuTemp(): Float? {
        val zones = File("/sys/class/thermal").listFiles() ?: return null
        var best: Float? = null
        for (z in zones) {
            if (!z.name.startsWith("thermal_zone")) continue
            val type = readFile(z.path + "/type").lowercase()
            if (!(type.contains("cpu") || type.contains("soc") || type.contains("ap") ||
                        type.contains("tsens") || type.contains("gpu"))) continue
            val raw = readFile(z.path + "/temp").toFloatOrNull() ?: continue
            val c = if (raw > 1_000f) raw / 1_000f else raw
            if (c > 0f && c < 150f && (best == null || c > best)) best = c
        }
        return best
    }

    /** 当前上限频率（GHz，两位小数）；被 SELinux 挡住时返回 "--"。 */
    fun maxFreqGhz(): String {
        val raw = readFile(SYS_CPU + "cpu0/cpufreq/scaling_max_freq").trim()
        val khz = raw.toLongOrNull() ?: return "--"
        return String.format(java.util.Locale.US, "%.2f", khz / 1_000_000f)
    }

    // ---------------- 写 ----------------

    fun apply(mode: Int, c: Context) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putInt(KEY_MODE, mode).apply()

        val sb = StringBuilder()
        sb.append("echo ").append(mode).append(" > ").append(STATE_FILE).append('\n')
        sb.append("chmod 644 ").append(STATE_FILE).append('\n')

        when (mode) {
            MODE_POWERSAVE -> {
                // 前台全核（卡死的根因就是这里原来只给 2 核），只掐后台
                sb.append(onlineAll())
                sb.append(cpuset("top-app", "0-3"))
                sb.append(cpuset("foreground", "0-3"))
                sb.append(cpuset("background", "0-1"))
                sb.append(cpuset("system-background", "0-2"))
                sb.append(govAll("interactive"))
                sb.append(maxFreqAll(ecoFreq(hwMaxFreq()).toString()))
            }

            MODE_PERF -> {
                sb.append(onlineAll())
                sb.append(cpuset("top-app", "0-3"))
                sb.append(cpuset("foreground", "0-3"))
                sb.append(cpuset("background", "0-3"))
                sb.append(cpuset("system-background", "0-3"))
                // ★ 不要用 performance：它会把频率钉死在最高频，四核持续满载。
                //   这台机器电池只有 780mAh、充电输入约 420mA(1.8W)，
                //   满载功耗远高于输入 → 持续吃电池 → 电压跌落 → 花屏/闪屏 → 保护关机。
                //
                // ★ 性能档的正确做法：**允许峰值 1.6GHz，但不许钉在 1.6GHz**。
                //   governor 仍用 interactive（按负载升降），只把上限放到硬件天花板，
                //   再把 interactive 的抬频阈值压到 1.4GHz、缩短驻留时间 ——
                //   日常/轻载跑 1.4GHz 以下，只有持续重载才会摸到 1.6，
                //   负载一掉很快回落。这样既有峰值，又不会把供电拖垮。
                sb.append(govAll("interactive"))
                sb.append(maxFreqAll(hwMaxFreq().toString()))
                // 抬频阈值：先到 1.4G，别一上来就冲 1.6
                for (i in 0..3) {
                    val p = "/sys/devices/system/cpu/cpu$i/cpufreq/interactive/"
                    sb.append("echo ${hwMaxFreq() * 87 / 100} > ${p}hispeed_freq 2>/dev/null\n")
                    sb.append("echo 40000 > ${p}above_hispeed_delay 2>/dev/null\n")   // 高频最多维持 40ms 再评估
                    sb.append("echo 30000 > ${p}min_sample_time 2>/dev/null\n")       // 30ms 就能降频
                    sb.append("echo 80000 > ${p}timer_slack 2>/dev/null\n")
                    sb.append("echo 0 > ${p}boost 2>/dev/null\n")
                    sb.append("echo 0 > ${p}boostpulse_duration 2>/dev/null\n")
                }
            }

            else -> {
                sb.append(onlineAll())
                sb.append(cpuset("top-app", "0-3"))
                sb.append(cpuset("foreground", "0-3"))
                sb.append(cpuset("background", "0-1"))
                sb.append(cpuset("system-background", "0-2"))
                sb.append(govAll("interactive"))
                sb.append(maxFreqAll(balFreq(hwMaxFreq()).toString()))
            }
        }
        Root.exec(sb.toString(), dedupKey = "perf")
    }

    // ---------------- 内部 ----------------

    private fun cpuset(set: String, cpus: String) =
        "echo $cpus > /dev/cpuset/$set/cpus 2>/dev/null\n"

    private fun onlineAll(): String = buildString {
        for (i in 1..3) append("echo 1 > ${SYS_CPU}cpu$i/online 2>/dev/null\n")
    }

    private fun govAll(gov: String): String = buildString {
        for (i in 0..3) {
            append("echo $gov > ${SYS_CPU}cpu$i/cpufreq/scaling_governor 2>/dev/null\n")
        }
    }

    private fun maxFreqAll(freq: String): String = buildString {
        for (i in 0..3) {
            append("echo $freq > ${SYS_CPU}cpu$i/cpufreq/scaling_max_freq 2>/dev/null\n")
        }
    }

    private fun readFile(path: String): String = try {
        val f = File(path)
        if (!f.exists()) "" else BufferedReader(FileReader(f)).use { it.readLine() ?: "" }
    } catch (_: Throwable) {
        ""
    }
}
