package com.mimu.ui.pro.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * BootFix —— 开机静默自愈（默认开启、没有开关、不提示使用者）。
 *
 * 干三件事，全部是「使用者看不见」的：
 *
 * ① 调度复位
 *   这台表的调度写在 sysfs / dev/cpuset 里，任何一次调档（省电/性能/蓝牙模式）
 *   都会留下痕迹；进程中途被杀、或者某一档参数不适合当前负载时，这些限制会一直
 *   挂在内核上，使用者看到的就是「越用越卡，最后像卡死」。
 *   开机立刻拉回一个已知可用的状态（正常系统 4 核 1.4G / 蓝牙档 3 核 1.2G）。
 *
 * ② 防盗插件保活
 *   com.android.phone 的 PhoneApp.onCreate 会去 startService
 *   plugin.sprd.antitheft/.AntitheftService。这个插件一旦处于禁用态，
 *   电话进程**每次开机都会崩一次**（SecurityException: process is bad），
 *   然后才被 AMS 重启 —— 表现为开机慢、信号/流量要等很久才回来。
 *   这里每次开机幂等地把它恢复成 enabled（本来就启用时是空操作）。
 *
 * ③ 开机卡屏看门狗
 *   模块的 dex 在 Vector 注入的进程里要先加载，开机高峰期如果拖过 AMS 的
 *   10 秒进程启动超时，桌面会 `failed to attach → start timeout`，
 *   而开机动画只在「首帧绘制完成」后才退出 —— 于是整机永远停在第二屏。
 *   开机 40 秒后检查一次：动画还在跑就直接放行动画并把桌面拉起来。
 *   （这里不判断是不是自己造成的，任何原因卡住都救 —— 使用者不需要知道。）
 */
class BootFix : BroadcastReceiver() {

    companion object {
        /** 看门狗自己给自己发的广播。 */
        const val ACTION_WATCH = "com.mimu.ui.pro.BOOT_WATCH"

        /** 开机后多久检查一次卡屏（毫秒）。 */
        private const val WATCH_DELAY_MS = 40_000L
    }

    override fun onReceive(ctx: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                val app = ctx.applicationContext
                val pending = goAsync()
                Thread({
                    try {
                        // 第三级保底：全部 Hook 与 Root 提权停用后，开机不再写调度 / 组件 / 侧边栏。
                        if (!SystemUiGuard.masterOff()) {
                            restoreScheduling(app)
                            healSystem()
                            restoreSidebar(app)
                            dedupeSettingsEntry()
                            // 快充加速：驱动在开机/插拔后会复位成默认 400mA，
                            // 使用者开着加速就必须重新写一遍，否则「开了但没用」。
                            try {
                                ChargeBoost.apply(app)
                            } catch (_: Throwable) {
                            }
                        }
                    } catch (_: Throwable) {
                    } finally {
                        try {
                            pending.finish()
                        } catch (_: Throwable) {
                        }
                    }
                }, "mimu-bootfix").start()
                scheduleWatchdog(app)
            }

