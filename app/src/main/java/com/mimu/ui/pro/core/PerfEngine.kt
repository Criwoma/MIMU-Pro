package com.mimu.ui.pro.core

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.FileReader

/**
 * PerfEngine —— 性能模式（2026-12-06 恢复三档）。
 *
 *   0 节能    performance · 频率锁定 1.1GHz · 四核在线 · 后台限 2 核
 *   1 均衡    performance · 频率锁定 1.3GHz · 四核在线 · 后台限 2 核
 *   2 高性能  interactive · 峰值 1.6GHz（硬件天花板）· 抬频阈值 1.4GHz · 四核全开
 *
 * ★ 为什么前两档锁频、第三档不锁：
 *   节能/均衡要的是"耗电与发热可预期"，所以用 performance governor 配 min=max 钉死，
 *   频率不随负载跳动；这两档如果走动态调频，负载一上来就贴上限、闲着立刻掉回去，
 *   体感上跟没开一样，等于白占一个档位。
 *   第三档反过来必须能摸到天花板，但**不许钉死**：本机电池 780mAh、充电输入约 420mA，
 *   四核持续满载的功耗高于输入，会一路吃电池到保护关机。所以高性能档仍用 interactive，
 *   只把上限放到 cpuinfo_max_freq，抬频阈值压到 87%（1.6G → 1.4G）——
 *   轻载跑 1.4G 以下，持续重载才摸到 1.6G，负载一掉立刻回落。
 *
 * ★ 2026-12-06 修正取档方向（两档撞成同一个频率的根因）：
 *   原来挑"不超过目标值的最高可用档"。81% × 1.6GHz = 1.296GHz，比 1.3GHz 那一档
 *   小了 4MHz，于是均衡档被砍到 1.1GHz —— 界面上两档写着同一个频率，切了等于没切。
 *   现在改成**就近取档**（绝对差最小）：1.296G 落在 1.3G，1.104G 落在 1.1G。
 *
 * 频率档位以设备实测为准：768/900/1100/1300/1400/1500/1600 MHz，
 * 写不在表里的值（例如 1000000）会被内核取整到相邻档，反而不可控。
 *
 * 写入通过 root 直接改 sysfs / dev/cpuset，一次性拼成一段 sh 执行，
 * 避免十几次 su 往返。
 */
object PerfEngine {

    const val MODE_POWERSAVE = 0
    const val MODE_BALANCED = 1
    const val MODE_PERF = 2
    /** 3.1.1 新增：激进模式（性能页最下方按钮展开）。 */
    const val MODE_AGGR_POWER = 3
    const val MODE_AGGR_PERF = 4

    /** 全部档位数 —— 界面按它渲染列表，加档位只改这里和下面的名字/说明。 */
    val MODE_COUNT = 5

    const val P_PERF_MODE = "persist.mimupro.perf_mode"

