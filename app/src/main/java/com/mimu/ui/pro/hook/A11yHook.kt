package com.mimu.ui.pro.hook

import android.content.ContentResolver
import android.content.Context
import android.os.Process
import android.provider.Settings
import com.mimu.ui.pro.core.A11yCfg
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A11yHook —— 无障碍守护（只在 system_server 里生效）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  这个 ROM 的限制方式（黑盒定位结论）
 * ══════════════════════════════════════════════════════════════════════
 *  无障碍服务状态只有两个真实来源，ROM 无论怎么绕都要落到其中之一：
 *    ① Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES（服务列表字符串）
 *    ② Settings.Secure.ACCESSIBILITY_ENABLED（总开关 0/1）
 *  系统侧的 AccessibilityManagerService 在「服务断开 / 被后台清理 / 白名单
 *  校验失败」时，会通过 AccessibilitySecurityPolicy 把这两个值改写掉。
 *  所以**不需要猜 ROM 的定制类名**：只要在写入点拦截 + 定时校验快照，
 *  任何路径（定时器、进程死亡、省电策略、白名单）都逃不掉。
 *
 *  两层防线：
 *    第一层 putString/putInt 拦截 —— 同步、零延迟。
 *      识别「使用者自己在设置界面关的」：调用栈里出现设置包名就放行并清快照，
 *      否则视为系统清理 → 直接吞掉这次写入（返回 true 假装成功）。
 *    第二层 watchdog —— 兜底：万一 ROM 走的是我们没挂到的路径（例如直接
 *      改内存状态后由 ServiceManager 写回），每 2.5 秒比对一次快照并写回。
 *
 *  每次拦截都会把**完整调用栈**写到 /data/system/mimu_a11y_trace.txt，
 *  App 的「无障碍守护」页读出来直接显示，这就是「找出它限制的地方」。
 *
 *  ★ 安全约束（历史事故教训）：
 *    · 所有入口先判 Process.myUid()==SYSTEM 且非 App 自身进程，否则立刻退
 *    · 每个回调整体 try/catch，任何异常都放行原逻辑，绝不让 system_server 崩
 *    · 静态字段全部懒初始化，不在 zygote fork 阶段碰 Looper/Handler
 * ══════════════════════════════════════════════════════════════════════
 */
object A11yHook {

    private const val TAG = "MIMUPro/A11y"

    /** 使用者自己在设置界面动无障碍时，这些包的帧会出现在调用栈里。 */
    private val USER_PKGS = arrayOf(
        "com.android.settings",
        "com.hsc.settings",
        "com.hsc.smart"
    )

    @Volatile private var cr: ContentResolver? = null
    @Volatile private var snapshot: String? = null
    /** 守护线程（独立 Thread，不用主线程 Handler，原因见 startWatchdog）。 */
    @Volatile private var watchdog: Thread? = null
    /** 存活轮次计数，心跳文件里会带上，用来判断守护是否还在跑。 */
    @Volatile private var tickCount = 0L
    /** 最近一轮「读到的服务列表是否为空」，写进心跳，用来区分「没看到被清」和「看到了没写回」。 */
    @Volatile private var lastSeenBlank: Boolean? = null
    @Volatile private var started = false
    @Volatile private var writing = false
    @Volatile private var lastBlockAt = 0L

    // ------------------------------------------------------------------
    //  安装
    // ------------------------------------------------------------------

