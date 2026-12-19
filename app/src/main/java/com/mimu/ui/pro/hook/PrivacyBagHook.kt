package com.mimu.ui.pro.hook

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook

/**
 * PrivacyBagHook —— 「隐私袋」：有应用动用相机 / 麦克风 / 定位时，屏幕正中弹一张卡。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么挂在 system_server 的 AppOpsService 上
 * ══════════════════════════════════════════════════════════════════════
 *  · 相机 / 麦克风 / 定位在 8.1 上全部走 AppOps 计数，`AppOpsService.startOperation()`
 *    是**所有应用**开始使用这些能力的唯一收口，比逐个 hook Camera/AudioRecord 稳。
 *  · 这个服务在 system_server 里，而我们的模块已经注入 system_server（无障碍守护
 *    用的同一个作用域），所以不需要额外扩作用域。
 *  · 显示窗口也用 system_server 的 context —— 它自带 INTERNAL_SYSTEM_WINDOW 权限，
 *    能直接叠 `TYPE_SYSTEM_OVERLAY`，不用申请悬浮窗授权、也不打扰使用者。
 *
 *  ★ 为什么不做成「状态栏小圆点」（小米原版形态）：
 *    8.1 的状态栏是 SystemUI 自己的布局，改它要么动 Layout，要么改图标；
 *    使用者这次明确要求「屏幕中间直接弹出来」，那就做成居中的卡片，
 *    反过来还不用碰 SystemUI 的布局（碰了出错的代价是状态栏消失）。
 *
 *  ★ 风险控制：
 *    · 只在 uid==1000 时安装；其它进程一行 return。
 *    · 参数解析全部靠「找第一个 String / 找 Op 对象」，解析不出来就 return，
 *      绝不因为看不懂签名就抛异常 —— 那会把 AppOps 调用链整个打断。
 *    · 弹窗本身失败只写日志，不影响 AppOps 的返回值。
 */
object PrivacyBagHook {

    private const val TAG = "MIMUPro/Privacy"
    private const val P_ON = "persist.mimupro.privacy_bag"

    // AppOpsManager 里的操作码（8.1 与 36 都是这几个值，属稳定常量）
    private const val OP_COARSE_LOCATION = 0
    private const val OP_FINE_LOCATION = 1
    private const val OP_GPS = 2
    private const val OP_CAMERA = 26
    private const val OP_RECORD_AUDIO = 27
    private const val ACTION_PRIVACY = "com.mimu.ui.pro.PRIVACY_OP"

    /** 操作码 → 文案。只列我们关心的，其余直接忽略（否则弹窗会太吵）。 */
    private val LABEL = mapOf(
        OP_CAMERA to "正在使用相机",
        OP_RECORD_AUDIO to "正在使用麦克风",
        OP_FINE_LOCATION to "正在获取定位",
        OP_COARSE_LOCATION to "正在获取定位",
        OP_GPS to "正在获取定位"
    )

    private val main = Handler(Looper.getMainLooper())

    /** 去重：同一应用同一权限 3 秒内只弹一次（AppOps 会连续上报很多次）。 */
    private val lastShown = HashMap<String, Long>()

    /** 当前正在显示的窗口，同一时刻只留一张卡。 */
    private var card: View? = null

    private val appOpsHooked = java.util.concurrent.atomic.AtomicBoolean(false)

