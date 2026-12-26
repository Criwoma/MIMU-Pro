package com.mimu.ui.pro.core

import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Root —— root 命令通道（Kotlin 重写版）。
 *
 * 设计要点（都是旧版踩过的坑，这里直接规避）：
 *   ① **永不阻塞主线程**：对外只暴露异步 API，没有同步 run 供 UI 调用
 *   ② **单线程串行队列**：su 进程一次只跑一个，避免滑块拖动时堆出上百个进程
 *   ③ **同 key 只保留最后一次**：连续写同一个属性时，中间值直接丢弃
 *   ④ **超时强杀**：su 弹窗无人应答时 6 秒杀掉，不会永久挂住
 *   ⑤ **主线程回调**：需要刷新 UI 时用 runOnMain，不用自己 post
 */
object Root {

    private const val TIMEOUT_MS = 6000L

    /** 第三级保底：持久化总停用属性名（反射读取，不依赖 root，容错回落 false）。 */
    private const val MASTER_PROP = "persist.mimupro.master_off"

    /**
     * 一次性可信通道：仅 [SystemUiGuard.restore] 还原属性时短暂置真，允许这一次 Root 写；
     * 其余线程/调用一律视为不可信。用 ThreadLocal 隔离，恢复结束立刻 remove，不留状态。
     */
    private val trusted = ThreadLocal<Boolean>()

    /** 包一层可信块：块内允许 Root 写，块结束自动复位。 */
    fun <T> trusted(block: () -> T): T {
        trusted.set(true)
        return try {
            block()
        } finally {
            trusted.remove()
        }
    }

    /** master_off=1 且不在可信通道内 → 本次 Root 调用直接丢弃，不起任何 su 进程。 */
    private fun blocked(): Boolean = trusted.get() != true && masterPropOff()

