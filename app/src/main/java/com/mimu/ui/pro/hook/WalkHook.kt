package com.mimu.ui.pro.hook

import android.app.Activity
import android.content.Context
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook

/**
 * WalkHook —— 改写系统计步应用（Walk）显示的步数。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么在"应用自己"里改它的偏好，而不是从外面直接改文件
 * ══════════════════════════════════════════════════════════════════════
 *  1. 直接改 `/data/data/com.hsc.walk/shared_prefs/walk.xml` 会被 SELinux 挡住
 *     （root 上下文是 magisk，写不进 app_data_file），试过 cp/cat 都是 Permission denied；
 *  2. 从应用进程里用 `getSharedPreferences` 写，走的是它自己的权限与标签，
 *     不碰文件系统权限，也不会把 SELinux 标签弄坏；
 *  3. 光写不够：应用保存时会用真实步数覆盖回去，所以读取也要拦
 *     （getInt 对 WeekValues* 直接给设定值）；
 *  4. 写的是**同一份数据源**：界面、周视图、每日汇总都从这份偏好里读，
 *     所以改一处，整页一起变，不需要逐个控件去糊。
 *
 * ★ 数据形状（真机读出来的）：
 *     shared_prefs/walk.xml 里 WeekValues1…WeekValues7 是一个七天的环形数组，
 *     time 是最后一次保存的时间戳，TargetStepCount 是目标步数（4600）。
 *   要"看起来走了多少步"，改 WeekValues* 即可；目标值不动，
 *   这样圆环的完成度也会跟着新步数变化，观感是自洽的。
 *
 * ★ 钩在 onCreate 的 before：应用在 onCreate 里就去读偏好并填界面，
 *   晚一步写就只会在下一次启动才生效。
 *
 * ★ 开关是系统属性 persist.mimupro.walk_steps：
 *   空/0 = 关闭（不做任何事）；正整数 = 每次打开计步应用都写成这个值。
 */
object WalkHook {

    private const val P_STEPS = "persist.mimupro.walk_steps"
    private const val TAG = "MIMUPro/WalkSteps"
    private const val PKG = "com.hsc.walk"

    fun installAll() {
        try {
            val cls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(cls, "onCreate", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (act.packageName != PKG) return
                        val target = target()
                        if (target <= 0) return
                        write(act, target)
                    } catch (_: Throwable) {
                    }
                }
            })
            // ★ 光写不拦是不够的：真机验证时数据确实写进去了（日志 write ok=true），
            //   但应用退出/保存时会用真实步数把自己那份偏好覆盖回去，
            //   界面上的数字转眼又变回原样 —— 看起来就像"注入没用"。
            //   所以再拦一层读取：只要是 WeekValues* 这个键，直接给设定值。
            val impl = Hook.findClass("android.app.SharedPreferencesImpl", null)
            Hook.hookAllMethods(impl, "getInt", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val t = target()
                        if (t <= 0) return
                        val key = param.args.firstOrNull() as? String ?: return
                        if (key.startsWith("WeekValues")) param.result = t
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG installed")
        } catch (t: Throwable) {
            Hook.log("$TAG install failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** 写入七天的环形数组；顺带把时间戳刷新成当前，周视图不会显示成旧数据。 */
    private fun write(ctx: Context, target: Int) {
        val sp = ctx.getSharedPreferences("walk", Context.MODE_PRIVATE)
        val e = sp.edit()
        for (i in 1..7) e.putInt("WeekValues$i", target)
        e.putLong("time", System.currentTimeMillis())
        val ok = e.commit()
        // commit 而不是 apply：必须在 onCreate 读之前落到文件，apply 是异步的
        Hook.log("$TAG write $target ok=$ok")
    }

    private fun target(): Int = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        ((m.invoke(null, P_STEPS, "0") as? String) ?: "0").toIntOrNull() ?: 0
    } catch (_: Throwable) {
        0
    }
}
