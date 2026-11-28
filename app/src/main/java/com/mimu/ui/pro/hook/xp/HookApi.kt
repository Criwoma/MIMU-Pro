package com.mimu.ui.pro.hook.xp

import java.lang.reflect.Executable

/**
 * 统一 Hook 门面 —— 业务 Hook 只依赖这一层，运行时由 MimuBootstrap 注入
 * Engine101（libxposed 101 责任链）或 EngineLegacy（XposedBridge 兼容层，供 API 100 回落）。
 *
 * 形状刻意与 de.robv.android.xposed.XC_MethodHook 保持一致，
 * 这样 5 个业务 Hook 文件可以只换 import / 类名，逻辑零改动。
 */
/**
 * 钩子优先级 —— 直接对应 libxposed 101 的 PRIORITY_HIGHEST / PRIORITY_DEFAULT / PRIORITY_LOWEST。
 *
 * 为什么业务层需要它（101 之前做不到）：
 *   · **HIGHEST**：必须抢在 ROM 逻辑之前拦下的点。比如压掉系统灵动通知（Dialog.show）、
 *     拦防盗服务启动（startServiceCommon）——晚一步就来不及了。
 *   · **LOWEST**：要读到别人改过的结果（观察型钩子）。
 *   · legacy 引擎（XposedBridge）只有固定优先级，会忽略这个字段，行为保持不变。
 */
enum class HookPriority { LOWEST, DEFAULT, HIGHEST }

open class MethodHook {

    /** 谁先跑。默认 DEFAULT，绝大多数钩子不需要动它。 */
    open val priority: HookPriority get() = HookPriority.DEFAULT

    /**
     * 钩子的稳定名字（libxposed API 101 的 `HookBuilder.setId`）。
     *
     * ★ 2026-11-20 并进来的 101 特性之一。
     *   以前所有钩子在框架里都是匿名的：Vector/LSPosed 的钩子列表里只显示
     *   "某方法被 hook"，出了冲突根本分不清是谁挂的，只能靠翻日志猜。
     *   给了 id 之后：
     *     · 管理器里直接显示这个名字；
     *     · 日志里能看出"同一方法上我们有几个钩子"；
     *     · 以后要做「运行时卸载某个功能」也有据可依（`Hook.unhook` 按 id 找）。
     *
     * 返回 null 表示不设置 —— legacy 引擎没有这个概念，会自动忽略。
     */
    open val id: String? get() = null

    class MethodHookParam(
        var thisObject: Any?,
        var args: Array<Any?>,
        result: Any? = null
    ) {
        private var _result: Any? = result

        /**
         * 对齐 XposedBridge 语义：before 里给 result 赋值即短路原方法。
         * 现有业务代码用 `param.result = null` 阻止 Dialog.dismiss / ahe 之类的方法执行。
         */
        var returnEarly = false
            private set

        var result: Any?
            get() = _result
            set(value) {
                _result = value
                returnEarly = true
            }

        /** 引擎内部用：记录原方法返回值，不触发短路。 */
        fun adoptOriginal(v: Any?) {
            _result = v
        }
    }

    open fun beforeHookedMethod(param: MethodHookParam) {}
    open fun afterHookedMethod(param: MethodHookParam) {}
}

interface HookEngine {
    val name: String
    fun log(msg: String)
    fun findClass(name: String, classLoader: ClassLoader? = null): Class<*>
    fun hookAllMethods(cls: Class<*>, methodName: String, cb: MethodHook)
    fun hookAllConstructors(cls: Class<*>, cb: MethodHook)
    fun hookMethod(m: Executable, cb: MethodHook)
    /**
     * 绕过所有钩子，直接调用原方法。
     *
     * 101 用 `XposedInterface.getInvoker(m).setType(ORIGIN).invoke(...)` 实现
     * （真正的「原始实现」，不会再次进入责任链）；
     * legacy 引擎退化成反射调用（会再次触发已装的钩子，所以只用于纯读取）。
     */
    fun invokeOriginal(obj: Any?, m: Executable, vararg args: Any?): Any?
    fun getObjectField(obj: Any, fieldName: String): Any?
    fun setObjectField(obj: Any, fieldName: String, value: Any?)
    fun callMethod(obj: Any, name: String, vararg args: Any?): Any?
}

/** 全局门面。引擎未安装时日志静默丢掉，绝不因为探测阶段把宿主进程掀掉。 */
object Hook : HookEngine {

    @Volatile private var engine: HookEngine? = null

    fun install(e: HookEngine) {
        engine = e
    }

    private fun e(): HookEngine = engine ?: throw IllegalStateException("Hook engine not installed")

    override val name: String get() = engine?.name ?: "unset"

    override fun log(msg: String) {
        try {
            e().log(msg)
        } catch (_: Throwable) {
            android.util.Log.i("MIMUPro", msg)
        }
    }

    override fun findClass(name: String, classLoader: ClassLoader?): Class<*> =
        e().findClass(name, classLoader)

    override fun hookAllMethods(cls: Class<*>, methodName: String, cb: MethodHook) =
        e().hookAllMethods(cls, methodName, cb)

    override fun hookAllConstructors(cls: Class<*>, cb: MethodHook) =
        e().hookAllConstructors(cls, cb)

    override fun hookMethod(m: Executable, cb: MethodHook) = e().hookMethod(m, cb)

    override fun invokeOriginal(obj: Any?, m: Executable, vararg args: Any?): Any? =
        e().invokeOriginal(obj, m, *args)

    override fun getObjectField(obj: Any, fieldName: String): Any? =
        e().getObjectField(obj, fieldName)

    override fun setObjectField(obj: Any, fieldName: String, value: Any?) =
        e().setObjectField(obj, fieldName, value)

    override fun callMethod(obj: Any, name: String, vararg args: Any?): Any? =
        e().callMethod(obj, name, *args)
}
