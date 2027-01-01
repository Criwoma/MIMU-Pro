package com.mimu.ui.pro.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.mimu.ui.pro.core.SettingsShortcut
import com.mimu.ui.pro.hook.xp.MethodHook
import com.mimu.ui.pro.hook.xp.Hook
import java.lang.reflect.Field
import java.util.ArrayList
import java.util.Collections
import java.util.WeakHashMap

/**
 * SettingsHomeHook —— 往**定制设置首页**（com.android.settings.Settings2）注入 MIMU Pro 入口。
 *
 * ★ 为什么和原 SettingsHook 完全两套（这套是实测在这台机器上验证有效的实现）：
 *
 *   原实现 hook 的是 `newsettings.A` 的**构造函数** —— 但那套适配器服务的是
 *   **AOSP 风格设置页**（com.android.settings.Settings），不是使用者日常看到的
 *   **定制首页 Settings2**，所以注了等于没注（使用者看到的设置首页一直没有入口）。
 *
 *   这台 ROM 的真实结构（Settings.vdex 静态分析 + 运行期日志共同确认）：
 *
 *     com.android.settings.Settings2            ← 定制首页（桌面「设置」图标默认进这里）
 *       └─ 适配器 newsettings.c                 ← ctor(ArrayList)，条目 newsettings.O
 *            条目字段：title(String) / intent(Intent) / 若干 int·String
 *            条目构造：(String,int,int,Intent) 或 (String,int,Intent)
 *
 * ── 这套实现的设计原则（从 System Plus 移植，全部实测有效）──────────────────
 *  1. **不硬编码混淆后的类名**。只 hook 支持库里名字稳定的成员：
 *     RecyclerView.setAdapter、RecyclerView$Adapter.notifyDataSetChanged、
 *     RecyclerView$Adapter.bindViewHolder。
 *  2. **按鸭子类型认条目**：字段里同时有 title(String) 与 intent(Intent) 才算条目。
 *  3. **只在首页注入**：按宿主 Activity 名判定（Settings2）。
 *  4. **失败必须静默**：所有回调全包 try/catch，只写日志，绝不让异常冒泡到设置进程。
 *  5. **图标要带还原**：RecyclerView 复用 itemView，绑定后直接把 drawable 塞进
 *     ImageView，复用时会跟着视图跑到别的行上（实测污染过「个人数据」）。
 *     所以 bind 前先还原、bind 后再按需设置。
 */
object SettingsHomeHook {

    private const val TAG = "MIMUPro/SettingsHome"

    private const val MY_PKG = "com.mimu.ui.pro"
    private const val MAIN_CLS = "com.mimu.ui.pro.MainActivity"

    /** 注入的入口：标题 / 路由（空串 = 回 MIMU Pro 首页）。这两条是固定项。 */
    private val ENTRIES = arrayOf(
        "MIMU Pro" to "",
        "侧边栏" to "sidebar"
    )

    /**
     * 进程级 Context，用来给「设置捷径」构造 launch Intent。
     *
     * ★ 为什么不用 Activity 的 Context：注入发生在 adapter 回调里，
     *   那里能拿到 View 但不一定拿得到 Activity；而 PackageManager 的操作
     *   （getLaunchIntentForPackage）只需要一个 Application Context。
     *   ActivityThread.currentApplication() 在设置进程里一定有值，
     *   拿不到就返回 null，调用方会跳过这一条 —— 绝不让异常冒到宿主。
     */
    @Volatile
    private var appCtx: Context? = null