    fun installAll() {
        // 只有 system_server（uid=1000 且不是 App 自己）才需要这套；其它进程零成本退出。
        val uid = try {
            Process.myUid()
        } catch (_: Throwable) {
            -1
        }
        if (uid != Process.SYSTEM_UID) return
        if (started) return
        started = true

        snapshot = readFile(A11yCfg.F_SNAPSHOT)?.trim()?.takeIf { it.isNotEmpty() }
        Hook.log("$TAG: install (guard=${A11yCfg.isOn(prop(A11yCfg.P_ON, "1"))}, snapshot=${snapshot ?: "none"})")

        takeContentResolver()
        hookSettingsWrites()

        // ★ 2026-11-15 需求：「不要保活，直接给它解开」。
        //   所以默认**不再轮询守护**：保留 putString/putInt 的写拦截（系统一清就当场挡回去，
        //   这是同步拦截，不是定时恢复），只有使用者显式把
        //   `persist.mimupro.a11y_keepalive` 设成 1 才启动原来的轮询线程兜底。
        //   为什么保留开关：这台 ROM 之前出现过「清空操作不走 NameValueTable」的情况，
        //   留一条后路，但默认关闭，避免每 2.5 秒唤醒一次白白耗电。
        if (prop(A11yCfg.P_KEEPALIVE, "0") == "1") {
            startWatchdog()
            Hook.log("$TAG: keepalive watchdog 已启用（属性显式打开）")
        }

        // 跑一轮：装完立刻建立快照（不循环）
        try {
            tick()
        } catch (_: Throwable) {
        }
    }