    // ★ 对外一律用规范的档位名（2026-11-14 需求去掉「1.1G」这类口语写法）
    val MODE_NAME = arrayOf("节能", "均衡", "高性能", "激进省电", "激进性能")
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
     * ★ 2026-11-21 需求：**按设备实际最高频率自适应**，不能写死 1.1/1.3/1.6。
     *   原先这三行是照着本机（8541E，1.6GHz）抄的常量，换一台 1.4GHz 的表
     *   就会显示成"上限 1.3 GHz"实际却顶到 1.4，使用者完全没法判断。
     *   现在改成 getter：每次读都按 cpuinfo_max_freq 现算，文案永远和真实硬件一致。
     *   调用方（MIMUX / 手表版 / AI 版一共 5 处）都用 MODE_DESC[i]，不用改。
     */
    val MODE_DESC: Array<String>
        get() {
            val max = hwMaxFreq()
            return arrayOf(
                "频率锁定 ${ghz(ecoFreq(max))} · 前台四核 · 后台限 2 核",
                "频率锁定 ${ghz(balFreq(max))} · 前台四核 · 后台限 2 核",
                "峰值 ${ghz(max)} · 动态调频 · 轻载回落不钉频",
                "最高锁定 ${ghz(nearestFreq(900_000L))} · 仅两核在线并锁死",
                "最高/最低都锁定 ${ghz(max)} · 四核全开并锁死"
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
    private fun ecoFreq(max: Long): Long = pickFreq(max, 69)

    /**
     * 均衡档 = 峰值 81%（1.6G→1.3G，1.4G→1.1G）。
     *
     * ★ 兜底：可用档位很粗的机型（例如只有 768/1600 两档）会让 69% 与 81%
     *   就近落到同一档 —— 那样第二档给出和第一档一样的频率，等于没有第二档。
     *   这里发现撞车就往上取一档，宁可多 100MHz 也不能出现两个相同的档位。
     */
    private fun balFreq(max: Long): Long {
        val bal = pickFreq(max, 81)
        val eco = ecoFreq(max)
        if (bal > eco) return bal
        val steps = availFreqs()
        if (steps.isEmpty()) return maxOf(bal, eco + 100_000)
        return steps.firstOrNull { it > eco } ?: bal
    }

    /**
     * 按这台机器**实际可用档位**取频率。
     *
     * ★ 2026-12-05：原来只按百分比算再凑到 100MHz 的整数倍，遇到别的主频就会取到
     *   内核根本不支持的中间值（写进去会被就近取整，实际锁定值和你以为的不一样）。
     *   现在先读 scaling_available_frequencies，从真实档位里挑。
     *   读不到可用档位时（老内核）才退回百分比 + 取整。
     *
     * ★ 2026-12-06：原来挑"不超过目标的最高档"（向下取整）。81% × 1.6GHz = 1.296GHz
     *   比 1.3GHz 小 4MHz，于是均衡档被砍回 1.1GHz，和节能档撞成同一个值。
     *   改成**就近取档**：差值最小的那一档，1.296G → 1.3G。
     */
    private fun pickFreq(max: Long, percent: Int): Long {
        val target = max * percent / 100
        val steps = availFreqs()
        if (steps.isEmpty()) return roundTo100Mhz(target)
        return steps.minByOrNull { kotlin.math.abs(it - target) } ?: steps.first()
    }

    /** 最低可用档 —— 高性能档放开下限时要用它，不能写死 768MHz。 */
    private fun lowFreq(): Long = availFreqs().firstOrNull() ?: 768_000L

    /** cpu0 的可用频率档（升序）；读不到返回空。 */
    private fun availFreqs(): List<Long> =
        readFile(SYS_CPU + "cpu0/cpufreq/scaling_available_frequencies")
            .split(' ', 10.toChar())
            .mapNotNull { it.trim().toLongOrNull() }
            .filter { it > 100_000 }
            .sorted()

    /** 取到最近的 100MHz 档位（本机可用档位是 768/900/1100/1300/1400/1500/1600）。 */
    private fun roundTo100Mhz(f: Long): Long = (f + 50_000) / 100_000 * 100_000

    /** 就近取本机可用频档（用于激进省电的 0.9GHz：本机实测有 900MHz 档）。 */
    private fun nearestFreq(target: Long): Long =
        availFreqs().minByOrNull { kotlin.math.abs(it - target) } ?: target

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
        // ★ 2026-12-06：档位恢复成三档，存档值 0..2 全部有效。
        //   越界值（早期版本写过更大的数）按均衡处理 —— 否则 MODE_NAME[saved] 越界崩溃。
        if (saved in 0 until MODE_COUNT) return saved

        // 没存过就按均衡；不靠 governor 反推档位：节能/均衡同为 performance，分不出来
        return MODE_BALANCED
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
            MODE_POWERSAVE -> lock(ecoFreq(hwMaxFreq()), "0-1", sb)
            MODE_BALANCED -> lock(balFreq(hwMaxFreq()), "0-1", sb)
            MODE_PERF -> dynamic(sb)
            MODE_AGGR_POWER -> aggressivePower(sb)
            MODE_AGGR_PERF -> aggressivePerf(sb)
        }
        Root.exec(sb.toString(), dedupKey = "perf")
        // SystemUI 进程读不到 App 私有偏好；把当前档位写到系统属性，灵动岛用它判断是否处于激进模式。
        Root.setProp(P_PERF_MODE, mode)
    }

