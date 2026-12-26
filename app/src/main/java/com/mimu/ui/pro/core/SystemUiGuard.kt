package com.mimu.ui.pro.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * SystemUiGuard —— SystemUI 异常实时监控与三级保底恢复（独立核心，不依赖任何 Hook）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  职责
 * ══════════════════════════════════════════════════════════════════════
 *  ① 周期性采集 SystemUI 存活信号（进程 PID / crash 缓冲区近期崩溃记录）；
 *  ② 判定是否进入「长时间未启动 / 持续崩溃循环」，逐级保底：
 *      第一级（level 1）：关闭本软件对 SystemUI 的所有修改（液态玻璃属性置 0）；
 *      第二级（level 2）：停用本软件对 SystemUI 的 Hook（持久化开关，注入时跳过）；
 *      第三级（level 3）：停用全部 Hook 与 Root 提权路径（持久化总开关，下次启动不注入、不做 root 操作）；
 *  ③ 保底触发后把级别、时间、被取消的修改持久化到 SharedPreferences + 系统属性；
 *      用户打开本软件时在「安全性」页面看到，并可一键逐项恢复；
 *  ④ 监控本身随开机广播 + AlarmManager 周期唤醒运行（复用 BootFix 已验证的告警通道，
 *     不另造前台服务 / 守护脚本）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  防误触发 / 防死循环约定（重要）
 * ══════════════════════════════════════════════════════════════════════
 *  · 开机宽限期 GRACE_MS：启动后一段时间内只记录存活，不升级；正常单次重启不计入崩溃循环；
 *  · 连续 UNHEALTHY_SAMPLES 次采样异常才触发第一级；
 *  · 每一级保底后进入 RECOVERY_WINDOW_MS 观察窗口，窗口内不再升级；窗口后仍异常才进下一级；
 *  · 已稳定只做记录，不会自动撤销已保底的修改 —— 恢复只能由用户在页面上点「一键恢复」；
 *  · 监控线程只 setProp / 读属性，不杀进程、不改系统分区，不会把 SystemUI 进一步拖崩；
 *  · 总开关 guard_on = false 时，所有检测与升级全部跳过。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  持久化键
 * ══════════════════════════════════════════════════════════════════════
 *  SharedPreferences（文件 mimu_settings，App 进程可读写）：
 *    guard_on        监控总开关，默认 true
 *    guard_level     保底级别 0/1/2/3，默认 0
 *    guard_crash     连续异常采样次数
 *    guard_last_ok   最近一次确认 SystemUI 正常的时间戳（ms）
 *    guard_level_ts  当前级别触发时间戳（ms）
 *    guard_actions   已取消修改的人类可读列表（换行分隔）
 *    guard_glass_off / guard_sysui_off / guard_master_off  各级保底标记
 *    guard_last_pid  上一次采样到的 SystemUI PID（识别重启事件）
 *
 *  系统属性（被注入进程可读，App 进程经 Root 写入）：
 *    persist.mimupro.glass_on       液态玻璃总开关（既有契约，见 GlassCfg）
 *    persist.mimupro.sysui_hook      1=允许注入 SystemUI Hook；0=跳过第二级涉及的 Hook
 *    persist.mimupro.master_off      1=停用全部 Hook 与 Root 提权；0=正常
 */
object SystemUiGuard {

    private const val SP = "mimu_settings"

    /** 第二级：SystemUI Hook 总开关属性名。 */
    const val PROP_SYSUI_HOOK = "persist.mimupro.sysui_hook"
    /** 第三级：全部 Hook / Root 提权总开关属性名。 */
    const val PROP_MASTER_OFF = "persist.mimupro.master_off"

    private const val K_ON = "guard_on"
    private const val K_LEVEL = "guard_level"
    private const val K_CRASH = "guard_crash"
    private const val K_LAST_OK = "guard_last_ok"
    private const val K_LEVEL_TS = "guard_level_ts"
    private const val K_ACTIONS = "guard_actions"
    private const val K_GLASS_OFF = "guard_glass_off"
    private const val K_SYSUI_OFF = "guard_sysui_off"
    private const val K_MASTER_OFF = "guard_master_off"
    private const val K_LAST_PID = "guard_last_pid"