            ACTION_WATCH -> {
                val pending = goAsync()
                Thread({
                    try {
                        unstuckBoot()
                    } catch (_: Throwable) {
                    } finally {
                        try {
                            pending.finish()
                        } catch (_: Throwable) {
                        }
                    }
                }, "mimu-bootwatch").start()
            }
        }
    }

    // ---------------- ① 调度复位 ----------------

    private fun restoreScheduling(app: Context) {
        // 按使用者自己选的那一档恢复（不是硬写均衡档）
        PerfEngine.apply(PerfEngine.readMode(app), app)
    }

    // ---------------- ② 系统组件保活 ----------------

    /**
     * 幂等的系统修复。
     *
     * ★ 只用 `pm enable`，不做任何 disable —— 禁用一个系统组件带来的连锁崩溃
     *   已经踩过一次（电话进程开机崩溃、network 注册不上）。
     */
    private fun healSystem() {
        Root.exec(
            "pm enable plugin.sprd.antitheft 2>/dev/null\n" +
                "pm enable com.sprd.powersavemodelauncher 2>/dev/null\n",
            dedupKey = "bootfix_heal"
        )
    }

    // ---------------- ②'' 去掉重复的「设置二」入口 ----------------

    /**
     * 这台 ROM 的 com.android.settings 里**有两个设置首页**，都挂了 LAUNCHER：
     *   · `com.android.settings/.Settings`   —— 老 UI（使用者说的「设置一」，**要禁的就是它**）
     *   · `com.android.settings/.Settings2`  —— 新卡片式 UI（使用者要保留的）
     *
     * 症状（使用者 2026-11-15 反馈）：点图标先进「设置二」，按返回又落到「设置一」，
     * 栈里多一层，来回看着像两个设置。
     *
     * 处理：**禁用 `.Settings`（设置一）**，只留 `.Settings2`。
     *   · 实测禁用后 `am start -a android.settings.SETTINGS` 直接进 `.Settings2`，
     *     栈里只有一层；两张入口都在 Settings2 里声明了该 action，所以系统级跳转不受影响；
     *   · Settings2 是新 UI（账号头像 + 大圆角卡片），我们注入的「灵动岛」条目也还在；
     *   · 可逆：`pm enable com.android.settings/.Settings` 即可恢复；
     *   · 开机重跑一次，防止 ROM 更新 / 恢复出厂把状态还原。
     *
     * ★ 注意方向别搞反：是禁「一」留「二」。第一次我禁反了（禁了 Settings2），
     *   使用者当场指出来 —— 这里留注释防止以后再弄错。
     */
    private fun dedupeSettingsEntry() {
        Root.exec(
            "pm disable com.android.settings/.Settings 2>/dev/null\n" +
                "pm enable com.android.settings/.Settings2 2>/dev/null\n",
            dedupKey = "bootfix_settings_entry"
        )
    }

    // ---------------- ②' 侧边栏恢复 ----------------

    /**
     * 侧边栏是前台 Service 撑着的悬浮窗，**进程一重启就没了**。
     * 使用者明明开着（sidebar_on=true），重启后却要再进 App 点一次 —— 这是 bug。
     *
     * ★ 为什么在进程内直接 startForegroundService，而不是让 shell 去起：
     *   实测 `am startservice` 两条路都被挡：
     *     · shell(2000) → `Requires permission not exported from uid ...`（服务不导出）
     *     · root(0)     → `app is in background uid null`（8.0 的后台启动限制）
     *   而 BOOT_COMPLETED 广播的处理窗口内，应用本身在系统临时白名单里，
     *   这时从自己的进程里 startForegroundService 是允许的 —— 就用这条正路。
     */
    private fun restoreSidebar(app: Context) {
        // ★ 2026-12-04 修复「关掉侧边栏，开机又自己打开」。
        //
        //   bug 链：
        //     ① App 里开启 → SharedPreferences(sidebar_on)=true，属性=1
        //     ② 在侧边栏面板里点「关闭侧边栏」→ 只把属性写成 0，
        //        prefs 里的 sidebar_on 仍是 true（那是 SystemUI 进程，改 App 的 prefs 有 SELinux 风险）
        //     ③ 重启 → 这里读 prefs=true → 强行 Sidebar.set(true) → 又弹出来
        //
        //   改法：**以属性为准**。属性是 SystemUI 侧真正判断显示的开关
        //   （SidebarHook 每帧读 persist.mimupro.sidebar），也是唯一可信来源。
        //   顺手把不一致的 prefs 回写校正，避免以后别处再读到旧值。
        val propOn = try {
            val cl = Class.forName("android.os.SystemProperties")
            val get = cl.getMethod("get", String::class.java)
            (get.invoke(null, "persist.mimupro.sidebar") as? String) == "1"
        } catch (_: Throwable) {
            null   // 拿不到属性时退回偏好，别把"读不到"当成"关闭"
        }

        val on = propOn ?: Sidebar.isOn(app)

        // 属性与偏好不一致 → 说明是面板里关的，把偏好同步过来
        if (propOn != null && Sidebar.isOn(app) != propOn) {
            try {
                app.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
                    .edit().putBoolean(Sidebar.PREF_ON, propOn).apply()
            } catch (_: Throwable) {
            }
        }

        if (!on) return
        try {
            Sidebar.set(app, true)
        } catch (_: Throwable) {
        }
    }


    // ---------------- ③ 卡屏看门狗 ----------------

    private fun scheduleWatchdog(app: Context) {
        try {
            val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getBroadcast(
                app,
                1001,
                Intent(app, BootFix::class.java).setAction(ACTION_WATCH),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
            )
            am.setExact(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + WATCH_DELAY_MS, pi)
        } catch (_: Throwable) {
        }
    }

    /**
     * 开机动画还在跑 = 桌面首帧没画出来 = 卡在第二屏。
     *
     * 直接放行动画（`service.bootanim.exit=1`，init 里 bootanim 服务会自己退），
     * 再显式把 HOME 拉一次。两个动作都是幂等的，正常开机时是空操作。
     */
    private fun unstuckBoot() {
        // 一次 su 读一个属性；正常开机时 bootanim 早就 stopped，直接返回
        if (Root.prop("init.svc.bootanim", "stopped") != "running") return
        Root.exec(
            "setprop service.bootanim.exit 1\n" +
                "am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1\n" +
                "echo stuck@$(date +%H:%M:%S) >> /data/local/tmp/mimupro.state\n",
            dedupKey = "bootfix_watch"
        )
    }
}