    /**
     * 激进省电：CPU 最高锁定 0.9GHz，只保留 cpu0/cpu1 两核并全部锁死。
     * 同步收窄 cpuset，避免热插拔被系统拉回四核；前后台都只给 0-1，保证系统不断流。
     */
    private fun aggressivePower(sb: StringBuilder) {
        val f = nearestFreq(900_000L)
        sb.append("echo 1 > ${SYS_CPU}cpu0/online 2>/dev/null\n")
        sb.append("echo 1 > ${SYS_CPU}cpu1/online 2>/dev/null\n")
        sb.append("echo 0 > ${SYS_CPU}cpu2/online 2>/dev/null\n")
        sb.append("echo 0 > ${SYS_CPU}cpu3/online 2>/dev/null\n")
        for (set in listOf("top-app", "foreground", "background", "system-background")) {
            sb.append(cpuset(set, "0-1"))
        }
        sb.append(govAll("performance"))
        sb.append(maxFreqAll(f.toString()))
        sb.append(minFreqAll(f.toString()))
    }

    /** 激进性能：四核全在线，governor=performance，最高/最低都锁死在硬件峰值 1.6GHz。 */
    private fun aggressivePerf(sb: StringBuilder) {
        val f = hwMaxFreq()
        sb.append(onlineAll())
        for (set in listOf("top-app", "foreground", "background", "system-background")) {
            sb.append(cpuset(set, "0-3"))
        }
        sb.append(govAll("performance"))
        sb.append(maxFreqAll(f.toString()))
        sb.append(minFreqAll(f.toString()))
    }

    // ---------------- 内部 ----------------

    /**
     * 高性能档：允许峰值，但不钉频。
     *
     * ★ 顺序有讲究：
     *   ① 先把 min 放开到最低档 —— 从节能/均衡切过来时 min 被锁在 1.1/1.3GHz，
     *      不恢复下限的话 interactive 根本降不下去，"动态调频"只是句空话；
     *   ② 再抬 max 到硬件天花板，这时才有升频空间；
     *   ③ 最后才换 governor 并写 interactive 参数 —— 反过来会让内核在写参数期间
     *      仍按 performance 把频率顶在旧上限，改档的第一秒体感是"更烫"。
     */
    private fun dynamic(sb: StringBuilder) {
        val max = hwMaxFreq()
        sb.append(onlineAll())
        sb.append(cpuset("top-app", "0-3"))
        sb.append(cpuset("foreground", "0-3"))
        // 高性能档后台也不再掐核：要的就是全开，掐了反而在切后台时抖动
        sb.append(cpuset("background", "0-3"))
        sb.append(cpuset("system-background", "0-3"))
        sb.append(minFreqAll(lowFreq().toString()))
        sb.append(maxFreqAll(max.toString()))
        sb.append(govAll("interactive"))
        // 抬频阈值 87%（1.6G → 1.4G）：轻载先到 1.4G，持续重载才摸 1.6G，
        // 负载一掉很快回落，避免四核长时间钉在天花板把电吃穿
        val boost = pickFreq(max, 87)
        for (i in 0..3) {
            val p = "${SYS_CPU}cpu$i/cpufreq/interactive/"
            sb.append("echo $boost > ${p}hispeed_freq 2>/dev/null\n")
            sb.append("echo 40000 > ${p}above_hispeed_delay 2>/dev/null\n")
            sb.append("echo 30000 > ${p}min_sample_time 2>/dev/null\n")
            sb.append("echo 80000 > ${p}timer_slack 2>/dev/null\n")
        }
    }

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

    /**
     * 把频率锁死在一个值上。
     *
     * 做法：governor 换成 performance（它只认 max），再把 min 也写成同一个值 ——
     * 双保险，避免某些内核在 performance 下仍按 min 去降。
     * 只锁上限不锁下限的话，频率还是会按负载上下跳，"锁死"等于没锁。
     */
    private fun lock(freq: Long, bgCpus: String, sb: StringBuilder) {
        sb.append(onlineAll())
        sb.append(cpuset("top-app", "0-3"))
        sb.append(cpuset("foreground", "0-3"))
        sb.append(cpuset("background", bgCpus))
        sb.append(cpuset("system-background", "0-2"))
        sb.append(govAll("performance"))
        sb.append(maxFreqAll(freq.toString()))
        // ★ min 必须在 max 之后写：反序时内核会先把 min 夹回当前 max，锁不上
        sb.append(minFreqAll(freq.toString()))
    }

    private fun minFreqAll(freq: String): String = buildString {
        for (i in 0..3) {
            append("echo $freq > ${SYS_CPU}cpu$i/cpufreq/scaling_min_freq 2>/dev/null\n")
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
