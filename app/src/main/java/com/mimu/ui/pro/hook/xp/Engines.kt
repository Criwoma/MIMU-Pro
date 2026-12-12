package com.mimu.ui.pro.hook.xp

import android.util.Log
import com.mimu.ui.pro.hook.HookEntry
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean

// =====================================================================
//  EngineLegacy —— API 100 / rovo89 兼容层
//  100 时代的框架仍然提供 de.robv.android.xposed.*；Vector 2.x 对
//  target < 102 的模块也仍允许调用 legacy API（API 102 才明令禁止）。
// =====================================================================
object EngineLegacy : HookEngine {

    override val name = "xposed-bridge-100"

    override fun log(msg: String) {
        try {
            XposedBridge.log(msg)
        } catch (_: Throwable) {
            Log.i("MIMUPro", msg)
        }
    }

    override fun findClass(name: String, classLoader: ClassLoader?): Class<*> =
        XposedHelpers.findClass(name, classLoader)

    override fun hookAllMethods(cls: Class<*>, methodName: String, cb: MethodHook) {
        XposedBridge.hookAllMethods(cls, methodName, toLegacy(cb))
    }

    override fun hookAllConstructors(cls: Class<*>, cb: MethodHook) {
        XposedBridge.hookAllConstructors(cls, toLegacy(cb))
    }

    override fun hookMethod(m: Executable, cb: MethodHook) {
        XposedBridge.hookMethod(m as Member, toLegacy(cb))
    }

    override fun getObjectField(obj: Any, fieldName: String): Any? =
        XposedHelpers.getObjectField(obj, fieldName)

    override fun setObjectField(obj: Any, fieldName: String, value: Any?) =
        XposedHelpers.setObjectField(obj, fieldName, value)

    override fun callMethod(obj: Any, name: String, vararg args: Any?): Any? =
        XposedHelpers.callMethod(obj, name, *args)

    /**
     * legacy 只有反射。注意：反射会**再次进入**已装钩子（XposedBridge 改的是方法体），
     * 所以这里只适合"要一个原始值"的读取场景，别拿它做副作用调用。
     */
    override fun invokeOriginal(obj: Any?, m: Executable, vararg args: Any?): Any? {
        m.isAccessible = true
        return try {
            when (m) {
                is Method -> m.invoke(obj, *args)
                is java.lang.reflect.Constructor<*> -> m.newInstance(*args)
                else -> null
            }
        } catch (t: java.lang.reflect.InvocationTargetException) {
            throw t.targetException ?: t
        }
    }

    private fun toLegacy(cb: MethodHook): XC_MethodHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(lp: XC_MethodHook.MethodHookParam) {
            val p = MethodHook.MethodHookParam(lp.thisObject, lp.args)
            cb.beforeHookedMethod(p)
            // 参数可能被改写，逐项写回
            try {
                for (i in p.args.indices) lp.args[i] = p.args[i]
            } catch (_: Throwable) {
            }
            if (p.returnEarly) lp.result = p.result
        }

        override fun afterHookedMethod(lp: XC_MethodHook.MethodHookParam) {
            val p = MethodHook.MethodHookParam(lp.thisObject, lp.args)
            p.adoptOriginal(lp.result)
            cb.afterHookedMethod(p)
            if (p.returnEarly) lp.result = p.result
        }
    }
}

// =====================================================================
//  Engine101 —— libxposed API 101 责任链
//  ★ 这个类只在 XpProbe 探测成功后才会被实例化/链接，
//    因此框架只有 API 100 时不会因为 101 的类签名差异直接 VerifyError。
// =====================================================================
object Engine101 : HookEngine {

    override val name = "libxposed-101"

    @Volatile private var base: XposedInterface? = null

    fun attach(b: Any) {
        base = b as XposedInterface
    }

    private fun b(): XposedInterface = base ?: error("Engine101 not attached")

    /**
     * 101 才有的框架自报信息。用来在日志里证明"确实跑在 101 上"，
     * 而不是靠猜版本号 —— 探测仍然只看行为（见 XpProbe）。
     */
    fun frameworkInfo(): String = try {
        val i = b()
        "${i.frameworkName} ${i.frameworkVersion}" +
                " (code=${i.frameworkVersionCode}, api=${i.getApiVersion()})"
    } catch (t: Throwable) {
        "unknown(${t.javaClass.simpleName})"
    }