    private fun masterPropOff(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, MASTER_PROP, "0") as? String) == "1"
    } catch (_: Throwable) {
        false
    }

    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mimu-root").apply { isDaemon = true }
    }

    private val pending = ConcurrentHashMap<String, String>()
    private val main = Handler(Looper.getMainLooper())

    /** 上一次执行是否成功（用于状态展示）。 */
    @Volatile
    var lastOk: Boolean = false
        private set

    /**
     * 异步执行，不阻塞、不堆积。
     *
     * @param dedupKey 去重键。同一个键只执行最后一次投递的命令；
     *                 传 null 表示不去重（每次都执行）。
     * @param onDone   完成后回到主线程回调（可空）。
     */
    fun exec(
        cmd: String,
        dedupKey: String? = null,
        onDone: ((String) -> Unit)? = null
    ) {
        // 第三级保底：已停用全部 Root 提权，命令直接丢弃，不投递 su。
        if (blocked()) return
        val key = dedupKey ?: "u:${System.nanoTime()}"
        pending[key] = cmd
        pool.execute {
            // 取最新一条；若已被后来的覆盖，这里拿到的就是最后一条，中间值自然丢弃
            val actual = pending.remove(key) ?: return@execute
            val out = runBlocking(actual)
            lastOk = out.ok
            if (onDone != null) {
                main.post { onDone(out.text) }
            }
        }
    }

    /** 执行并等待结果（**只允许在后台线程调用**）。 */
    fun execAndWait(cmd: String): String {
        // 第三级保底：不起 su，返回空串。
        if (blocked()) return ""
        return runBlocking(cmd).text
    }

    /** 读取一条属性值（后台线程用）。 */
    fun prop(key: String, def: String = ""): String {
        val v = execAndWait("getprop $key").trim()
        return v.ifEmpty { def }
    }

    /** 写属性（异步去重，同名属性只落最后一次）。 */
    /**
     * 写系统属性。
     *
     * ★ 2026-11-29 修「App 里关掉侧边栏关不掉」：
     *   之前只走 `resetprop -n`。这台机器上 resetprop 有时不可用（或 -n 被忽略），
     *   命令失败是静默的 —— 属性没变、SystemUI 那侧就不会收栏。
     *   现在 resetprop 失败立刻回落 setprop，两条都试。
     */
    fun setProp(key: String, value: Any) {
        // 第三级保底：已停用 Root 提权，直接返回，不投递任何写命令。
        if (blocked()) return
        // Quote the value as one shell argument. Color presets begin with '#';
        // without quoting, sh treats that as a comment and silently drops it.
        val shellValue = "'" + value.toString().replace("'", "'\\''") + "'"
        // ★ 2026-12-04 改：**两个通道都执行**，顺序是先 setprop 再 resetprop。
        //
        //   原来的写法是 `resetprop -n K V || setprop K V` —— 只要 resetprop 返回 0
        //   就短路，setprop 永远不执行。而 resetprop 只改内存属性，重启就没了，
        //   于是所有 `persist.*` 开关（侧边栏、护眼、快充…）在重启后都读不到值，
        //   表现为「关掉的东西开机又回来了」。
        //
        //   现在：
        //     · setprop  → 对 persist.* 会落到 /data/property/，重启保留（首选持久化通道）
        //     · resetprop -n → 保证当前所有进程立刻看到新值（setprop 在这台机器上可能被 SELinux 拦）
        //   两条互不依赖，谁成功都算成功，最坏情况是"当前生效但重启丢"，
        //   而 BootFix 里已经改成拿不到属性时按 SharedPreferences 兜底。
        exec(
            "setprop $key $shellValue 2>/dev/null; resetprop -n $key $shellValue 2>/dev/null",
            dedupKey = "prop:$key"
        )
    }

    fun delProp(key: String) {
        if (blocked()) return
        exec("resetprop --delete $key", dedupKey = "prop:$key")
    }

    /** 是否有 root（调用会阻塞，请放后台线程）。 */
    /**
     * 真实 root 探测（2026-11-29 重写）。
     *
     * ★ 为什么要"探测"而不是看包名：
     *   这台机器上的 root 管理器**换了包名**（隐藏 Magisk / Vector 管理器），
     *   按 `com.topjohnwu.magisk` 之类的包名判断只会永远"未授权"。
     *   真正要看的是：**能不能拿到 uid 0**，以及 su 在哪、为什么失败。
     *
     * 依次尝试常见 su 路径（不同 root 方案放的位置不一样）：
     *   su（PATH）/ /sbin/su / /system/xbin/su / /system/bin/su / /su/bin/su
     *
     * 返回的是"证据"而不只是布尔：界面能显示用的是哪个 su、原始输出是什么。
     */
    data class Probe(val ok: Boolean, val suPath: String, val raw: String, val reason: String)

    fun probe(): Probe {
        // 第三级保底：不尝试任何 su 路径，直接返回停用原因。
        if (blocked()) {
            return Probe(false, "", "", "已停用全部 Hook 与 Root 提权（安全性第三级保底）")
        }
        for (path in arrayOf("su", "/sbin/su", "/system/xbin/su", "/system/bin/su", "/su/bin/su")) {
            val out = runProcess(arrayOf(path, "-c", "id"))
            val text = out.text

            if (text.contains("uid=0")) {
                return Probe(true, path, text.trim(), "已拿到 uid 0")
            }
            // 超时按「没有结果」处理，继续试下一个 su 路径
            if (!out.timedOut && text.isNotBlank()) {
                return Probe(
                    false, path, text.trim(),
                    if (text.contains("rejected") || text.contains("denied"))
                        "su 存在，但请求被拒绝（在管理器里给本应用授权一次）"
                    else "su 执行失败"
                )
            }
        }
        return Probe(false, "", "", "找不到可用的 su")
    }

    /** 向后兼容：能拿到 uid 0 才算有 root。 */
    fun available(): Boolean = probe().ok

    /** Vector 是否装了（Magisk 的 zygisk_lsposed 模块 + /data/adb/lspd）。 */
    fun hasLsposed(): Boolean {
        val out = execAndWait(
            "ls -d /data/adb/modules/zygisk_lsposed /data/adb/lspd 2>/dev/null"
        )
        return out.contains("lspd") || out.contains("zygisk_lsposed")
    }

    /** MIMU Pro 是否已作为模块启用（读 Vector 的模块库）。 */
    fun hasMimuModuleEnabled(): Boolean = execAndWait(
        "grep -l 'com.mimu.ui.pro' /data/adb/lspd/config/*.db 2>/dev/null | head -1"
    ).isNotBlank()

    // ---------------- 内部实现 ----------------

    private class Out(val ok: Boolean, val text: String, val timedOut: Boolean = false)

    private fun runBlocking(cmd: String): Out =
        runProcess(arrayOf("su", "-c", cmd))

    /**
     * 带真超时的进程执行。
     *
     * ★ 为什么必须改：su 卡住不出输出时，顺序读 stdout / stderr 会永远停在 read() 上，
     *   而原来的超时守护是在两个流都读完之后才启动的 —— 等于没有超时；
     *   [probe] 更是连守护都没有，五个路径依次卡死能把设置页拖成假死。
     *   现在先起 killer，主线程 waitFor(timeout)，到点强杀；
     *   两个流各开一条线程读，避免管道写满把子进程堵死。
     */
    private fun runProcess(argv: Array<String>, timeoutMs: Long = TIMEOUT_MS): Out {
        var p: Process? = null
        return try {
            val proc = Runtime.getRuntime().exec(argv)
            p = proc
            val killer = Thread {
                try {
                    Thread.sleep(timeoutMs)
                    proc.destroy()
                } catch (_: Throwable) {
                }
            }
            killer.isDaemon = true
            killer.start()

            val sb = StringBuilder()
            val tOut = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { r ->
                        r.lineSequence().forEach { sb.append(it).append('\n') }
                    }
                }
            }
            val tErr = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(proc.errorStream)).use { r ->
                        r.lineSequence().forEach { sb.append(it).append('\n') }
                    }
                }
            }
            tOut.start(); tErr.start()

            val finished = proc.waitFor(timeoutMs + 2_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            killer.interrupt()
            if (!finished) {
                proc.destroy()
                return Out(false, "命令超时（${timeoutMs}ms）", timedOut = true)
            }
            tOut.join(2_000); tErr.join(2_000)
            Out(proc.exitValue() == 0, sb.toString())
        } catch (t: Throwable) {
            Out(false, t.message ?: "")
        } finally {
            try {
                p?.destroy()
            } catch (_: Throwable) {
            }
        }
    }
}