    // ── 阈值（全部集中在这里，便于真机上按表现调整）──
    /** 开机宽限期：期间不误判、不升级。 */
    private const val GRACE_MS = 90_000L
    /** 周期采样间隔。 */
    private const val INTERVAL_MS = 30_000L
    /** 每级保底后的观察窗口：窗口内不升级。 */
    private const val RECOVERY_WINDOW_MS = 60_000L
    /** 连续多少次采样异常才触发第一级。 */
    private const val UNHEALTHY_SAMPLES = 2
    /** 回看 crash 缓冲区行数。 */
    private const val CRASH_LOG_LINES = 300
    /** 一次采样里 crash 缓冲区出现多少条 SystemUI 记录即视为异常。 */
    private const val CRASH_LOG_THRESHOLD = 2

    /** 保底状态快照（供页面渲染）。 */
    data class State(
        val on: Boolean,
        val level: Int,
        val crash: Int,
        val lastOk: Long,
        val levelTs: Long,
        val actions: List<String>,
        val glassOff: Boolean,
        val sysuiOff: Boolean,
        val masterOff: Boolean
    )

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 监控总开关（默认开启）。 */
    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ON, true)

    // ─────────────────────────────────────────────────────────────
    //  Hook 侧只读判断（被注入进程里没有 Root，走 SystemProperties 隐藏 API）。
    //  任何失败回落默认值：默认放行 Hook，避免读不到属性时把功能误关。
    // ─────────────────────────────────────────────────────────────

    /** 第三级：是否已停用全部 Hook 与 Root 提权。 */
    fun masterOff(): Boolean = prop(PROP_MASTER_OFF, "0") == "1"

    /** 第二级：SystemUI 相关 Hook 是否允许安装。 */
    fun systemUiHookAllowed(): Boolean = prop(PROP_SYSUI_HOOK, "1") != "0"

    private fun prop(key: String, def: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, def) as? String) ?: def
    } catch (_: Throwable) {
        def
    }

    // ─────────────────────────────────────────────────────────────
    //  状态读写
    // ─────────────────────────────────────────────────────────────

    /** 读取当前保底状态（页面刷新用）。 */
    fun state(ctx: Context): State {
        val sp = prefs(ctx)
        val actions = sp.getString(K_ACTIONS, "").orEmpty()
            .split('\n').filter { it.isNotBlank() }
        return State(
            on = sp.getBoolean(K_ON, true),
            level = sp.getInt(K_LEVEL, 0).coerceIn(0, 3),
            crash = sp.getInt(K_CRASH, 0),
            lastOk = sp.getLong(K_LAST_OK, 0L),
            levelTs = sp.getLong(K_LEVEL_TS, 0L),
            actions = actions,
            glassOff = sp.getBoolean(K_GLASS_OFF, false),
            sysuiOff = sp.getBoolean(K_SYSUI_OFF, false),
            masterOff = sp.getBoolean(K_MASTER_OFF, false)
        )
    }

    private fun writeState(
        sp: android.content.SharedPreferences,
        level: Int,
        crash: Int,
        lastOk: Long,
        levelTs: Long,
        actions: List<String>,
        glassOff: Boolean,
        sysuiOff: Boolean,
        masterOff: Boolean,
        lastPid: String
    ) {
        sp.edit()
            .putInt(K_LEVEL, level)
            .putInt(K_CRASH, crash)
            .putLong(K_LAST_OK, lastOk)
            .putLong(K_LEVEL_TS, levelTs)
            .putString(K_ACTIONS, actions.joinToString("\n"))
            .putBoolean(K_GLASS_OFF, glassOff)
            .putBoolean(K_SYSUI_OFF, sysuiOff)
            .putBoolean(K_MASTER_OFF, masterOff)
            .putString(K_LAST_PID, lastPid)
            .apply()
    }

    // ─────────────────────────────────────────────────────────────
    //  调度：开机广播 + AlarmManager 周期唤醒
    // ─────────────────────────────────────────────────────────────

    /** 确保下一次唤醒已排队（App 打开时调用一次；Receiver 每次 tick 后再排下一次）。 */
    fun ensureScheduled(ctx: Context) = scheduleNext(ctx)

    internal fun scheduleNext(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            ctx,
            1007,
            Intent(ctx, SystemUiGuardReceiver::class.java).setAction(SystemUiGuardReceiver.ACTION_TICK),
            pendingFlags()
        )
        val triggerAt = SystemClock.elapsedRealtime() + INTERVAL_MS
        runCatching { am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi) }
    }

    private fun pendingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

    // ─────────────────────────────────────────────────────────────
    //  主检测（后台线程调用；Receiver / MainActivity 都会走这里）
    // ─────────────────────────────────────────────────────────────

    private data class Signal(
        val pid: String,
        val crashRecent: Int,
        val healthy: Boolean
    )

    /** 采集一次 SystemUI 存活信号。读不到 Root 输出时按“存疑但不升级”处理。 */
    private fun collectSignal(): Signal {
        val pid = runCatching {
            Root.execAndWait("pidof com.android.systemui 2>/dev/null").trim()
        }.getOrDefault("")
        val crashRecent = runCatching {
            val raw = Root.execAndWait(
                "logcat -b crash -d -t $CRASH_LOG_LINES 2>/dev/null"
            )
            // crash 缓冲区会长期保留旧记录；只统计最近 120 秒内的 SystemUI 崩溃，
            // 否则历史记录会让「已恢复正常」被永久误判为持续崩溃。
            val nowMs = System.currentTimeMillis()
            val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
            val year = SimpleDateFormat("yyyy", Locale.US).format(Date(nowMs))
            var count = 0
            for (line in raw.lineSequence()) {
                if (!line.contains("systemui", true) && !line.contains("SystemUI")) continue
                val ts = Regex("^\\s*(\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d{3})").find(line)
                    ?.groupValues?.getOrNull(1)?.let { s ->
                        runCatching { fmt.parse("$year-$s")?.time }.getOrNull()
                    }
                if (ts == null) {
                    // 无时间戳的极旧格式：无法判断年龄，保守不计入近期崩溃。
                    continue
                }
                if (nowMs - ts in 0..120_000L) count++
            }
            count
        }.getOrDefault(0)
        val healthy = pid.isNotBlank() && crashRecent < CRASH_LOG_THRESHOLD
        return Signal(pid, crashRecent, healthy)
    }

    /**
     * 跑一轮状态机。
     *
     * 流程：总开关关闭 → 直接返回；宽限期内只记录存活；
     * 正常 → 清连续计数、记最近正常时间；
     * 异常 → 连续计数 +1，达到阈值或观察窗口已过则升级到下一级；否则只记计数。
     */
    fun check(ctx: Context) {
        val app = ctx.applicationContext
        val sp = prefs(app)
        if (!sp.getBoolean(K_ON, true)) return

        val now = System.currentTimeMillis()
        val grace = SystemClock.elapsedRealtime() < GRACE_MS
        val s = state(app)

        // 第三级已触发（level==3 或持久化属性已为 1）：保持停用状态，
        // 不再采集信号、不起 su，也不重复写属性；最近正常时间维持原样。
        if (s.level == 3 || masterOff()) {
            writeState(
                sp, 3, 0, s.lastOk, s.levelTs, s.actions,
                s.glassOff, s.sysuiOff, s.masterOff, ""
            )
            return
        }

        val signal = collectSignal()

        if (grace) {
            // 开机宽限期：避免冷启动慢导致误判；进程在就记一次正常。
            if (signal.healthy) {
                writeState(
                    sp, s.level, 0, now, s.levelTs, s.actions,
                    s.glassOff, s.sysuiOff, s.masterOff, signal.pid
                )
            }
            return
        }

        if (signal.healthy) {
            // 连续正常：清异常计数。已保底的级别不自动撤销（恢复走用户按钮）。
            writeState(
                sp, s.level, 0, now, s.levelTs, s.actions,
                s.glassOff, s.sysuiOff, s.masterOff, signal.pid
            )
            return
        }

        val crash = s.crash + 1
        val target = when {
            s.level == 0 && crash >= UNHEALTHY_SAMPLES -> 1
            s.level >= 1 && now - s.levelTs >= RECOVERY_WINDOW_MS -> (s.level + 1).coerceAtMost(3)
            else -> s.level
        }

        if (target != s.level) {
            applyLevel(app, sp, target, now)
        } else {
            writeState(
                sp, s.level, crash, s.lastOk, s.levelTs, s.actions,
                s.glassOff, s.sysuiOff, s.masterOff, signal.pid
            )
        }
    }

    /** 按目标级别逐项保底，合并历史动作并落盘。 */
    private fun applyLevel(
        app: Context,
        sp: android.content.SharedPreferences,
        target: Int,
        now: Long
    ) {
        val actions = mutableListOf<String>()
        val glassWasOn = target >= 1 && GlassCfg.getProp(GlassCfg.P_ON, "1") != "0"

        if (target >= 1) {
            // Disable the legacy frosted mode only if it was actually active.
            if (glassWasOn) {
                Root.setProp(GlassCfg.P_ON, 0)
                sp.edit().putBoolean(K_GLASS_OFF, true).putBoolean("sys_glass_on", false).apply()
                actions.add("已关闭系统界面毛玻璃")
            }
        }
        if (target >= 2) {
            // 第二级：停用 SystemUI Hook（注入时读 PROP_SYSUI_HOOK 跳过对应组）。
            Root.setProp(PROP_SYSUI_HOOK, 0)
            sp.edit().putBoolean(K_SYSUI_OFF, true).apply()
            actions.add("已停用系统界面 Hook（灵动岛 / 充电 / 玻璃）")
        }
        if (target >= 3) {
            // 第三级：总停用，下次启动不注入、不做 root 操作。
            Root.setProp(PROP_MASTER_OFF, 1)
            sp.edit().putBoolean(K_MASTER_OFF, true).apply()
            actions.add("已停用全部 Hook 与 Root 提权")
        }

        val prev = sp.getString(K_ACTIONS, "").orEmpty()
            .split('\n').filter { it.isNotBlank() }
        val merged = (prev + actions).distinct()

        writeState(
            sp, target, 0, now, now, merged,
            glassOff = glassWasOn,
            sysuiOff = target >= 2,
            masterOff = target >= 3,
            lastPid = ""
        )
    }

    // ─────────────────────────────────────────────────────────────
    //  一键恢复：按已保底的级别逐项还原，并重置计数器与级别。
    //  注意：正在运行的 SystemUI / 已注入进程要到下次启动才重新挂上 Hook，
    //  页面上需向使用者说明这一点。
    // ─────────────────────────────────────────────────────────────

    /** @return 本次恢复的修改描述（供页面提示）。 */
    fun restore(ctx: Context): List<String> {
        val app = ctx.applicationContext
        val sp = prefs(app)
        val s = state(app)
        val restored = mutableListOf<String>()

        // 唯一允许的一次性 Root 写通道：块内还原属性，结束自动复位可信标记。
        Root.trusted {
            if (s.glassOff) {
                Root.setProp(GlassCfg.P_ON, 1)
                sp.edit().putBoolean(K_GLASS_OFF, false).putBoolean("sys_glass_on", true).apply()
                restored.add("已恢复系统界面液态玻璃")
            }
            if (s.sysuiOff) {
                Root.setProp(PROP_SYSUI_HOOK, 1)
                sp.edit().putBoolean(K_SYSUI_OFF, false).apply()
                restored.add("已恢复系统界面 Hook")
            }
            if (s.masterOff) {
                Root.setProp(PROP_MASTER_OFF, 0)
                sp.edit().putBoolean(K_MASTER_OFF, false).apply()
                restored.add("已恢复全部 Hook 与 Root 提权")
            }
        }

        writeState(
            sp, 0, 0, System.currentTimeMillis(), 0L, emptyList(),
            glassOff = false, sysuiOff = false, masterOff = false, lastPid = ""
        )
        return restored
    }

    /** 格式化时间戳（页面展示用）。 */
    fun formatTime(ts: Long): String = if (ts <= 0L) "—" else {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))
    }
}

/**
 * SystemUiGuardReceiver —— 监控唤醒入口。
 *
 * · BOOT_COMPLETED：开机后排队周期检测；
 * · ACTION_TICK：AlarmManager 到点唤醒，跑一轮检测并排下一次。
 *
 * 处理窗口内走后台线程（goAsync + Thread），避免阻塞广播队列；任何异常只记录，不冒泡。
 */
class SystemUiGuardReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TICK = "com.mimu.ui.pro.GUARD_TICK"
    }

    override fun onReceive(ctx: Context, intent: Intent?) {
        val app = ctx.applicationContext
        val pending = goAsync()
        Thread({
            try {
                SystemUiGuard.check(app)
                SystemUiGuard.scheduleNext(app)
            } catch (_: Throwable) {
            } finally {
                runCatching { pending.finish() }
            }
        }, "mimu-guard").start()
    }
}