    override fun log(msg: String) {
        try {
            b().log(Log.INFO, "MIMUPro", msg)
        } catch (_: Throwable) {
            Log.i("MIMUPro", msg)
        }
    }

    override fun findClass(name: String, classLoader: ClassLoader?): Class<*> {
        // 101 不注入 zygote，framework 类从系统/boot classloader 取；
        // 宿主 app 类用业务代码传进来的 classLoader。
        val candidates = arrayOf(
            classLoader,
            ClassLoader.getSystemClassLoader(),
            XposedModule::class.java.classLoader,
            null
        )
        for (cl in candidates) {
            try {
                return Class.forName(name, false, cl)
            } catch (_: Throwable) {
            }
        }
        throw ClassNotFoundException(name)
    }

    override fun hookAllMethods(cls: Class<*>, methodName: String, cb: MethodHook) {
        for (m in cls.declaredMethods) {
            if (m.name != methodName) continue
            if (Modifier.isAbstract(m.modifiers)) continue
            try {
                hookMethod(m, cb)
            } catch (_: Throwable) {
            }
        }
    }

    override fun hookAllConstructors(cls: Class<*>, cb: MethodHook) {
        for (c in cls.declaredConstructors) {
            try {
                hookMethod(c, cb)
            } catch (_: Throwable) {
            }
        }
    }

    override fun hookMethod(m: Executable, cb: MethodHook) {
        val hooker = XposedInterface.Hooker { chain ->
            val list = chain.args
            val p = MethodHook.MethodHookParam(
                chain.thisObject,
                Array(list.size) { i -> list[i] }
            )
            cb.beforeHookedMethod(p)
            if (p.returnEarly) {
                p.result
            } else {
                @Suppress("UNCHECKED_CAST")
                val r = try {
                    chain.proceed(p.args as Array<Any>)
                } catch (t: Throwable) {
                    throw t
                }
                p.adoptOriginal(r)
                cb.afterHookedMethod(p)
                p.result
            }
        }
        // ★ 101 的两个关键能力：
        //   ① 逐钩子优先级 —— 必须抢在 ROM 之前跑的点（压系统岛、拦防盗服务）用 HIGHEST；
        //   ② ExceptionMode.PROTECTIVE —— 钩子里抛异常只记录、不会掀掉宿主进程。
        //      这是把 system_server / SystemUI 交给我们之后最重要的一道保险。
        val prio = when (cb.priority) {
            HookPriority.HIGHEST -> XposedInterface.PRIORITY_HIGHEST
            HookPriority.LOWEST -> XposedInterface.PRIORITY_LOWEST
            HookPriority.DEFAULT -> XposedInterface.PRIORITY_DEFAULT
        }
        // ★ 钩子命名（`HookBuilder.setId`）：
        //   这个方法**只有 API 102+ 才有**，本机的 libxposed 依赖钉的是 101.0.1，
        //   直接调会编译不过（Unresolved reference: setId —— 实测）。
        //   所以走反射：框架有就设上，没有就跳过。这样同一份代码在 101 和 102
        //   上都能跑，将来把依赖升到 102 也不用回来改这里。
        var builder: XposedInterface.HookBuilder = b().hook(m)
            .setPriority(prio)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        cb.id?.let { hid ->
            runCatching {
                val setId = builder.javaClass.getMethod("setId", String::class.java)
                (setId.invoke(builder, hid) as? XposedInterface.HookBuilder)
                    ?.let { builder = it }
            }
        }
        builder.intercept(hooker)
    }

    /**
     * 101 的 Invoker：真正的「原始实现」，不会再进入责任链。
     * Type.ORIGIN 表示从原方法入口执行（不是从链中间）。
     */
    override fun invokeOriginal(obj: Any?, m: Executable, vararg args: Any?): Any? {
        val mm = m as? Method ?: return null
        return b().getInvoker(mm)
            .setType(XposedInterface.Invoker.Type.ORIGIN)
            .invoke(obj, *args)
    }

    override fun getObjectField(obj: Any, fieldName: String): Any? =
        fieldOf(obj, fieldName).get(obj)

    override fun setObjectField(obj: Any, fieldName: String, value: Any?) =
        fieldOf(obj, fieldName).set(obj, value)

    private fun fieldOf(obj: Any, name: String): Field {
        var c: Class<*>? = obj.javaClass
        while (c != null) {
            try {
                return c.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: Throwable) {
            }
            c = c.superclass
        }
        throw NoSuchFieldException(name)
    }