    private fun appContext(): Context? {
        appCtx?.let { return it }
        return try {
            val cls = Class.forName("android.app.ActivityThread")
            val m = cls.getMethod("currentApplication")
            (m.invoke(null) as? Context)?.also { appCtx = it }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 从**系统属性**读「设置捷径」配置。
     *
     * ★ 为什么不读 /data/local/tmp 那个文本文件（实测撞墙，别再改回去）：
     *   文件写入后 SELinux 上下文是 `u:object_r:shell_data_file:s0`，
     *   而设置进程跑在 system uid 上，跨域读会被拒绝（avc denied）。
     *   把上下文改成 app_data_file 又会让 App 侧写不进去。
     *   系统属性不吃文件系统那一套，谁都能读，是这里唯一稳的通道。
     *
     * 属性里只有 `pkg|kind|component`，**没有 label** —— 中文放进属性值不可靠，
     * 而注入端有 PackageManager，自己取应用名更准。
     */
    private fun shortcutFromProps(): List<Triple<String, String, String>> {
        val out = ArrayList<Triple<String, String, String>>()
        try {
            val sp = Class.forName("android.os.SystemProperties")
            val get = sp.getMethod("get", String::class.java, String::class.java)
            val n = (get.invoke(null, "persist.mimupro.sc.count", "0") as? String)
                ?.toIntOrNull() ?: 0
            for (i in 0 until n.coerceIn(0, SettingsShortcut.MAX_ENTRIES)) {
                val v = (get.invoke(null, "persist.mimupro.sc.$i", "") as? String).orEmpty()
                if (v.isBlank()) continue
                val p = v.split('|')
                if (p.size < 2 || p[0].isBlank()) continue
                out.add(
                    Triple(
                        p[0].trim(),
                        p.getOrElse(1) { "launcher" }.trim().ifEmpty { "launcher" },
                        p.getOrElse(2) { "" }.trim()
                    )
                )
            }
        } catch (_: Throwable) {
        }
        return out
    }

    /**
     * 全部要注入的条目 = 固定两条 + 「设置捷径」里使用者加的应用。
     *
     * 每次注入都重新读（不是缓存）—— 使用者在设置里加完一条，
     * 下次进设置首页就该出现。读十个属性，开销可以忽略。
     */
    private fun allEntries(): List<Pair<String, Intent>> {
        val base = ENTRIES.map { (title, route) ->
            title to Intent().apply {
                setClassName(MY_PKG, MAIN_CLS)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (route.isNotEmpty()) putExtra("route", route)
            }
        }
        val ctx = appContext() ?: return base
        val pm = try {
            ctx.packageManager
        } catch (_: Throwable) {
            return base
        }
        val extra = shortcutFromProps().mapNotNull { (pkg, kind, comp) ->
            val intent = try {
                if (kind == SettingsShortcut.KIND_MIMU) {
                    Intent().apply {
                        setClassName(MY_PKG, MAIN_CLS)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra("route", comp)
                    }
                } else if (kind == "activity" && comp.contains('/')) {
                    val q = comp.split('/')
                    Intent(Intent.ACTION_MAIN).apply {
                        setClassName(q[0], q[1].replace('$', '.'))
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                } else {
                    pm.getLaunchIntentForPackage(pkg)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
            } catch (_: Throwable) {
                null
            } ?: return@mapNotNull null

            // MIMU 功能用内置路由名；外部应用名自己取，取不到就退化成包名
            val label = if (kind == SettingsShortcut.KIND_MIMU) {
                SettingsShortcut.routeLabel(comp)
            } else try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Throwable) {
                pkg
            }
            label to intent
        }
        return base + extra
    }

    /** 只算「我们的条目会用什么标题」，用于从列表里找回位置（不构造 Intent）。 */
    private fun myTitles(): Set<String> {
        val ctx = appContext()
        val extraLabels = shortcutFromProps().map { (pkg, kind, comp) ->
            if (kind == SettingsShortcut.KIND_MIMU) SettingsShortcut.routeLabel(comp)
            else try {
                val pm = ctx?.packageManager
                if (pm == null) pkg
                else pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Throwable) {
                pkg
            }
        }
        return (ENTRIES.map { it.first } + extraLabels).toSet()
    }

    /** 本 ROM 定制设置首页的 Activity 名；只在这个宿主里注入。 */
    private const val HOME_ACTIVITY = "com.android.settings.Settings2"

    /** 兜底判据：宿主不明时，条目数 >= 该值才当作首页。 */
    private const val MIN_MAIN_ITEMS = 10

    // 支持库类名未被混淆，可安全硬编码
    private const val CLS_RV = "android.support.v7.widget.RecyclerView"
    private const val CLS_ADAPTER = "android.support.v7.widget.RecyclerView\$Adapter"

    private const val FLD_TITLE = "title"
    private const val FLD_INTENT = "intent"

    /** 同一个 ClassLoader 只装一次 hook，避免重复注入。 */
    private val hooked: MutableSet<ClassLoader> =
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())

    /** 已经成功注入过的 adapter 实例，防止重复插行。 */
    private val injected: MutableSet<Any> =
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    /** 已注入条目的活跃 adapter；设置页回到前台时触发重绑，让注入图标跟随桌面图标刷新。 */
    private val activeAdapters: MutableSet<Any> =
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    /** 已经打过诊断日志的 adapter，防止 notifyDataSetChanged 刷屏。 */
    private val dumped: MutableSet<Any> =
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    /** adapter → 宿主 Activity 名。notify 回调拿不到宿主，只能回查。 */
    private val adapterHost: MutableMap<Any, String> = WeakHashMap()

    /**
     * adapter → 我们注入的那几行在列表里的位置。
     *
     * 用途：bindViewHolder 在滚动时每帧都会回调，按位置精确命中后
     * 只有这两行才处理图标，其余直接 return —— 省掉整棵 View 树的递归遍历。
     */
    private val adapterPositions: MutableMap<Any, Set<Int>> = WeakHashMap()

    /**
     * 主线程 Handler：把通知刷新挪出 RecyclerView 自身的回调栈。
     *
     * ★ 必须 lazy（踩过的坑，很致命）：
     *   Vector 加载模块是在 **zygote fork 阶段**（Zygote.forkAndSpecialize →
     *   forkCommon → loadLegacyModules），那时 Looper 还没 prepare，
     *   `Looper.getMainLooper()` 返回 null。哪怕只是写在 object 的静态初始化里
     *   （`private val main = Handler(Looper.getMainLooper())`），也会让整个类的
     *   <clinit> 抛 NullPointerException → ExceptionInInitializerError →
     *   **SystemUI 进程启动即崩、无限重启，状态栏/下拉栏全部消失**。
     *   改成 by lazy 后，第一次真正用到（注入时，一定在主线程）才会创建。
     */
    private val main: Handler by lazy { Handler(Looper.getMainLooper()) }

    fun installAll() {
        try {
            val actCls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(actCls, "onCreate", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (act.packageName != "com.android.settings") return
                        val cl = act.javaClass.classLoader ?: return
                        // install() 内部自带 hooked.add 去重，这里直接调
                        install(cl)
                    } catch (_: Throwable) {
                    }
                }
            })
            // 2027-01-01 Beta3.2.2：设置首页回到前台时重绑一次，注入图标即可跟随桌面图标变化。
            Hook.hookAllMethods(actCls, "onResume", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (act.packageName != "com.android.settings") return
                        if (act.javaClass.name != HOME_ACTIVITY) return
                        main.post {
                            for (adapter in activeAdapters.toList()) {
                                runCatching { Hook.callMethod(adapter, "notifyDataSetChanged") }
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG hooked Activity.onCreate")
        } catch (t: Throwable) {
            Hook.log("$TAG hook activity fail: ${t.message}")
        }
    }

    private fun install(classLoader: ClassLoader) {
        if (!hooked.add(classLoader)) return
        try {
            val rvCls = Hook.findClass(CLS_RV, classLoader)
            Hook.hookAllMethods(rvCls, "setAdapter", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val rv = param.thisObject as? View
                        val adapter = param.args.firstOrNull() ?: return
                        val host = activityNameOf(rv)
                        Hook.log("$TAG setAdapter -> ${adapter.javaClass.name} host=$host")
                        host?.let { adapterHost[adapter] = it }
                        tryInject(adapter, host)
                    } catch (t: Throwable) {
                        Hook.log("$TAG setAdapter fail: $t")
                    }
                }
            })

            val adCls = Hook.findClass(CLS_ADAPTER, classLoader)

            // 数据变化后再试一次：首页常见「先 setAdapter 后填数据」
            Hook.hookAllMethods(adCls, "notifyDataSetChanged", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val adapter = param.thisObject ?: return
                        // 回查 setAdapter 时记下的宿主；查不到就不注入（宁可不注，也不误注）
                        tryInject(adapter, adapterHost[adapter])
                    } catch (t: Throwable) {
                        Hook.log("$TAG notify fail: $t")
                    }
                }
            })

            // 绑定后补图标（bindViewHolder 是 Adapter 的 final 方法，名字未混淆）
            //
            // ⚠ 必须 before + after 成对：before 先把自己改过的图标还原，
            //   after 再按需设置 —— 否则复用视图会把我们的图标带到别的行上。
            //
            // ★ 流畅性：这两个回调在**列表滚动时每帧都跑**，原来每次都递归遍历
            //   整棵 View 树（hasText / collectImages），在桌面/设置的滚动上
            //   是实打实的额外开销。现在改成按「注入位置」精确命中：
            //   只有我们插入的那两行才做图标处理，其余 99% 的绑定直接 return。
            Hook.hookAllMethods(adCls, "bindViewHolder", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        // 没改过任何图标时连 View 树都不用遍历
                        if (iconBackup.isEmpty()) return
                        restoreIcons(itemViewOf(param) ?: return)
                    } catch (t: Throwable) {
                        Hook.log("$TAG restore fail: $t")
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val adapter = param.thisObject ?: return
                        // 只有注入过条目的 adapter 才需要处理
                        val positions = adapterPositions[adapter] ?: return
                        val pos = param.args?.getOrNull(1) as? Int ?: return
                        if (pos !in positions) return
                        val itemView = itemViewOf(param) ?: return
                        applyIcon(itemView)
                    } catch (t: Throwable) {
                        Hook.log("$TAG bind fail: $t")
                    }
                }
            })

            Hook.log("$TAG installed (setAdapter/notify/bind)")
        } catch (t: Throwable) {
            Hook.log("$TAG hook fail: $t")
        }
    }

    // ── 注入主流程 ────────────────────────────────────────────────────────────

    private fun tryInject(adapter: Any, host: String?) {
        if (injected.contains(adapter)) return

        // ★★ 2026-11-27 关键性能修复（使用者报告"打开设置卡死几秒"）。
        //
        //   原来的顺序是：先 itemCount() + listFields() 做完整反射遍历，
        //   最后才判断 host != HOME_ACTIVITY 就 return。
        //
        //   后果：**进入任何设置页面**（音量/显示/网络这些二级页）时，
        //   RecyclerView.setAdapter 都会触发一次全字段反射 + 读每个 List 的 size。
        //   8541E 是 28nm 的 A53，反射极慢，主线程被卡住几秒 ——
        //   表现就是"顶部标题先出来、内容等几秒"、"卡住时滑不动"。
        //
        //   现在把 host 判断提到最前面：不是设置首页，连一个反射都不做。
        //   二级页面的开销从"几十次反射"降到"一次字符串比较"。
        if (host != HOME_ACTIVITY) return

        val count = itemCount(adapter)
        val lists = listFields(adapter)
        if (lists.isEmpty()) {
            dumpOnce(adapter, "no List field, count=$count, cls=${adapter.javaClass.name}")
            return
        }

        if (!dumped.contains(adapter)) {
            dumped.add(adapter)
            val desc = lists.joinToString { "${it.first.name}=${it.second.size}" }
            Hook.log("$TAG adapter=${adapter.javaClass.name} count=$count host=$host lists[$desc]")
        }

        // getItemCount 真正读的那个 list：长度与 count 相等
        val pool = lists.filter { it.second.size == count && count > 0 }
            .ifEmpty { lists.filter { it.second.isNotEmpty() } }

        for ((field, list) in pool) {
            val pair = findActionPair(list) ?: continue
            val elementTemplate = pair.first
            val actionTemplate = pair.second

            // 只在设置首页注入。host 未知（null）时**不注入** —— 宁可漏注也不误注。
            if (host != HOME_ACTIVITY) return
            if (list.size < MIN_MAIN_ITEMS) return
            if (alreadyHasApp(list)) {
                injected.add(adapter)
                activeAdapters.add(adapter)
                // 已经注入过（比如 notify 后重进）：把两行的位置找回来，
                // 这样图标补齐仍然精确、不会退化成全量遍历
                adapterPositions[adapter] = positionsOfMine(list)
                Hook.log("$TAG already present, skip (field=${field.name})")
                return
            }

            val positions = HashSet<Int>()
            for ((title, intent) in allEntries()) {
                val at = insert(list, elementTemplate, actionTemplate, title, intent)
                if (at != null) positions.add(at)
            }
            if (positions.isNotEmpty()) {
                injected.add(adapter)
                activeAdapters.add(adapter)
                adapterPositions[adapter] = positions
                Hook.log(
                    "$TAG inserted into ${field.name}: ${count} -> ${itemCount(adapter)}"
                )
                // ★ 必须延迟到下一轮消息再 notify：
                //   这里很可能正处在 setAdapter / notifyDataSetChanged 的回调里，
                //   此刻同步再调一次 notify 会撞上 RecyclerView 的 layout 状态，
                //   轻则 "Cannot call this method while RecyclerView is computing a layout"，
                //   重则主线程自锁 —— 设置页 ANR 的一半责任在这里。
                main.post { runCatching { Hook.callMethod(adapter, "notifyDataSetChanged") } }
            }
            return
        }
    }

    /** @return 插入位置；失败返回 null。 */
    private fun insert(
        list: MutableList<Any?>,
        elementTemplate: Any,
        actionTemplate: Any,
        title: String,
        intent: Intent
    ): Int? {
        return try {
            val newAction = buildAction(actionTemplate.javaClass, intent, title) ?: run {
                Hook.log("$TAG makeAction fail: no usable ctor on ${actionTemplate.javaClass.name}")
                return null
            }

            // 列表元素是否还包了一层（如 c.g{data:Object}）
            val newElement: Any = if (elementTemplate.javaClass.isInstance(newAction)) {
                newAction
            } else {
                wrapLike(elementTemplate, newAction) ?: run {
                    Hook.log("$TAG wrap fail: ${elementTemplate.javaClass.name}")
                    return null
                }
            }

            val at = anchorIndex(list)
            list.add(at, newElement)
            Hook.log("$TAG insert '$title' at $at, size=${list.size}")
            at
        } catch (t: Throwable) {
            Hook.log("$TAG insert fail: $t")
            null
        }
    }

    /** 找出列表里属于我们的那几行（用于「已经注入过」时恢复位置记录）。 */
    private fun positionsOfMine(list: MutableList<Any?>): Set<Int> {
        // 识别"哪些行是我们加的"：固定两条 + 设置捷径里的应用标题。
        // 只比对标题是有意的 —— 设置页里没有同名条目，成本低且够用。
        val titles = myTitles()
        return list.mapIndexedNotNull { i, el ->
            val t = el?.let { unwrapAction(it)?.let { a -> titleOf(a) } }
            if (t != null && t in titles) i else null
        }.toSet()
    }

    /** 造条目：优先 (String,int,int,Intent)，退化为 (String,int,Intent)。 */
    private fun buildAction(actionCls: Class<*>, intent: Intent, title: String): Any? {
        val ctors = actionCls.constructors
        val intType = Int::class.javaPrimitiveType
        ctors.firstOrNull {
            val p = it.parameterTypes
            p.size == 4 && p[0] == String::class.java && p[1] == intType &&
                p[2] == intType && p[3] == Intent::class.java
        }?.let { return runCatching { it.newInstance(title, 0, 0, intent) }.getOrNull() }

        ctors.firstOrNull {
            val p = it.parameterTypes
            p.size == 3 && p[0] == String::class.java && p[1] == intType && p[2] == Intent::class.java
        }?.let { return runCatching { it.newInstance(title, 0, intent) }.getOrNull() }

        return null
    }

    /**
     * 按模板元素的类再造一个包装实例，并把模板上的 int 字段原样抄过去
     * （视图类型通常就存在 int 字段里，抄过去才能保证渲染成和普通行一样）。
     */
    private fun wrapLike(template: Any, action: Any): Any? {
        val cls = template.javaClass
        val made = cls.constructors
            .filter { it.parameterTypes.size == 1 }
            .firstNotNullOfOrNull { runCatching { it.newInstance(action) }.getOrNull() }
            ?: return null

        for (f in fieldsOf(cls)) {
            if (f.type != Int::class.javaPrimitiveType) continue
            runCatching {
                f.isAccessible = true
                f.setInt(made, f.getInt(template))
            }
        }
        return made
    }

    // ── 结构识别 ──────────────────────────────────────────────────────────────

    /** 在 list 里找第一个「能解出条目对象」的元素，返回 (列表元素, 条目对象)。 */
    private fun findActionPair(list: MutableList<Any?>): Pair<Any, Any>? {
        for (el in list) {
            if (el == null) continue
            val action = unwrapAction(el) ?: continue
            return el to action
        }
        return null
    }

    /** 元素本身是条目就返回它；否则看它的 Object 字段里是否装着条目。 */
    private fun unwrapAction(el: Any): Any? {
        if (isAction(el.javaClass)) return el
        for (f in fieldsOf(el.javaClass)) {
            if (f.type != Any::class.java) continue
            val v = runCatching { f.isAccessible = true; f.get(el) }.getOrNull() ?: continue
            if (isAction(v.javaClass)) return v
        }
        return null
    }

    /** 鸭子类型：字段里同时有 title(String/CharSequence) 与 intent(Intent)。 */
    private fun isAction(cls: Class<*>): Boolean {
        val t = fieldOf(cls, FLD_TITLE) ?: return false
        val i = fieldOf(cls, FLD_INTENT) ?: return false
        return CharSequence::class.java.isAssignableFrom(t.type) && i.type == Intent::class.java
    }

    private fun titleOf(action: Any): String? {
        val f = fieldOf(action.javaClass, FLD_TITLE) ?: return null
        return runCatching { f.isAccessible = true; f.get(action)?.toString() }.getOrNull()
    }

    private fun alreadyHasApp(list: MutableList<Any?>): Boolean =
        list.any { el -> el != null && unwrapAction(el)?.let { titleOf(it) } == ENTRIES[0].first }

    /**
     * 追加到列表末尾（2026-12-31 修复「存储」疑似被挤掉/盖住）。
     *
     * 以前把 MIMU Pro / 侧边栏插在「关于…」或「系统」前面，列表位置会整体后移；
     * 现在只在末尾追加，原生条目顺序（尤其「存储」）保持原样，不会被我们的入口顶掉或遮挡。
     */
    private fun anchorIndex(list: MutableList<Any?>): Int = list.size

    // ── 反射小工具 ────────────────────────────────────────────────────────────

    private fun itemCount(adapter: Any): Int =
        runCatching { Hook.callMethod(adapter, "getItemCount") as? Int }.getOrNull() ?: -1

    private fun listFields(obj: Any): List<Pair<Field, MutableList<Any?>>> {
        val out = ArrayList<Pair<Field, MutableList<Any?>>>()
        for (f in fieldsOf(obj.javaClass)) {
            if (!MutableList::class.java.isAssignableFrom(f.type)) continue
            @Suppress("UNCHECKED_CAST")
            val v = runCatching { f.isAccessible = true; f.get(obj) }.getOrNull() as? MutableList<Any?>
                ?: continue
            out.add(f to v)
        }
        return out
    }

    private fun fieldsOf(cls: Class<*>): List<Field> {
        val out = ArrayList<Field>()
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            Collections.addAll(out, *c.declaredFields)
            c = c.superclass
        }
        return out
    }

    private fun fieldOf(cls: Class<*>, name: String): Field? {
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            runCatching { c!!.getDeclaredField(name) }.getOrNull()?.let { return it }
            c = c.superclass
        }
        return null
    }

    private fun activityNameOf(view: View?): String? {
        var c: Context? = view?.context
        while (c != null) {
            if (c is Activity) return c.javaClass.name
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }

    private fun dumpOnce(adapter: Any, msg: String) {
        if (dumped.add(adapter)) Hook.log("$TAG $msg")
    }

    // ── 图标补齐（含视图复用还原）────────────────────────────────────────────

    /**
     * itemView → 本行被我们改过的 (ImageView, 原 drawable)。
     *
     * ★ 为什么按 **itemView** 而不是 ImageView 做 key：
     *   旧实现是 `WeakHashMap<ImageView, Drawable>`，还原时必须把整行 View 树
     *   递归遍历一遍才能找到「哪些 ImageView 被改过」—— 而 bindViewHolder
     *   在列表滚动时每帧都回调，等于每行都白扫一遍子树。
     *   现在以 itemView 为 key，命中就是 O(1)，没改过的行直接一次哈希查表返回。
     *
     * 视图被 RecyclerView 回收后 itemView 变可达性变弱，WeakHashMap 自动清理。
     */
    private val iconBackup = WeakHashMap<View, MutableList<Pair<ImageView, Drawable?>>>()

    private fun itemViewOf(param: MethodHook.MethodHookParam): View? {
        val holder = param.args.firstOrNull() ?: return null
        return Hook.getObjectField(holder, "itemView") as? View
    }

    /** 把本行里我们改过的 ImageView 全部还原（在 bind 之前调用，O(1)）。 */
    private fun restoreIcons(itemView: View) {
        val saved = iconBackup.remove(itemView) ?: return
        for ((iv, original) in saved) {
            runCatching { iv.setImageDrawable(original) }
        }
    }

    /**
     * 给注入行设置图标。
     *
     * ★ 2026-11-29 修「被注入的其他应用也显示 M」：
     *   原来这个函数**无条件**套上本应用的图标 —— 不管这一行是我们自己的入口，
     *   还是使用者加进来的别的应用。于是列表里所有注入行都变成了 M。
     *   现在先看这一行的标题：
     *     · 是我们固定那两条 → 用本应用图标；
     *     · 是捷径条目 → 用**那个应用自己的图标**；
     *     · 都对不上 → 什么都不做（保留系统原图）。
     */
    /** 取这一行第一个非空文本（设置列表项的标题）。 */
    private fun firstText(v: View): String {
        if (v is android.widget.TextView && v.text?.isNotBlank() == true) return v.text.toString()
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) {
                val t = firstText(v.getChildAt(i))
                if (t.isNotBlank()) return t
            }
        }
        return ""
    }

    /** 标题 → 包名（读捷径属性；取不到返回 null）。 */
    private fun pkgForLabel(label: String): String? {
        val ctx = appContext() ?: return null
        val pm = ctx.packageManager
        val count = prop("persist.mimupro.sc.count")?.toIntOrNull() ?: 0
        for (i in 0 until count.coerceIn(0, 10)) {
            val v = prop("persist.mimupro.sc.$i").orEmpty()
            val pkg = v.substringBefore('|')
            if (pkg.isBlank()) continue
            val name = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Throwable) {
                continue
            }
            if (name == label) return pkg
        }
        return null
    }

    private fun prop(key: String): String? = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    private fun isMimuShortcutLabel(label: String): Boolean =
        shortcutFromProps().any { (_, kind, comp) ->
            kind == SettingsShortcut.KIND_MIMU && SettingsShortcut.routeLabel(comp) == label
        }

    /**
     * 取当前桌面正在显示的 MIMU Pro 图标（2027-01-01 Beta3.2.2）。
     *
     * 不直接写死 ic_launcher：桌面图标由启用的 activity-alias 决定，
     * 注入行改用 PackageManager 解析当前启用的 LAUNCHER alias 的图标，
     * 这样用户在外观里换图标后，设置注入的图标也随桌面图标一起变。
     */
    private fun currentLauncherIcon(ctx: Context): Drawable? {
        val pm = ctx.packageManager
        try {
            val launch = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage(MY_PKG)
            }
            val resolved = pm.queryIntentActivities(launch, 0)
            val hit = resolved.firstOrNull { ri ->
                val n = ri.activityInfo?.name.orEmpty()
                n == "$MY_PKG$WATCH_ALIAS" || n == "$MY_PKG$AI_ALIAS" || n == "$MY_PKG$MIMUX_ALIAS" ||
                    n.endsWith("LauncherWatch") || n.endsWith("LauncherAi") || n.endsWith("LauncherMimux")
            }
            hit?.loadIcon(pm)?.let { return it }
        } catch (_: Throwable) {
        }
        try {
            val alias = prop("persist.mimupro.icon_alias").orEmpty()
            val resName = when {
                alias.endsWith("LauncherAi") || alias == "ai" -> "ic_launcher_ai"
                alias.endsWith("LauncherMimux") || alias == "mimux" -> "ic_launcher_mimux"
                alias.endsWith("LauncherWatch") || alias == "watch" -> "ic_launcher_watch"
                else -> "ic_launcher"
            }
            val pctx = ctx.createPackageContext(MY_PKG, Context.CONTEXT_IGNORE_SECURITY)
            val res = pctx.resources
            var id = res.getIdentifier(resName, "mipmap", MY_PKG)
            if (id == 0) id = res.getIdentifier(resName, "drawable", MY_PKG)
            if (id == 0) id = res.getIdentifier("ic_launcher", "mipmap", MY_PKG)
            if (id == 0) id = res.getIdentifier("ic_launcher", "drawable", MY_PKG)
            if (id != 0) res.getDrawable(id)?.let { return it }
        } catch (_: Throwable) {
        }
        return try { pm.getApplicationIcon(MY_PKG) } catch (_: Throwable) { null }
    }

    private const val WATCH_ALIAS = ".LauncherWatch"
    private const val AI_ALIAS = ".LauncherAi"
    private const val MIMUX_ALIAS = ".LauncherMimux"

    private fun applyIcon(itemView: View) {
        try {
            val rowText = firstText(itemView).trim()
            val mine = rowText.isEmpty() || ENTRIES.any { it.first == rowText } || isMimuShortcutLabel(rowText)
            val drawable = if (mine) {
                val ctx = appContext() ?: itemView.context
                currentLauncherIcon(ctx) ?: run {
                    Hook.log("$TAG launcher icon not found in $MY_PKG")
                    return
                }
            } else {
                val pkg = pkgForLabel(rowText) ?: return
                val pm = itemView.context.packageManager
                pm.getApplicationIcon(pkg)
            }
            val images = ArrayList<ImageView>()
            collectImages(itemView, images)
            if (images.isEmpty()) {
                Hook.log("$TAG no ImageView on my row")
                return
            }
            // 同一行重复绑定时不覆盖已记下的原值（否则会把「我们的图标」记成原值）
            val saved = iconBackup.getOrPut(itemView) { ArrayList() }
            images.forEach { iv ->
                if (saved.none { it.first === iv }) saved.add(iv to iv.drawable)
                iv.visibility = View.VISIBLE
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                iv.setImageDrawable(drawable)
                iv.requestLayout()
                iv.invalidate()
            }
            Hook.log("$TAG icon applied for \"$rowText\", views=${images.size}")
        } catch (t: Throwable) {
            Hook.log("$TAG applyIcon fail: $t")
        }
    }

    private fun collectImages(view: View, out: MutableList<ImageView>) {
        if (view is ImageView) out.add(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) collectImages(view.getChildAt(i), out)
        }
    }
}