    fun installAll() {
        if (Process.myUid() != Process.SYSTEM_UID) return
        if (prop(P_ON, "1") != "1") {
            Hook.log("$TAG: 已关闭（$P_ON=0）")
            return
        }
        // ★ 2026-12-19 根因修复：以前在 onHook 最早时机直接 findClass(AppOpsService)，
        //   此时 system_server 还没加载服务代码（日志实测 "找不到 AppOps 实现类"），
        //   于是整个隐私 Hook 根本没装上 —— 相机黄点当然永远不触发。
        //   现在改为先 hook boot classloader 里一定存在的 ServiceManager.addService，
        //   等系统把 "appops" 服务注册进来时，直接拿到 AppOpsService 实例的 class 再挂钩。
        try {
            val sm = Hook.findClass("android.os.ServiceManager", null)
            Hook.hookAllMethods(sm, "addService", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val name = param.args?.getOrNull(0) as? String ?: return
                        if (name == "appops") {
                            val svc = param.args?.getOrNull(1)
                            Hook.log("$TAG: addService(appops) -> ${svc?.javaClass?.name}")
                            hookAppOps(svc?.javaClass)
                        }
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG: waiting for appops via ServiceManager.addService")
        } catch (t: Throwable) {
            Hook.log("$TAG: hook ServiceManager 失败 ${t.javaClass.simpleName}: ${t.message}")
        }
        // 若模块加载较晚、appops 已经注册过，直接向 ServiceManager 取本地实例补挂
        try {
            val sm = Hook.findClass("android.os.ServiceManager", null)
            val gm = sm.getDeclaredMethod("getService", String::class.java)
            gm.isAccessible = true
            val svc = gm.invoke(null, "appops")
            if (svc != null) {
                Hook.log("$TAG: existing appops ${svc.javaClass.name}")
                hookAppOps(svc.javaClass)
            } else {
                Hook.log("$TAG: appops not registered yet")
            }
        } catch (t: Throwable) {
            Hook.log("$TAG: getService(appops) 失败 ${t.javaClass.simpleName}: ${t.message}")
        }
        // 旧路径兜底（已经加载到 boot classloader 的 ROM 可用）
        try {
            hookAppOps(findAppOps())
        } catch (_: Throwable) {
        }
    }

    private fun hookAppOps(cls: Class<*>?) {
        if (cls == null) {
            Hook.log("$TAG: hookAppOps cls=null")
            return
        }
        if (!cls.name.contains("AppOpsService")) {
            Hook.log("$TAG: skip non-AppOps ${cls.name}")
            return
        }
        if (!appOpsHooked.compareAndSet(false, true)) return
        try {
            Hook.hookAllMethods(cls, "startOperation", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        onStart(param.thisObject, param.args)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.hookAllMethods(cls, "finishOperation", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        onFinish(param.thisObject, param.args)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG: ${cls.name}.startOperation / finishOperation hooked")
            try {
                val sig = cls.declaredMethods
                    .filter { it.name.contains("Operation") || it.name.startsWith("startOp") || it.name.startsWith("finishOp") }
                    .joinToString("; ") { m -> m.name + "(" + m.parameterTypes.joinToString(",") { it.simpleName } + ")" }
                Hook.log("$TAG: methods = $sig")
            } catch (_: Throwable) {
            }
        } catch (t: Throwable) {
            appOpsHooked.set(false)
            Hook.log("$TAG: hook 失败 ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * 找 AppOpsService 的实现类。
     *
     * ★ 这台 ROM 上按类名反射**全部失败**（踩了两次）：
     *   · `/system/framework/services.jar` 只有 304 字节 —— 服务代码被拆到别的 jar，
     *     `Class.forName("com.android.server.AppOpsService")` 直接 ClassNotFound；
     *   · 退一步向 `ServiceManager.getService("appops")` 要实例，拿回来的是
     *     `android.os.BinderProxy`（代理，不是实现类），挂上去等于没挂（日志还假装成功）。
     *   最终方案：用 `dalvik.system.VMDebug.getLoadedClasses()` 枚举**已加载的类**，
     *   在 system_server 里按名字后缀找 `AppOpsService`。类一定已经加载（服务在跑），
     *   所以这条路不依赖 jar 布局，也不依赖包名。
     */
    private fun findAppOps(): Class<*>? {
        // 已用 `grep AppOpsService services.vdex` 在本机确认：类名就是
        // `com.android.server.AppOpsService`（另有 `AppOpsServiceUtils`）。
        // 之前我这里多写了一层「方法存在性检查」，用 declaredMethods 触发参数类型解析，
        // 一旦有类型解析不了就抛错、被 catch 成 false —— 于是明明找到了类却被跳过，
        // 日志还是「找不到实现类」。去掉这层门槛，直接交给 hookAllMethods。
        for (name in arrayOf(
            "com.android.server.AppOpsService",
            "com.android.server.appop.AppOpsService"
        )) {
            try {
                return Hook.findClass(name, null)
            } catch (_: Throwable) {
            }
        }
        // 兜底：枚举已加载的类（VMDebug 是 @hide，部分 ROM 会禁）
        try {
            val cls = Class.forName("dalvik.system.VMDebug")
            val m = cls.getDeclaredMethod("getLoadedClasses")
            m.isAccessible = true
            val arr = m.invoke(null) as? Array<*> ?: return null
            for (c in arr) {
                val k = c as? Class<*> ?: continue
                if (k.name.endsWith("AppOpsService")) return k
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private class OpInfo(val code: Int, val uid: Int, val pkg: String)

    /**
     * 从 AppOpsService 的方法参数里尽力认出 (操作码, uid, 包名)。
     *
     * 8.1 上 startOperation / finishOperation 各有三个重载：
     *   (Op op, int uid, String packageName, ...)
     *   (IBinder clientId, Op op, int uid, String pkg, ...)
     *   (int code, int uid, String packageName)
     * 共同的规律：**一定有一个 String 包名**，其它按类型挑。
     */
    private fun parse(args: Array<Any?>?): OpInfo? {
        if (args == null || args.isEmpty()) return null
        var pkg: String? = null
        var opCode = -1
        var uid = -1
        val ints = ArrayList<Int>()
        for (a in args) {
            when (a) {
                is String -> if (pkg == null) pkg = a
                is Int -> ints.add(a)
                null -> {
                }
                else -> {
                    // Op 对象（AppOpsManager.Op）里带真正的操作码
                    if (a.javaClass.name.contains("AppOpsManager\$Op")) {
                        opCode = intField(a, "mOp", -1)
                    }
                }
            }
        }
        if (pkg == null) return null
        if (opCode < 0) {
            // 没有 Op 对象：按「先 code 后 uid」的顺序取（三个重载都是这个顺序）
            if (ints.size >= 2) {
                opCode = ints[0]
                uid = ints[1]
            } else if (ints.size == 1) {
                opCode = ints[0]
            }
        } else if (ints.isNotEmpty()) {
            uid = ints[0]
        }
        if (opCode < 0) return null
        return OpInfo(opCode, uid, pkg!!)
    }

    private fun onStart(service: Any?, args: Array<Any?>?) {
        val info = parse(args) ?: return
        if (info.pkg == "android" || info.pkg == "com.mimu.ui.pro") return

        // ★ 2026-12-19 灵动岛重写：相机不再弹屏幕中央的卡片，改为通知灵动岛亮黄点。
        if (info.code == OP_CAMERA) {
            Hook.log("$TAG: start camera pkg=${info.pkg} uid=${info.uid}")
            handleCamera(true, info.pkg, contextOf(service))
            return
        }
        val text = LABEL[info.code] ?: return

        val key = "${info.pkg}|${info.code}"
        val now = System.currentTimeMillis()
        val prev = lastShown[key] ?: 0L
        if (now - prev < 3000L) return
        lastShown[key] = now

        val ctx = contextOf(service) ?: return
        main.post { show(ctx, info.pkg, text) }
    }

    private fun onFinish(service: Any?, args: Array<Any?>?) {
        val info = parse(args) ?: return
        if (info.code != OP_CAMERA) return
        if (info.pkg == "android" || info.pkg == "com.mimu.ui.pro") return
        Hook.log("$TAG: finish camera pkg=${info.pkg} uid=${info.uid}")
        handleCamera(false, info.pkg, contextOf(service))
    }

    /**
     * 相机开关的计数 + 广播。
     * 为什么要计数：同一个应用可能连续 startOperation 好几次、finishOperation 只调一次；
     * 以「0→1 才通知开、1→0 才通知关」为准，岛上的黄点才不会一闪一闪。
     */
    private val camCounts = HashMap<String, Int>()

    private fun handleCamera(start: Boolean, pkg: String, ctx: Context?) {
        var change = 0
        synchronized(camCounts) {
            val cur = camCounts[pkg] ?: 0
            if (start) {
                camCounts[pkg] = cur + 1
                if (cur == 0) change = 1
            } else {
                if (cur <= 1) {
                    camCounts.remove(pkg)
                    change = -1
                } else {
                    camCounts[pkg] = cur - 1
                }
            }
        }
        if (change == 0) return
        val c = ctx ?: run {
            Hook.log("$TAG: camera ctx=null pkg=$pkg change=$change")
            return
        }
        try {
            // ★ 2026-12-19 实时性修复：普通广播会排在后台广播队列里，手表上实测能延迟 1 分钟！
            //   加 FLAG_RECEIVER_FOREGROUND 走前台队列，SystemUI 的动态接收器几乎立刻收到。
            c.sendBroadcast(
                Intent(ACTION_PRIVACY)
                    .putExtra("op", OP_CAMERA)
                    .putExtra("on", change > 0)
                    .putExtra("pkg", pkg)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            )
            Hook.log("$TAG: camera broadcast on=${change > 0} pkg=$pkg")
        } catch (t: Throwable) {
            Hook.log("$TAG: 相机广播失败 ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    // ------------------------------------------------------------------
    //  窗口
    // ------------------------------------------------------------------

    @SuppressLint("RtlHardcoded")
    private fun show(ctx: Context, pkg: String, text: String) {
        try {
            removeCard()
            val pm = ctx.packageManager
            val appLabel = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Throwable) {
                pkg
            }
            val icon = try {
                pm.getApplicationIcon(pkg)
            } catch (_: Throwable) {
                null
            }

            val density = ctx.resources.displayMetrics.density
            fun dp(v: Int) = (v * density).toInt()

            // 卡片：深色半透明底 + 大圆角，靠内容撑开（不设固定宽度，长包名也不会被裁）
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(11), dp(16), dp(11))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.parseColor("#E6202124"))
                }
                elevation = dp(6).toFloat()
            }

            if (icon != null) {
                row.addView(
                    ImageView(ctx).apply { setImageDrawable(icon) },
                    LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(10) }
                )
            }

            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(ctx).apply {
                this.text = appLabel
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
            })
            col.addView(TextView(ctx).apply {
                this.text = text
                setTextColor(Color.parseColor("#B8FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            })
            row.addView(col)

            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
            }

            // 入场：从 0.9 弹到 1（和灵动通知用同一套曲线，观感统一）
            row.alpha = 0f
            row.scaleX = 0.9f
            row.scaleY = 0.9f

            wm.addView(row, lp)
            card = row

            row.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(220)
                .start()

            // 2.2 秒后淡出并移除（不留常驻窗口，避免挡屏幕/耗电）
            row.postDelayed({
                try {
                    row.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f)
                        .setDuration(180)
                        .withEndAction { removeCard() }
                        .start()
                } catch (_: Throwable) {
                    removeCard()
                }
            }, 2200)
        } catch (t: Throwable) {
            Hook.log("$TAG: 显示失败 ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun removeCard() {
        val v = card ?: return
        card = null
        try {
            val ctx = v.context
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(v)
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------
    //  小工具
    // ------------------------------------------------------------------

    /** 从 AppOpsService 拿 Context；拿不到就退回 system context。 */
    private fun contextOf(service: Any?): Context? {
        try {
            if (service != null) {
                val f = service.javaClass.getDeclaredField("mContext")
                f.isAccessible = true
                (f.get(service) as? Context)?.let { return it }
            }
        } catch (_: Throwable) {
        }
        return try {
            val c = Class.forName("android.app.ActivityThread")
            val m = c.getDeclaredMethod("currentActivityThread")
            m.isAccessible = true
            val at = m.invoke(null) ?: return null
            val g = at.javaClass.getDeclaredMethod("getSystemContext")
            g.isAccessible = true
            g.invoke(at) as? Context
        } catch (_: Throwable) {
            null
        }
    }

    private fun intField(obj: Any, name: String, def: Int): Int = try {
        val f = obj.javaClass.getDeclaredField(name)
        f.isAccessible = true
        (f.get(obj) as? Int) ?: def
    } catch (_: Throwable) {
        def
    }

    private fun prop(key: String, def: String): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, def) as? String) ?: def
    } catch (_: Throwable) {
        def
    }
}