    override fun callMethod(obj: Any, name: String, vararg args: Any?): Any? {
        var c: Class<*>? = obj.javaClass
        while (c != null) {
            for (m in c.declaredMethods) {
                if (m.name != name || m.parameterTypes.size != args.size) continue
                return try {
                    m.isAccessible = true
                    m.invoke(obj, *args)
                } catch (_: Throwable) {
                    null
                }
            }
            c = c.superclass
        }
        throw NoSuchMethodException(name)
    }
}

// =====================================================================
//  XpProbe —— 不看版本号，用 101 新引入的「责任链 Hook」做真实行为测试
// =====================================================================
object XpProbe {

    private const val MARK = "MIMU-PROBE-101"

    @JvmStatic
    fun probeTarget(v: Int): Int = v

    /**
     * API 100 是回调式 XposedInterface，没有
     * hook(Executable) -> HookBuilder.setPriority/setExceptionMode/intercept(Hooker)
     * 这条责任链，Chain 上也没有 getArgs()/proceed()/getExecutable()/getThisObject()。
     *
     * 这里真的挂一个钩子、真的调用一次、真的检查拦截与返回值改写。
     * 任何 LinkageError / NoSuchMethodError / 钩子没触发 / 结果不对，一律判为「不支持 101」。
     * 全程反射，避免在 100 框架上链接 101 专属类型。
     *
     * ★ 2026-11-13 修正：探测目标必须换成**系统类**的方法。
     *   原来 hook 的是本模块自己的 XpProbe.probeTarget，Vector 允许加载模块但拒绝
     *   hook 模块自身 dex 里的方法，于是钩子永远不触发，探测一律回落 legacy。
     *   现在优先 hook android.os.Build.getRadioVersion()（静态、冷门、无副作用），
     *   失败再退回模块内方法（兼容那些允许自 hook 的实现）。
     */
    fun probe(base: Any): Boolean {
        val target = pickTarget() ?: run {
            Hook.log("MIMUPro/probe: no target method")
            return false
        }
        var handle: Any? = null
        var step = "init"
        try {
            step = "hook(Executable)"
            val hookM = findMethod(base.javaClass, "hook", 1) ?: run {
                Hook.log("MIMUPro/probe: XposedInterface.hook(Executable) 不存在 → API 100")
                return false
            }
            if (!Executable::class.java.isAssignableFrom(hookM.parameterTypes[0])) return false

            val builder = hookM.invoke(base, target.first) ?: return false

            step = "HookBuilder 能力"
            val setPriority = findMethod(builder.javaClass, "setPriority", 1)
            val setExceptionMode = findMethod(builder.javaClass, "setExceptionMode", 1)
            val intercept = findMethod(builder.javaClass, "intercept", 1)
            if (setPriority == null || setExceptionMode == null || intercept == null) {
                Hook.log(
                    "MIMUPro/probe: builder 缺 " +
                            listOfNotNull(
                                setPriority ?: "setPriority",
                                setExceptionMode ?: "setExceptionMode",
                                intercept ?: "intercept"
                            ).joinToString(",")
                )
                return false
            }

            val hookerIface = try {
                Class.forName(
                    "io.github.libxposed.api.XposedInterface\$Hooker",
                    false, base.javaClass.classLoader
                )
            } catch (_: Throwable) {
                Hook.log("MIMUPro/probe: Hooker 接口不存在")
                return false
            }
            if (!hookerIface.isInterface) return false

            val fired = AtomicBoolean(false)
            val chainComplete = AtomicBoolean(false)
            val proxy = Proxy.newProxyInstance(
                XpProbe::class.java.classLoader,
                arrayOf(hookerIface),
                InvocationHandler { _, method, args ->
                    if (method.name != "intercept" || args == null || args.isEmpty()) {
                        return@InvocationHandler null
                    }
                    fired.set(true)
                    val chain = args[0] ?: return@InvocationHandler null
                    chainComplete.set(
                        findMethod(chain.javaClass, "getArgs", 0) != null &&
                                findMethod(chain.javaClass, "getExecutable", 0) != null &&
                                findMethod(chain.javaClass, "getThisObject", 0) != null &&
                                findMethod(chain.javaClass, "proceed", 0) != null
                    )
                    // 返回哨兵值：只有钩子真的生效，调用方才会拿到它
                    MARK
                }
            )

            setPriority.invoke(builder, 50)
            val enumCls = setExceptionMode.parameterTypes[0]
            val protective = enumCls.enumConstants?.firstOrNull {
                (it as? Enum<*>)?.name == "PROTECTIVE"
            } ?: return false
            setExceptionMode.invoke(builder, protective)

            step = "intercept"
            handle = intercept.invoke(builder, proxy) ?: return false

            step = "真实调用"
            val got = target.second()
            val ok = got == MARK && fired.get() && chainComplete.get()
            Hook.log(
                "MIMUPro/probe: 101 ${
                    if (ok) "可用" else "不可用"
                }（fired=${fired.get()} chain=${chainComplete.get()} got=${got?.javaClass?.simpleName}）"
            )
            return ok
        } catch (t: Throwable) {
            Hook.log("MIMUPro/probe: 在 [$step] 失败 → ${t.javaClass.simpleName}: ${t.message}")
            return false
        } finally {
            try {
                handle?.let { findMethod(it.javaClass, "unhook", 0)?.invoke(it) }
            } catch (_: Throwable) {
            }
        }
    }

    /** 优先系统类上的冷门静态方法；拿不到再用模块内的方法。 */
    private fun pickTarget(): Pair<Executable, () -> Any?>? {
        try {
            val m = Class.forName("android.os.Build")
                .getDeclaredMethod("getRadioVersion")
            return m to { m.invoke(null) }
        } catch (_: Throwable) {
        }
        try {
            val m = XpProbe::class.java
                .getDeclaredMethod("probeTarget", Int::class.javaPrimitiveType!!)
            return m to { m.invoke(null, 41) }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun findMethod(c: Class<*>, name: String, argc: Int): Method? = try {
        c.methods.firstOrNull { it.name == name && it.parameterTypes.size == argc }
    } catch (_: Throwable) {
        null
    }
}

// =====================================================================
//  MimuBootstrap —— 两个入口共用，探测完成即选引擎并装配业务 Hook
// =====================================================================
object MimuBootstrap {

    private val engineDone = AtomicBoolean(false)
    private val hooksDone = AtomicBoolean(false)

    @Volatile var engineName = "unset"
        private set

    /** base 为 null 表示走的是 legacy xposed_init 入口（拿不到 XposedInterface）。 */
    fun install(base: Any?, from: String, pkgHint: String? = null) {
        if (engineDone.compareAndSet(false, true)) {
            val e = if (base != null && XpProbe.probe(base)) {
                try {
                    Engine101.attach(base)
                    Engine101
                } catch (_: Throwable) {
                    EngineLegacy
                }
            } else {
                if (base == null) {
                    Hook.log(
                        "MIMUPro: 101 不可用 —— 框架加载了现代入口但没调用 attachFramework，" +
                                "拿不到 XposedInterface；改用 legacy 兼容层"
                    )
                } else {
                    Hook.log("MIMUPro: 101 不可用 —— 责任链行为探测未通过；改用 legacy 兼容层")
                }
                EngineLegacy
            }
            Hook.install(e)
            engineName = e.name
            // ★ 2026-11-20：把引擎信息落到系统属性上，给「开发者选项」读。
            //   原因：引擎名只活在**被注入的进程**里（system_server / systemui），
            //   App 自己的进程根本不知道 —— 开发者选项里那三行以前只能写"见日志"。
            //   SystemProperties 是全局的，写一次全机可见。
            //   权限：system_server / SystemUI 能写 persist.*；
            //   普通进程（如桌面）会抛 SecurityException，runCatching 吞掉即可 ——
            //   只要有一个高权限进程写成功，值就是对的。
            runCatching {
                val sp = Class.forName("android.os.SystemProperties")
                val set = sp.getMethod(
                    "set", String::class.java, String::class.java
                )
                set.invoke(null, "persist.mimupro.engine", engineName)
                set.invoke(null, "persist.mimupro.entry", from)
            }
            val extra = if (e === Engine101) " | framework=" + Engine101.frameworkInfo() else ""
            Hook.log(
                "MIMUPro: engine=$engineName, entry=$from (behavior probe, no version read)$extra"
            )
        }
        if (hooksDone.compareAndSet(false, true)) {
            // pkgHint 由现代入口（PackageLoadedParam.packageName）带下来，
            // 只有它才知道"这一进程是谁"；legacy 入口传 null，由 HookEntry 自己读 /proc。
            HookEntry.installAllHooks(pkgHint)
        }
    }
}