    private fun hookSettingsWrites() {
        // Settings.Secure / Settings.Global 的 putString / putInt 都定义在 NameValueTable
        try {
            val cls = Hook.findClass("android.provider.Settings\$NameValueTable", null)
            Hook.hookAllMethods(cls, "putString", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        onWrite(param, str = true)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.hookAllMethods(cls, "putInt", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        onWrite(param, str = false)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG: Settings.NameValueTable.putString/putInt hooked")
        } catch (t: Throwable) {
            Hook.log("$TAG: hook settings failed: $t")
        }
    }

    // ------------------------------------------------------------------
    //  第一层：写入拦截
    // ------------------------------------------------------------------

    private fun onWrite(param: MethodHook.MethodHookParam, str: Boolean) {
        if (writing) return
        if (!A11yCfg.isOn(prop(A11yCfg.P_ON, "1"))) return

        val name = param.args.getOrNull(1) as? String ?: return
        val services = name == A11yCfg.K_SERVICES
        val enabledKey = name == A11yCfg.K_ENABLED
        if (!services && !enabledKey) return

        // 顺手缓存 ContentResolver，watchdog 直接用（比反射 ActivityThread 稳）
        if (cr == null) {
            cr = param.args.getOrNull(0) as? ContentResolver
        }

        val newValue: String? = if (str) {
            param.args.getOrNull(2) as? String
        } else {
            (param.args.getOrNull(2) as? Int)?.toString()
        }
        val userAction = isUserAction()

        if (services) {
            val nv = newValue ?: ""
            if (userAction) {
                // 使用者自己在设置里改的：尊重，更新（或清空）快照
                if (nv.isBlank()) {
                    snapshot = null
                    deleteFile(A11yCfg.F_SNAPSHOT)
                    Hook.log("$TAG: user disabled accessibility in Settings, snapshot cleared")
                } else {
                    snapshot = nv
                    writeFile(A11yCfg.F_SNAPSHOT, nv)
                    Hook.log("$TAG: user changed accessibility services, snapshot updated")
                }
                return
            }

            val snap = snapshot ?: return
            if (nv.isBlank() || !covers(nv, snap)) {
                // 系统清理：吞掉这次写入，假装成功
                param.result = true
                noteBlock(
                    "拦截 putString(${A11yCfg.K_SERVICES})",
                    "旧值=$snap\n新值=${nv.ifBlank { "(空)" }}"
                )
            }
            return
        }

        // accessibility_enabled
        if (newValue == "0") {
            if (userAction) {
                snapshot = null
                deleteFile(A11yCfg.F_SNAPSHOT)
                Hook.log("$TAG: user turned accessibility off in Settings, snapshot cleared")
                return
            }
            val snap = snapshot ?: return
            if (snap.isNotBlank()) {
                param.result = true
                noteBlock(
                    "拦截 putInt(${A11yCfg.K_ENABLED}) → 0",
                    "快照服务=$snap"
                )
            }
        }
    }

    /** nv 是否仍然包含 snap 里的每一个服务（顺序无关）。 */
    private fun covers(nv: String, snap: String): Boolean {
        val a = nv.split(':').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val b = snap.split(':').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (b.isEmpty()) return true
        return a.containsAll(b)
    }

    /** 调用栈里是否出现设置界面（= 使用者在手动操作）。 */
    private fun isUserAction(): Boolean {
        val st = stack()
        return USER_PKGS.any { st.contains(it) }
    }

    // ------------------------------------------------------------------
    //  第二层：watchdog 兜底
    // ------------------------------------------------------------------

    private fun startWatchdog() {
        if (watchdog != null) return

        // ★ 2026-11-14 实测事故：原来用 Handler(Looper.getMainLooper()).postDelayed 自循环，
        //   开机后跑了约 30 秒链条就断了（抓 system_server 全线程栈确认：主线程健康地停在
        //   MessageQueue.nativePollOnce，队列里却没有下一轮任务，也没有任何线程卡在我们代码里），
        //   之后再清空 enabled_accessibility_services 就再也没人写回 —— 守护等于静默失效。
        //   改成独立线程：while 循环里每一轮都独立 try/catch，单次异常不会终止整条链。
        val t = Thread({
            while (true) {
                try {
                    tick()
                } catch (_: Throwable) {
                }
                try {
                    beat()
                } catch (_: Throwable) {
                }
                try {
                    Thread.sleep(intervalMs())
                } catch (_: Throwable) {
                    return@Thread
                }
            }
        }, "MIMUPro-A11y-Watchdog")
        try {
            t.isDaemon = true
            t.priority = Thread.MIN_PRIORITY + 2
            t.start()
            watchdog = t
        } catch (_: Throwable) {
        }
    }

    /**
     * 心跳：每 20 轮（默认间隔 1.5 秒，约 30 秒）落一次文件。
     * 只回答一个运维问题——「守护还活着吗」。
     * 上一版的自循环断了以后，从外部完全看不出区别（设置照样被清、日志一片安静），
     * 有了这个文件，诊断页 / adb 一眼就能判断是「没在跑」还是「跑了但没拦住」。
     */
    private fun beat() {
        tickCount++
        if (tickCount % 20L != 0L) return
        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        val curState = when (lastSeenBlank) {
            null -> "?"
            true -> "empty"
            else -> "ok"
        }
        writeFile(
            A11yCfg.F_HEARTBEAT,
            "$ts tick=$tickCount snap=${if (snapshot.isNullOrBlank()) "none" else "ok"}" +
                    " cur=$curState"
        )
    }

    private fun tick() {
        if (!A11yCfg.isOn(prop(A11yCfg.P_ON, "1"))) return

        val resolver = cr ?: takeContentResolver()
        if (resolver == null) {
            Hook.log("$TAG: watchdog 还拿不到 ContentResolver，下一轮再试")
            return
        }
        val cur = readSecure(resolver, A11yCfg.K_SERVICES) ?: return
        val flag = readSecure(resolver, A11yCfg.K_ENABLED)?.toIntOrNull() ?: 0
        lastSeenBlank = cur.isBlank()

        val snap = snapshot
        if (cur.isNotBlank()) {
            // 正常状态：把快照对齐到当前值（使用者新加的服务也要记住）
            if (snap != cur && covers(cur, snap ?: cur)) {
                snapshot = cur
                writeFile(A11yCfg.F_SNAPSHOT, cur)
                Hook.log("$TAG: 快照更新 → $cur")
            }
            if (flag != 1 && !snap.isNullOrBlank()) {
                restore(resolver, snap, "accessibility_enabled 被置 0")
            }
            return
        }

        // 服务列表被清空
        if (!snap.isNullOrBlank()) {
            restore(resolver, snap, "服务列表被清空")
        }
    }

    /**
     * 读 Settings.Secure 的**真实值**。
     *
     * ★ 不能用 Settings.Secure.getString / getInt：它们带进程内 NameValueCache，
     *   守护线程读到的可能是一份一直没失效的旧值。2026-11-14 的现场就是——
     *   线程活着、心跳在走、设置早被清空了，它却认为一切正常，于是永远不写回，
     *   从外面看只是「守护不生效」，极难排查。
     *   这里直接走 SettingsProvider 的 call 接口读库里的当前值（和 `settings get` 同一条路径）。
     */
    private fun readSecure(resolver: ContentResolver, name: String): String? = try {
        val b = resolver.call(Settings.Secure.CONTENT_URI, "GET_secure", name, null)
        b?.getString("value")
    } catch (_: Throwable) {
        null
    }

    private fun restore(resolver: ContentResolver, snap: String, why: String) {
        writing = true
        try {
            Settings.Secure.putString(resolver, A11yCfg.K_SERVICES, snap)
            Settings.Secure.putInt(resolver, A11yCfg.K_ENABLED, 1)
            noteBlock("watchdog 恢复（$why）", "已写回=$snap")
        } catch (t: Throwable) {
            Hook.log("$TAG: restore failed: $t")
        } finally {
            writing = false
        }
    }

    private fun intervalMs(): Long {
        val v = prop(A11yCfg.P_INTERVAL, A11yCfg.DEF_INTERVAL.toString()).toIntOrNull()
        ?: A11yCfg.DEF_INTERVAL
        return v.coerceIn(A11yCfg.MIN_INTERVAL, A11yCfg.MAX_INTERVAL).toLong()
    }

    // ------------------------------------------------------------------
    //  记录 / 工具
    // ------------------------------------------------------------------

    /** 写抓取记录（覆盖式，只保留最近一次），限长避免把 /data 写爆。 */
    private fun noteBlock(what: String, detail: String) {
        val now = System.currentTimeMillis()
        // 同一毫秒内的重复写入合并，避免 watchdog 与 hook 互相刷
        if (now - lastBlockAt < 300L) return
        lastBlockAt = now
        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(now))
        val body = buildString {
            append("[").append(ts).append("] ").append(what).append('\n')
            append(detail).append("\n\n调用栈（谁在动无障碍）:\n")
            append(stack())
        }.take(4000)
        writeFile(A11yCfg.F_TRACE, body)
        Hook.log("$TAG: $what | $detail")
    }

    private fun stack(): String = try {
        val sw = StringWriter()
        Throwable().printStackTrace(PrintWriter(sw))
        sw.toString()
    } catch (_: Throwable) {
        ""
    }

    private fun takeContentResolver(): ContentResolver? {
        cr?.let { return it }
        val c = try {
            val at = Class.forName("android.app.ActivityThread")
            val curM = at.getDeclaredMethod("currentActivityThread").apply { isAccessible = true }
            val cur = curM.invoke(null)
            if (cur == null) {
                null
            } else {
                val m = at.getDeclaredMethod("getSystemContext").apply { isAccessible = true }
                m.invoke(cur) as? Context
            }
        } catch (_: Throwable) {
            null
        }
        cr = c?.contentResolver
        return cr
    }

    private fun prop(key: String, def: String = ""): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, def) as? String) ?: def
    } catch (_: Throwable) {
        def
    }

    private fun readFile(p: String): String? = try {
        val f = File(p)
        if (f.exists()) f.readText() else null
    } catch (_: Throwable) {
        null
    }

    private fun writeFile(p: String, v: String) {
        try {
            File(p).writeText(v)
        } catch (_: Throwable) {
        }
    }

    private fun deleteFile(p: String) {
        try {
            File(p).delete()
        } catch (_: Throwable) {
        }
    }
}
