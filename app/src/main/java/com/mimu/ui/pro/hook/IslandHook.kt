package com.mimu.ui.pro.hook

import android.app.Application
import android.app.Dialog
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.animation.PathInterpolator
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.viewTokens
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.mimu.ui.pro.core.IslandCfg
import com.mimu.ui.pro.hook.xp.HookPriority
import com.mimu.ui.pro.hook.xp.MethodHook
import com.mimu.ui.pro.hook.xp.Hook
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * IslandHook —— 系统「灵动通知 / SmartIsland」重制版。
 *
 * ── ROM 里的真实结构（反编译 SystemUI.vdex 确认，全部为混淆名）──────────────
 *   · com.android.systemui.statusbar.phone.m : 灵动通知本体，继承 android.app.Dialog，
 *     窗口 type=2020 / gravity=TOP / 宽 MATCH_PARENT / 高 = height + afw ≈ 126px。
 *     条目只有一套 View，天然只能显示一条。
 *   · StatusBar.awj(Entry) : 通知分发，里面堆了包名白名单、channel importance、
 *     DEVELOPER/UPDATES/来电/GMS 排除、屏幕状态、ro.sys.island 等一长串条件；
 *     isShowing() 时只调 m.ahp(entry)，第二条直接覆盖第一条。
 *   · m.start() 后 3 秒由 dd → dg → m.ahe() 自动收起并 dismiss。
 *
 * ── 本模块的做法（完全不依赖系统灵动通知窗口）────────────────────────────────
 *   · 反射 StatusBar.asn.eji（NotificationData 的 ArrayMap）读通知栏全部通知，
 *     忽略所有触发条件 → 「有通知就显示」。这只读**通知数据**，不碰系统的窗口。
 *   · 窗口是我们自己的（见 IslandWindow）：SystemUI 持有 INTERNAL_SYSTEM_WINDOW，
 *     直接 addView 一张 type=2010 的独立 overlay，系统那张 Dialog 被 hook 掉不显示，
 *     展开 / 收起 / 高度 / 显示时机全部由本模块说了算。
 *   · 在窗口里放 FrameLayout 做**真正的层叠**：卡片互相
 *     压在一起、逐层错位露边、越底层越窄越暗，不是上下平铺的列表。
 *   · 交互：侧滑任意一张卡片（左右都行）→ 只把这张从灵动通知移除（通知栏原封不动）；
 *     点一下堆叠 → 展开成可下滑选择的完整列表，点列表项直接打开通知；
 *     展开态侧滑或点 × 同样只关卡片；长按在两种状态下互为「打开 / 关闭」。
 *     ★ 为什么用侧滑而不是上滑：展开态是纵向列表，上滑一定和「滚动」抢手势，
 *       只能靠「320ms 内、位移够大、纵向为主」这种苛刻判定，误触和漏触都多。
 *       横向手势和纵向滚动天然不冲突，两种状态可以用同一套规则，手感也一致。
 *   · 卡片尺寸是原小卡片的两倍(92dp)，媒体卡片额外带封面 / 歌名 / 歌手 /
 *     进度条 / 上一首 / 播放暂停 / 下一首。
 *   · 通知分三类：
 *       媒体 / 前台服务 / 来电导航  → 常驻；
 *       普通通知                    → 5 秒后自动从灵动通知消失；
 *       USB 调试 / 开发者选项 / LSPosed 状态等系统常驻提示 → 直接忽略。
 *   · 媒体数据走 MediaSession（网易云手表版实测：
 *     com.netease.cloudmusic.watch，MediaStyle + android.mediaSession Token +
 *     category=transport；播放时 extras 才会有 android.title/android.text，
 *     PlaybackState actions=822 支持 play/pause/skipToNext/skipToPrevious/seekTo）。
 *
 * ── 稳定性（之前把状态栏搞崩过，逐条守住）──────────────────────────────
 *   · 所有状态懒初始化，<clinit> 不碰 Android UI 类；Handler 只在 bootstrap 建。
 *   · 每个 hook 回调 / 每轮心跳 / 每次渲染独立 try/catch，绝不把异常抛回 SystemUI。
 */
object IslandHook {

    private const val SYSUI = "com.android.systemui"
    private const val CLS_STATUS_BAR = "com.android.systemui.statusbar.phone.StatusBar"
    private const val CLS_ISLAND = "com.android.systemui.statusbar.phone.m"

    private const val F_ISLAND = "asl"      // StatusBar -> 灵动通知 Dialog
    private const val F_DATA = "asn"        // StatusBar -> NotificationData
    private const val F_ENTRIES = "eji"     // NotificationData -> ArrayMap<key, Entry>
    private const val F_SBN = "ejq"         // Entry -> StatusBarNotification

    private const val TICK_MS = 1000L

    private const val FLAG_FG_SERVICE = 0x40       // Notification.FLAG_FOREGROUND_SERVICE
    private const val KEY_TEMPLATE = "android.template"
    private const val ACTION_RESET = "com.mimu.ui.pro.ISLAND_RESET"
    private const val SIDE_SLOP_DP = 14f         // 判定为「侧滑」的水平位移（左、右都算）
    private const val SIDE_COMMIT_RATIO = 0.32f  // 松手时水平位移超过卡片宽度的这个比例才真的移除

    @Volatile private var app: Application? = null
    @Volatile private var statusBar: Any? = null
    @Volatile private var handler: Handler? = null
    @Volatile private var islandCls: Class<*>? = null
    @Volatile private var booted = false
    @Volatile private var holding = false
    @Volatile private var owned = false
    @Volatile private var refreshQueued = false
    @Volatile private var topKey: String? = null
    @Volatile private var expanded = false       // 按一下展开全部（可下滑选择）

    /** 通知栏是否被拉下（由 IStatusBar 事务码维护）。拉下时岛整体隐藏。 */
    @Volatile private var shadeOpen = false

    /** 最后一次交互时间：点击 / 长按都会刷新它，自动隐藏以此计时。 */
    @Volatile private var lastActiveAt = SystemClock.uptimeMillis()

    /**
     * 自动隐藏后"记住当时的通知集合"。非空表示现在处于"已隐藏待新通知"状态。
     *
     * ★ 为什么需要它：自动隐藏只是把窗口收了，下一秒心跳又会 collect 到同样的通知、
     *   把岛重新显示出来 —— 于是变成"隐藏→显示→隐藏"每秒一次，看起来就是**闪**。
     *   这里记住隐藏时的集合指纹，集合没变就一直保持隐藏；来了新通知才重新出现。
     */
    @Volatile private var hiddenKeys: String? = null
    @Volatile private var wasExpanded = false
    @Volatile private var expandedSig = ""       // 展开态内容签名，避免每秒重建打断滚动
    @Volatile private var expandedScroll = 0     // 重建后恢复滚动位置
    @Volatile private var stackSig = ""          // 堆叠态内容签名，避免每秒重建清掉按压态

    private val icons = HashMap<String, Drawable?>()
    private val firstSeen = HashMap<String, Long>()       // key -> 首次出现(uptimeMillis)
    private val hidden = HashSet<String>()                // 长按隐藏掉的通知
    private val controllers = HashMap<String, MediaController>()
    /**
     * 通知缓存：key → StatusBarNotification。
     *
     * 由 NotificationListenerService 的回调维护（AOSP 标准 API，不依赖任何混淆名）。
     * 用 LinkedHashMap 保留插入顺序，配合后面的排序逻辑够用。
     */
    private val notiCache = java.util.LinkedHashMap<String, StatusBarNotification>()

    /**
     * NotificationListenerService 的实例。
     *
     * 拿它调 `getActiveNotifications()` —— SystemUI 刚起来时缓存是空的，
     * 需要主动问系统要一次"当前还有哪些通知"，否则重启后要等到下一条新通知才有数据。
     */
    @Volatile private var nlsInstance: Any? = null

    private val controllerTokens = HashMap<String, MediaSession.Token?>()

    /**
     * 播放进度锚点：通知 key → (上次位置ms, 上次时刻elapsed, 当时是否在播)。
     *
     * 用它自己推算进度，而不是依赖 PlaybackState.lastPositionUpdateTime ——
     * 那个字段不少播放器压根不刷新（详见 mediaOf 里的注释）。
     */
    private val progressAnchor = HashMap<String, ProgAnchor>()

    /**
     * 播放进度锚点。
     *
     * raw = 上一次**应用亲口报上来**的 position。
     * 用它区分两件事：「应用主动 seek 了」和「我们自己在往前推」——
     * 网易云手表版的 position 常年恒为 0，如果靠 |raw - 推算| > 阈值 来判断 seek，
     * 推算一超过阈值就会被误判成 seek、跳回 0（这正是"进度条一直 0"的真凶）。
     * 现在只有 raw **自己变了**才算 seek。
     */
    private data class ProgAnchor(
        val pos: Long,
        val at: Long,
        val playing: Boolean,
        val raw: Long
    )

    /** 所有 MediaController 共用一个回调；by lazy 保证 <clinit> 不碰 Android 类。 */
    private val mediaCb by lazy {
        object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) = queueRefresh()
            override fun onPlaybackStateChanged(state: PlaybackState?) = queueRefresh()
            override fun onSessionDestroyed() = queueRefresh()
        }
    }

    private data class Act(val label: CharSequence, val intent: PendingIntent?)

    private data class Noti(
        val key: String,
        val pkg: String,
        val appLabel: CharSequence,
        val title: CharSequence,
        val text: CharSequence,
        val time: Long,
        val intent: PendingIntent?,
        val icon: Drawable?,
        val color: Int,
        val actions: List<Act>,
        val media: Boolean,
        val token: MediaSession.Token?,
        val persistent: Boolean,
        // ★ 2026-11-29：下载类通知的进度（0..max），没有进度时 max = 0
        val progressCur: Int = 0,
        val progressMax: Int = 0
    )

    private data class Media(
        val title: CharSequence,
        val artist: CharSequence,
        val art: Bitmap?,
        val playing: Boolean,
        val posMs: Long,
        val durMs: Long,
        val supports: Long
    )

    // ------------------------------------------------------------------
    //  安装入口
    // ------------------------------------------------------------------
    fun installAll() {
        try {
            Hook.hookAllMethods(
                Hook.findClass("android.content.ContextWrapper", null),
                "attachBaseContext",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val a = param.thisObject as? Application ?: return
                            if (a.packageName != SYSUI) return
                            bootstrap(a)
                        } catch (t: Throwable) {
                            log("attach bootstrap: $t")
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            log("hook attachBaseContext failed: $t")
        }

        try {
            Hook.hookAllMethods(
                Hook.findClass("android.app.Application", null),
                "onCreate",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val a = param.thisObject as? Application ?: return
                            if (a.packageName != SYSUI) return
                            bootstrap(a)
                        } catch (t: Throwable) {
                            log("onCreate bootstrap: $t")
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            log("hook Application.onCreate failed: $t")
        }
    }

    private fun bootstrap(a: Application) {

        if (booted) return
        booted = true
        app = a
        try {
            install(a)
        } catch (t: Throwable) {
            booted = false   // attachBaseContext 太早时，让 Application.onCreate 再试
            log("bootstrap failed, will retry: $t")
        }
    }

    /**
     * 判断一个 Dialog 是不是「系统灵动岛」。
     *
     * ★ 不认类名，只认特征 —— 这是「什么型号都能用」的关键。
     *
     * 各家 ROM 把灵动岛那个类混淆成 `statusbar.phone.m` / `statusbar.phone.P`
     * 之类的单字母名，每次编译都可能变（同一台机器刷不同固件都会变），
     * 所以类名不可依赖。但它**做出来的东西**是稳定的：
     *
     *   · 一个贴在屏幕顶部的 Dialog
     *   · 不抢焦点（FLAG_NOT_FOCUSABLE）—— 否则会打断使用者当前操作
     *   · 宽度是小胶囊，不会占满屏宽
     *
     * 这三条同时成立，基本只有灵动岛/横幅类窗口。
     * 再加两条排除，避开常见的误伤：Toast 和音量条。
     */
    private fun looksLikeSystemIsland(d: Dialog): Boolean {
        val cls = d.javaClass.name
        // 1) 必须是 SystemUI 自己的类
        if (!cls.startsWith(SYSUI)) return false

        // 2) 排除已知的「顶部小窗但不是灵动岛」的东西
        val lower = cls.lowercase()
        if (lower.contains("toast") || lower.contains("volume") ||
            lower.contains("brightness") || lower.contains("screenshot")
        ) return false

        val w = d.window ?: return false
        val lp = w.attributes ?: return false

        // 3) 必须贴顶
        if (lp.gravity and Gravity.TOP == 0) return false

        // 4) 必须不抢焦点（灵动岛不打断输入）
        val notFocusable = lp.flags and
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0
        if (!notFocusable) return false

        // 5) 宽度得是个「胶囊」，不能占满屏幕
        val sw = try {
            d.context.resources.displayMetrics.widthPixels
        } catch (_: Throwable) {
            0
        }
        if (sw > 0) {
            val wrap = android.view.WindowManager.LayoutParams.WRAP_CONTENT
            if (lp.width != wrap && lp.width > (sw * 0.85f).toInt()) return false
        }

        return true
    }

    private fun install(a: Application) {
        val cl = a.classLoader
        // ★ 同样不能硬依赖：statusbar.phone.StatusBar 在部分 ROM 上是别的名字。
        //   找不到就不挂这条，改由下面的 NotificationListenerService 触发刷新（通用路径）。
        val sbCls = try {
            Hook.findClass(CLS_STATUS_BAR, cl)
        } catch (_: Throwable) {
            log("StatusBar class not found, using NotificationListenerService instead")
            null
        }

        // ★ 2026-11-21 需求「灵动岛要什么型号都能用」，所以这里不再硬依赖类名。
        //
        //   原来 `Hook.findClass(CLS_ISLAND)` 是**必须成功**的：
        //   statusbar.phone.m 是某家固件的混淆名，换一块表/升一次固件就变成别的字母，
        //   于是 ClassNotFoundError 直接把整个 install 打断 —— 后面的媒体监听、
        //   通知收集、小白条全部不会挂上（真机上就是这么翻车的）。
        //
        //   现在：找得到就记下来走快路径，找不到也**不算错**，
        //   识别改由下面的 looksLikeSystemIsland() 按行为特征判断。
        val mCls = try {
            Hook.findClass(CLS_ISLAND, cl)
        } catch (_: Throwable) {
            log("island class $CLS_ISLAND not found (will match by behavior)")
            null
        }
        islandCls = mCls

        val grab = object : MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    statusBar = param.thisObject
                    queueRefresh()
                } catch (_: Throwable) {
                }
            }
        }
        if (sbCls != null) {
            Hook.hookAllConstructors(sbCls, grab)
            // 系统每分发一条通知就走这里：立刻刷新，不等下一个 1 秒心跳
            Hook.hookAllMethods(sbCls, "awj", grab)
        }

        // ★ 通用触发路径：NotificationListenerService 是 AOSP 标准 API，
        //   任何 ROM 上都有，不依赖任何混淆类名。
        //   它比 StatusBar 内部方法触发稍晚一点点，但换来的是"换设备也能用"。
        try {
            Hook.hookAllMethods(
                Class.forName("android.service.notification.NotificationListenerService"),
                "onNotificationPosted",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            // 参数 0 就是刚发出来的 StatusBarNotification —— 直接存起来，
                            // 不用再去 ROM 内部的数据结构里翻。
                            if (nlsInstance == null) nlsInstance = param.thisObject
                            val sbn = param.args?.getOrNull(0) as? StatusBarNotification
                            if (sbn != null) {
                                val k = sbn.key
                                if (k != null) {
                                    synchronized(notiCache) { notiCache[k] = sbn }
                                }
                            }
                            queueRefresh()
                        } catch (t: Throwable) {
                            log("onNotificationPosted: $t")
                        }
                    }
                }
            )

            // 通知被移除：同步从缓存里删掉
            Hook.hookAllMethods(
                Class.forName("android.service.notification.NotificationListenerService"),
                "onNotificationRemoved",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val sbn = param.args?.getOrNull(0) as? StatusBarNotification
                            val k = sbn?.key
                            if (k != null) {
                                synchronized(notiCache) { notiCache.remove(k) }
                            }
                            // 移除也可能不带 key（批量），退回重查
                            if (k == null) {
                                synchronized(notiCache) { notiCache.clear() }
                            }
                            queueRefresh()
                        } catch (_: Throwable) {
                        }
                    }
                }
            )
            // ★ 2026-11-21 补：基类的 onNotificationPosted 在 SystemUI 里**不会被调用** ——
            //   SystemUI 自己有个子类重写了它，重写后不会走 super，基类的 hook 自然收不到。
            //   （这就是"发了通知但没有任何日志"的原因。）
            //
            //   onListenerConnected 不一样：它是"监听器绑定成功"的生命周期回调，
            //   子类几乎不会重写它（重写了也没什么可做）。所以拿实例走这条路最稳：
            //     · 拿到 param.thisObject 存起来，后面可以用 getActiveNotifications() 主动查；
            //     · 顺便刷新一次，把启动前就存在的通知补进来。
            Hook.hookAllMethods(
                Class.forName("android.service.notification.NotificationListenerService"),
                "onListenerConnected",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            nlsInstance = param.thisObject
                            log("NLS connected, pulling active notifications")
                            queueRefresh()
                        } catch (_: Throwable) {
                        }
                    }
                }
            )
            // ★ 2026-11-21 第三版：直接 hook SystemUI 自己的 NotificationListener 子类。
            //
            //   前两次的失败原因分别是：
            //     ① 基类 onNotificationPosted —— 子类重写了它、不调 super，基类的 hook 收不到；
            //     ② onListenerConnected —— 这个回调在 hook 挂上之前就已经走完了（监听器早就连好）。
            //
            //   所以只能盯子类。各家 ROM 的类名不一样（有的叫 NotificationListener，
            //   有的塞在 notification 子包里），这里逐个试，命中就挂、没命中就跳过，
            //   全部失败也不影响其它 hook。
            val subclasses = arrayOf(
                "com.android.systemui.statusbar.NotificationListener",
                "com.android.systemui.statusbar.notification.NotificationListener",
                "com.android.systemui.statusbar.notification.collection.NotificationListener"
            )
            var hookedAny = false
            for (cn in subclasses) {
                try {
                    val c = Class.forName(cn, false, cl)
                    Hook.hookAllMethods(c, "onNotificationPosted", object : MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                nlsInstance = param.thisObject
                                val sbn = param.args?.getOrNull(0) as? StatusBarNotification
                                val k = sbn?.key
                                if (sbn != null && k != null) {
                                    synchronized(notiCache) { notiCache[k] = sbn }
                                }
                                queueRefresh()
                            } catch (_: Throwable) {
                            }
                        }
                    })
                    Hook.hookAllMethods(c, "onNotificationRemoved", object : MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val sbn = param.args?.getOrNull(0) as? StatusBarNotification
                                val k = sbn?.key
                                if (k != null) synchronized(notiCache) { notiCache.remove(k) }
                                queueRefresh()
                            } catch (_: Throwable) {
                            }
                        }
                    })
                    hookedAny = true
                    log("hooked subclass: $cn")
                } catch (_: Throwable) {
                    // 这个 ROM 没有这个类名，试下一个
                }
            }
            if (!hookedAny) log("no NotificationListener subclass matched")

            // ★ 2026-11-28 第四版：**不再猜类名**，直接从基类构造器拿真实子类。
            //
            //   这一条是为"灵动通知根本不出现"打的补丁，根因链条是：
            //     ROM 的监听器类名不在上面那张候选表里 → Class.forName 全部未命中
            //     → onNotificationPosted 一个都没挂上 → notiCache 永远是空的
            //     → collect() 返回 null → refresh() 直接 return → **岛永远不出现**。
            //   日记里只会看到一句 "no NotificationListener subclass matched"，
            //   而这句日志不打到界面上，表现就是"功能没了"。
            //
            //   子类的构造器**一定**会调用基类构造器，所以在基类构造器上挂钩，
            //   就能在实例刚创建时拿到 `this.javaClass` —— 真实类名，不用猜。
            //   拿到之后按真实类挂三个回调，和上面那张候选表是同一套逻辑。
            try {
                Hook.hookAllConstructors(
                    Class.forName("android.service.notification.NotificationListenerService"),
                    object : MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val inst = param.thisObject ?: return
                                nlsInstance = inst
                                val c = inst.javaClass ?: return
                                if (hookedListeners.add(c.name)) {
                                    log("discovered listener class: ${c.name}")
                                    hookListenerMethods(c)
                                }
                                queueRefresh()
                            } catch (_: Throwable) {
                            }
                        }
                    }
                )
            } catch (t: Throwable) {
                log("ctor hook failed: $t")
            }

            // ★ 安全网：`onBind`。
            //
            //   构造器钩子在某些时序下会错过（比如我们的模块比监听器实例晚装载）。
            //   onBind 在"系统把监听器绑上"时一定会走一次，且**在构造之后、回调之前**，
            //   所以这里再抓一次实例 + 类，两处互补，缺一不可。
            try {
                Hook.hookAllMethods(
                    Class.forName("android.service.notification.NotificationListenerService"),
                    "onBind",
                    object : MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val inst = param.thisObject ?: return
                                nlsInstance = inst
                                val c = inst.javaClass ?: return
                                if (hookedListeners.add(c.name)) {
                                    log("discovered listener class (onBind): ${c.name}")
                                    hookListenerMethods(c)
                                }
                            } catch (_: Throwable) {
                            }
                        }
                    }
                )
            } catch (t: Throwable) {
                log("onBind hook failed: $t")
            }

            log("NotificationListenerService trigger hooked")
        } catch (t: Throwable) {
            log("NotificationListenerService hook failed: $t")
        }

        // ★ 系统那张灵动通知窗口彻底不显示：我们自己开窗口。
        //   只拦 Dialog.show（m 继承自 Dialog），其它生命周期方法一概不碰 ——
        //   少碰系统状态就少一份把 SystemUI 搞崩的风险。
        Hook.hookAllMethods(Dialog::class.java, "show", object : MethodHook() {
            // ★ HIGHEST：必须抢在 ROM 自己的 Dialog.show 之前返回。
            //   用 DEFAULT 时实测偶尔仍会先闪一帧系统胶囊再被压掉 —— 观感上是"闪一下"。
            override val priority: HookPriority get() = HookPriority.HIGHEST

            // 101 的 setId：管理器里能直接看到这条是谁挂的
            override val id: String get() = "mimu.island.dialogShow"

            override fun beforeHookedMethod(param: MethodHookParam) {
                try {
                    val d = param.thisObject as? Dialog ?: return
                    if (!looksLikeSystemIsland(d)) return
                    if (IslandCfg.readStyle().on) {
                        param.result = null
                        // 系统岛准备显示 == 有新通知，顺手刷一次
                        queueRefresh()
                    }
                } catch (_: Throwable) {
                }
            }
        })

        // 设置页「恢复被滑走的通知」：清空隐藏集合，通知栏完全不动
        try {
            a.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    hidden.clear()
                    expanded = false
                    topKey = null
                    queueRefresh()
                    log("hidden notifications restored")
                }
            }, IntentFilter(ACTION_RESET))
        } catch (t: Throwable) {
            log("reset receiver failed: $t")
        }

        val h = Handler(Looper.getMainLooper())
        handler = h
        h.postDelayed(object : Runnable {
            override fun run() {
                try {
                    refresh()
                } catch (t: Throwable) {
                    log("tick: $t")
                }
                try {
                    h.postDelayed(this, TICK_MS)
                } catch (_: Throwable) {
                }
            }
        }, 1500L)
        // ★ 2026-11-28：主动请求一次**重绑监听器**。
        //
        //   为什么需要：SystemUI 的 NotificationListener 实例在我们装载 hook 之前
        //   就已经构造好了 —— 构造器钩子和 onBind 钩子都赶不上，nlsInstance 一直是 null，
        //   于是既收不到事件、也没法 getActiveNotifications()，岛永远没数据。
        //   requestRebind() 会让系统把监听器解绑再绑一次：绑定必然走 onBind，
        //   我们的钩子就能拿到实例和真实类名，之后一切都通了。
        //   只请求一次（4 秒后），不做循环 —— 反复重绑会打断通知订阅，得不偿失。
        h.postDelayed({
            try {
                val flat = try {
                    android.provider.Settings.Secure.getString(
                        a.contentResolver, "enabled_notification_listeners"
                    ).orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                val targets = flat.split(":").filter { it.contains(SYSUI) }
                if (targets.isEmpty()) {
                    log("requestRebind skipped: no systemui listener in settings")
                } else {
                    val cls = Class.forName("android.service.notification.NotificationListenerService")
                    val m = cls.getMethod(
                        "requestRebind", android.content.ComponentName::class.java
                    )
                    targets.forEach { n ->
                        try {
                            val cn = android.content.ComponentName.unflattenFromString(n) ?: return@forEach
                            m.invoke(null, cn)
                            log("requestRebind → $n")
                        } catch (t: Throwable) {
                            log("requestRebind one failed: ${t.message}")
                        }
                    }
                }
            } catch (t: Throwable) {
                log("requestRebind failed: ${t.message}")
            }
        }, 4000L)

        // ★ 2026-11-29：侧边栏也搬进 SystemUI（不再需要悬浮窗权限与常驻通知）
        // ★ 2026-12-05 修「侧边栏点了没反应」：这个入口在 **两个系统界面进程**里都会跑
        //   （com.android.systemui 和 com.android.systemui:ImageWallpaper），
        //   于是右缘叠了两条把手、各自开一个面板，点上去互相盖住。
        //   只在主进程装一次；别的进程直接跳过。
        try {
            val proc = runCatching {
                // cmdline 以 NUL 结尾，换成空格后 trim
                java.io.File("/proc/self/cmdline").readText()
                    .replace(0.toChar(), ' ').trim()
            }.getOrDefault("")
            if (proc == "com.android.systemui") {
                SidebarHook.install(a)
                log("sidebar hook installed in $proc")
            } else {
                log("sidebar hook skipped in $proc")
            }
        } catch (t: Throwable) {
            log("sidebar hook install failed: ${t.message}")
        }

        try {
            installShadeWatcher()
        } catch (t: Throwable) {
            log("shade watcher install failed: ${t.message}")
        }

        log("bootstrap ok (stacked island + media session)")
    }

    private fun queueRefresh() {
        val h = handler ?: return
        if (refreshQueued) return
        refreshQueued = true
        try {
            h.post {
                refreshQueued = false
                try {
                    refresh()
                } catch (t: Throwable) {
                    log("queued refresh: $t")
                }
            }
        } catch (_: Throwable) {
            refreshQueued = false
        }
    }

    /** 已经挂过回调的监听器类名（构造器会来好几次，别重复挂）。 */
    private val hookedListeners: MutableSet<String> =
        java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * 给"真实的"监听器子类挂上三个回调。
     *
     * 与 install() 里那张硬编码候选表是同一套逻辑，区别只在**类是怎么来的**：
     * 这里是从构造器拿到的真实类，所以一定命中。
     */
    private fun hookListenerMethods(c: Class<*>) {
        Hook.hookAllMethods(c, "onNotificationPosted", object : MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    nlsInstance = param.thisObject
                    val sbn = param.args?.getOrNull(0) as? StatusBarNotification
                    val k = sbn?.key
                    if (sbn != null && k != null) {
                        synchronized(notiCache) { notiCache[k] = sbn }
                    }
                    queueRefresh()
                } catch (_: Throwable) {
                }
            }
        })
        Hook.hookAllMethods(c, "onNotificationRemoved", object : MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    val sbn = param.args?.getOrNull(0) as? StatusBarNotification
                    val k = sbn?.key
                    if (k != null) {
                        synchronized(notiCache) { notiCache.remove(k) }
                    } else {
                        synchronized(notiCache) { notiCache.clear() }
                    }
                    queueRefresh()
                } catch (_: Throwable) {
                }
            }
        })
        Hook.hookAllMethods(c, "onListenerConnected", object : MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    nlsInstance = param.thisObject
                    log("listener connected, pulling active notifications")
                    queueRefresh()
                } catch (_: Throwable) {
                }
            }
        })
    }

    // ------------------------------------------------------------------
    //  心跳
    // ------------------------------------------------------------------
    private fun refresh() {
        val a = app ?: return
        val style = IslandCfg.readStyle()
        if (!style.on) {
            releaseAll()
            return
        }

        // 自动隐藏的抑制期：通知集合没变化就一直不出现（见 hiddenKeys 注释）
        hiddenKeys?.let { hk ->
            if (keysSignature() == hk) return
            hiddenKeys = null
            lastActiveAt = SystemClock.uptimeMillis()
        }

        // ★ 2026-11-29 新增（需求）：**下拉通知栏时岛自动隐藏**。
        //   岛的意义是"不打扰地看一眼"，使用者主动拉开通知栏时，
        //   真正的通知列表已经铺满屏幕，岛再压在上面就是重复信息。
        //   shadeOpen 由 IStatusBar$Stub.onTransact 的事务码维护（见 installShadeWatcher）。
        if (shadeOpen || IslandWindow.shadeExpanded(a)) {
            releaseAll()
            return
        }

        // ★ 2026-11-29 新增：无操作 N 秒自动隐藏（默认 30，可关）。
        //   计时基准是 lastActiveAt —— 任何一次点击/长按都会把它顶到当下，
        //   所以"正在看岛"的时候不会突然消失。
        if (style.autoHideSec > 0) {
            val idle = SystemClock.uptimeMillis() - lastActiveAt
            if (holding && idle > style.autoHideSec * 1000L) {
                log("auto hide after ${style.autoHideSec}s idle")
                hiddenKeys = keysSignature()
                releaseAll()
                return
            }
        }
        // ★ 2026-11-21 关键修复：这里原来有一行 `val sb = statusBar ?: return`。
        //
        //   statusBar 是 SystemUI 那个 StatusBar 对象的实例，靠 hook 它的构造函数拿到 ——
        //   这台设备的类名对不上（statusbar.phone.StatusBar 不存在），于是 statusBar 永远是 null，
        //   refresh() 在第一行就 return 了，**collect() 一次都没被执行过**。
        //   表现就是：通知来了、日志也没报错、但灵动通知永远不出现。
        //
        //   现在通知数据来自自己维护的 notiCache（AOSP 标准回调），
        //   已经不需要 StatusBar 实例了，所以这个前置条件整个去掉。

        // null = 读取失败，保持上一轮状态，不误判成「通知栏空了」
        val list = try {
            collect(a, style)
        } catch (t: Throwable) {
            log("collect: $t")
            null
        } ?: return

        holding = list.isNotEmpty()
        if (list.isEmpty()) {
            expanded = false
            wasExpanded = false
            expandedSig = ""
            expandedScroll = 0
            topKey = null
            releaseAll()
            return
        }

        try {
            render(a, style, list)
        } catch (t: Throwable) {
            log("render: $t")
        }
    }

    // ------------------------------------------------------------------
    //  通知采集 + 分类
    // ------------------------------------------------------------------
    private fun collect(a: Application, s: IslandCfg.Style): List<Noti>? {
        // ★ 2026-11-21 修「灵动通知没数据」：
        //
        //   旧实现靠反射读 `StatusBar.mNotificationData.entries`，
        //   而这两个字段名（F_DATA / F_ENTRIES）是**混淆过的**。
        //   本机实测直接抛 `NoSuchFieldError: StatusBar#asn`，
        //   于是 collect 每秒失败一次，灵动通知永远拿不到东西 —— 看起来就是"没用了"。
        //
        //   现在数据源换成**自己维护的缓存**：由 NotificationListenerService 的
        //   onNotificationPosted / onNotificationRemoved 维护（见 install() 里的 hook）。
        //   那两个方法是 AOSP 标准 API，参数直接就是 StatusBarNotification，
        //   全程不碰任何 ROM 内部字段名，换设备照样工作。
        val snapshot = try {
            ArrayList(notiCache.values)
        } catch (_: Throwable) {
            return null
        }
        if (snapshot.isEmpty()) {
            // SystemUI 刚启动：缓存是空的，主动向系统要一次当前通知列表。
            // getActiveNotifications() 是 AOSP 标准方法，任何 ROM 都有。
            try {
                val inst = nlsInstance
                if (inst != null) {
                    val m = inst.javaClass.getMethod("getActiveNotifications")
                    @Suppress("UNCHECKED_CAST")
                    val arr = m.invoke(inst) as? Array<StatusBarNotification>
                    if (arr != null) {
                        synchronized(notiCache) {
                            arr.forEach { x -> x.key?.let { notiCache[it] = x } }
                        }
                        log("pulled ${arr.size} active notifications")
                    }
                }
            } catch (t: Throwable) {
                // ★ 原来这里是 catch(_) —— 排障时一行日志都没有，只能瞎猜。
                //   getActiveNotifications 在部分 ROM 上会因为权限/时序抛异常，必须看得见。
                log("getActiveNotifications failed: ${t.javaClass.simpleName}: ${t.message}")
            }
            if (notiCache.isEmpty()) return null
            snapshot.clear()
            synchronized(notiCache) { snapshot.addAll(notiCache.values) }
        }
        // ★ 2026-11-29 新功能（默认关闭）：「应用在前台时，不在岛上显示它的通知」。
        //   判定用 ActivityManager.getRunningAppProcesses —— SystemUI 是 system uid，
        //   能拿到全量进程；取 importance == FOREGROUND 的第一个进程，
        //   去掉 ":remote" 之类的子进程后缀就是包名。
        //   为什么要这个功能：正在用网易云时，岛上再弹一张"正在播放"是纯噪声，
        //   使用者已经在那个界面里了；退出应用后才需要岛来接管。
        val fgPkg = if (s.hideFg) foregroundPackage(a) else null

        val pm = a.packageManager
        val now = SystemClock.uptimeMillis()
        val alive = HashSet<String>()
        val out = ArrayList<Noti>(snapshot.size)

        for (e in snapshot) {
            try {
                // ★★ 2026-11-28 关键修复：**这就是"灵动通知永远不出现"的真正原因**。
                //
                //   notiCache 的声明是 `LinkedHashMap<String, StatusBarNotification>` ——
                //   里面存的一直就是通知对象本身。但这里却按"Entry"去取 `ejq` 字段
                //   （那是 ROM 里 StatusBarNotificationEntry -> SBN 的混淆字段名）：
                //     · StatusBarNotification 上根本没有 ejq 字段 → getObjectField 返回 null
                //     · `?: continue` → **每一条通知都被跳过** → out 为空
                //     · 空列表 → releaseAll() → 岛收起 → 看起来"完全没反应"
                //   事件、缓存、心跳全都是好的，唯独在最后一步把数据全丢了。
                //
                //   现在两种形态都认：已经是 SBN 就直接用，是 Entry 才去取字段。
                //   （保留 Entry 分支是为了兼容将来改成读 NotificationData 的路径。）
                val sbn = when (e) {
                    is StatusBarNotification -> e
                    else -> Hook.getObjectField(e ?: continue, F_SBN) as? StatusBarNotification
                } ?: continue
                val n = sbn.notification ?: continue
                if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                val key = sbn.key ?: continue
                val pkg = sbn.packageName ?: continue
                // ★ 2026-11-29 修复：**自己的通知不进岛**。
                //   侧边栏是前台服务，必须常驻一条通知；它以前会被当成普通通知
                //   浮到灵动通知里（使用者看到"侧边栏常驻中"那条），既打扰又莫名其妙。
                //   岛是给"别的应用"的通知用的，自己的状态不该占这个位置。
                if (pkg == a.packageName) continue
                // 前台应用过滤：正在用的应用不占岛
                if (fgPkg != null && pkg == fgPkg) continue
                alive.add(key)

                val ex = n.extras
                // 用 Bundle.get() 再强转，避开不同 API 上 getParcelable 泛型重载的差异
                val token = try {
                    ex?.get(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token
                } catch (_: Throwable) {
                    null
                }
                val media = s.media && isMedia(n, ex, token)
                val persistent = media || isPersistent(n)

                // USB 调试 / 开发者选项 / LSPosed 状态：常驻但没意义，忽略
                if (s.ignoreSys && !persistent && isSystemOngoing(pkg, n)) continue
                if (hidden.contains(key)) continue

                // 普通通知：5 秒后自动消失
                if (persistent) {
                    firstSeen.remove(key)
                } else {
                    val t0 = firstSeen[key]
                    if (t0 == null) {
                        firstSeen[key] = now
                    } else if (now - t0 > s.timeoutSec * 1000L) {
                        continue
                    }
                }

                val label: CharSequence = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))
                } catch (_: Throwable) {
                    pkg
                }
                val title = ex?.getCharSequence(Notification.EXTRA_TITLE) ?: ""
                val text = ex?.getCharSequence(Notification.EXTRA_TEXT)
                    ?: ex?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ""

                val acts = ArrayList<Act>(2)
                if (s.actions) {
                    try {
                        n.actions?.take(2)?.forEach { ac ->
                            if (ac != null) acts.add(Act(ac.title ?: "", ac.actionIntent))
                        }
                    } catch (_: Throwable) {
                    }
                }

                out.add(
                    Noti(
                        key = key,
                        pkg = pkg,
                        appLabel = label,
                        title = if (title.isEmpty()) label else title,
                        text = if (text.isEmpty()) label else text,
                        time = sbn.postTime,
                        intent = n.contentIntent,
                        icon = iconOf(pm, pkg),
                        color = n.color,
                        actions = acts,
                        media = media,
                        token = token,
                        persistent = persistent,
                        progressCur = try {
                            ex?.getInt(Notification.EXTRA_PROGRESS, 0) ?: 0
                        } catch (_: Throwable) {
                            0
                        },
                        progressMax = try {
                            ex?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0
                        } catch (_: Throwable) {
                            0
                        }
                    )
                )
            } catch (_: Throwable) {
            }
        }

        firstSeen.keys.retainAll(alive)
        hidden.retainAll(alive)
        // 清掉已消失通知的 MediaController，避免泄漏
        val dead = controllers.keys.filter { it !in alive }
        for (k in dead) {
            try {
                controllers.remove(k)?.unregisterCallback(mediaCb)
            } catch (_: Throwable) {
            }
            controllerTokens.remove(k)
        }

        // 媒体常驻卡优先置顶，其余按时间倒序；使用者手动置顶的排最前
        out.sortWith(compareByDescending<Noti> { it.media }.thenByDescending { it.time })
        val tk = topKey
        if (tk != null) {
            val picked = out.firstOrNull { it.key == tk }
            if (picked != null) {
                out.remove(picked)
                out.add(0, picked)
            } else {
                topKey = null
            }
        }
        return out
    }

    /**
     * 当前前台应用的包名（取不到返回 null）。
     *
     * ★ 只认 importance == IMPORTANCE_FOREGROUND 的进程，且排除自己的子进程。
     *   失败（权限/异常）时返回 null —— 功能静默失效，绝不因为取不到前台就吞通知。
     */
    /** 当前缓存里通知的集合指纹（key 排序后拼串，够用且便宜）。 */
    private fun keysSignature(): String = try {
        synchronized(notiCache) { notiCache.keys.joinToString(",") }
    } catch (_: Throwable) {
        ""
    }

    private fun foregroundPackage(a: Application): String? = try {
        val am = a.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val procs = am?.runningAppProcesses
        procs?.firstOrNull { it.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND }
            ?.processName
            ?.substringBefore(':')
    } catch (_: Throwable) {
        null
    }

    private fun isMedia(n: Notification, ex: android.os.Bundle?, token: MediaSession.Token?): Boolean {
        if (token != null) return true
        if (n.category == Notification.CATEGORY_TRANSPORT) return true
        val tpl = try {
            ex?.getString(KEY_TEMPLATE)
        } catch (_: Throwable) {
            null
        }
        return tpl?.contains("MediaStyle") == true
    }

    private fun isPersistent(n: Notification): Boolean {
        if (n.flags and FLAG_FG_SERVICE != 0) return true
        val c = n.category
        return c == Notification.CATEGORY_CALL ||
                c == Notification.CATEGORY_NAVIGATION ||
                c == Notification.CATEGORY_ALARM
    }

    private fun isSystemOngoing(pkg: String, n: Notification): Boolean {
        if (n.flags and Notification.FLAG_ONGOING_EVENT == 0) return false
        return pkg == "android" || pkg == "com.android.systemui" ||
                pkg.startsWith("com.android.server")
    }

    private fun iconOf(pm: PackageManager, pkg: String): Drawable? {
        if (icons.containsKey(pkg)) return icons[pkg]
        val d = try {
            pm.getApplicationIcon(pkg)
        } catch (_: Throwable) {
            null
        }
        icons[pkg] = d
        return d
    }

    // ------------------------------------------------------------------
    //  MediaSession 接入（网易云手表版实测路径）
    // ------------------------------------------------------------------
    private fun controllerOf(a: Application, n: Noti): MediaController? {
        val token = n.token ?: return null
        val old = controllers[n.key]
        if (old != null && controllerTokens[n.key] === token) return old
        try {
            old?.unregisterCallback(mediaCb)
        } catch (_: Throwable) {
        }
        return try {
            val fresh = MediaController(a, token)
            fresh.registerCallback(mediaCb)
            controllers[n.key] = fresh
            controllerTokens[n.key] = token
            log("media session attached: ${n.pkg}")
            fresh
        } catch (t: Throwable) {
            log("media controller failed: $t")
            null
        }
    }

    private fun mediaOf(a: Application, n: Noti): Media? {
        val c = controllerOf(a, n) ?: return null
        return try {
            val md = c.metadata
            val ps = c.playbackState
            val playing = ps?.state == PlaybackState.STATE_PLAYING
            val raw = ps?.position ?: 0L

            // ★ 2026-11-21 进度条修复（使用者报的两个现象：一直 0 / 继续播放后卡在暂停位置）。
            //
            //   旧写法用 `ps.lastPositionUpdateTime` 去推算：
            //     pos = raw + (now - lastPositionUpdateTime) * speed
            //   这个字段**很多播放器根本不刷新**（网易云手表版实测就不刷），
            //   于是 (now - lastPositionUpdateTime) 越算越大或者恒为怪值，
            //   表现就是：播放中不动、暂停后继续又跳回暂停的位置。
            //
            //   现在改成**自己维护锚点**：记住上次算出的位置和时间戳，
            //   播放中按经过的毫秒数自己往前推；只有在检测到"应用报的位置
            //   和推算值差超过 1.5 秒"时才认为发生了 seek，采信应用的值。
            val now = SystemClock.elapsedRealtime()
            val old = progressAnchor[n.key]
            val speed = ps?.playbackSpeed?.takeIf { it > 0f } ?: 1f
            val predicted: Long = old?.let {
                if (it.playing) it.pos + ((now - it.at) * speed).toLong() else it.pos
            } ?: raw
            val pos = when {
                old == null -> raw
                // 应用报的位置变了 → 真的发生了 seek / 切歌，采信应用的
                raw != old.raw -> raw
                // 在播（且应用没报新位置）→ 用我们的推算，进度条自己往前走
                playing -> predicted
                // 暂停 → 停在最后算出的位置
                else -> old.pos
            }
            progressAnchor[n.key] = ProgAnchor(pos, now, playing, raw)
            val dur = if (md != null && md.containsKey(MediaMetadata.METADATA_KEY_DURATION)) {
                md.getLong(MediaMetadata.METADATA_KEY_DURATION)
            } else 0L
            val art = try {
                md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            } catch (_: Throwable) {
                null
            }
            val t = md?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotEmpty() }
                ?: n.title
            val ar = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotEmpty() }
                ?: n.text
            Media(
                title = t,
                artist = ar,
                art = art,
                playing = playing,
                posMs = pos.coerceAtLeast(0L),
                durMs = dur.coerceAtLeast(0L),
                supports = ps?.actions ?: 0L
            )
        } catch (t: Throwable) {
            log("mediaOf: $t")
            null
        }
    }

    /** which: 0=上一首 1=播放/暂停 2=下一首 */
    private fun control(n: Noti, which: Int) {
        try {
            val c = controllers[n.key] ?: return
            val tc = c.transportControls ?: return
            when (which) {
                0 -> tc.skipToPrevious()
                2 -> tc.skipToNext()
                else -> {
                    val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
                    if (playing) tc.pause() else tc.play()
                }
            }
            log("media control $which -> ${n.pkg}")
            queueRefresh()
        } catch (t: Throwable) {
            log("control: $t")
        }
    }

    // ------------------------------------------------------------------
    //  窗口与堆叠容器
    // ------------------------------------------------------------------
    /**
     * 真正的堆叠：所有卡片叠在同一个 FrameLayout 里，越靠后越往下错位、越窄越暗，
     * 只露出一条边；最上层(最后 addView)是当前通知。窗口高度只比单张卡片高一点。
     */
    private fun render(a: Application, s: IslandCfg.Style, list: List<Noti>) {
        // ★ 记下进入本次渲染前的展开状态：只有「展开态 ↔ 堆叠态」真的切换时才播
        //   弹出 / 收回动效。内容变化（来新通知、进度刷新）不弹 —— 否则每秒心跳都会弹一下。
        val wasExpBefore = wasExpanded
        // 心跳 1s 一次；展开态若每次都重建，正在下滑选择的 ScrollView 会被拆掉、跳回顶部。
        // 所以展开态只在「通知内容 / 尺寸参数」真变了才重画，并记住滚动位置。
        if (expanded) {
            if (!wasExpanded) expandedScroll = 0
            val sig = list.joinToString(";") {
                // 媒体卡不带 text（里面是每秒变化的播放时间），否则展开态也每秒重建
                val body = if (it.media) "" else it.text
                "${it.key}|${it.title}|$body|" +
                        (if (it.media) (if (mediaOf(a, it)?.playing == true) "1" else "0") else "-")
            } +
                    "|${s.max}|${s.itemDp}|${s.peekDp}|${s.marginDp}|${s.textSp}|" +
                    "${s.media}|${s.actions}|${s.progress}|${s.timeoutSec}|${s.ignoreSys}"
            wasExpanded = true
            // 展开态和堆叠态是两套不同的树，切回来时必须强制重建
            stackSig = ""
            if (sig == expandedSig) {
                // ★★ 2026-11-28 关键修复：这里原来直接 `return` —— 展开状态下
                //   心跳每秒进来一次、签名没变就直接退出，**进度条再也不刷新**，
                //   于是"展开后音乐进度停在某一秒"。现在退出前先把进度同步一次：
                //   只改两根 View 的宽度和一个时间文本，代价可以忽略。
                IslandWindow.canvas?.let { cv -> syncMediaProgress(a, cv, list) }
                return
            }
            expandedSig = sig
        } else {
            wasExpanded = false
            expandedSig = ""
            expandedScroll = 0
        }

        val dm = a.resources.displayMetrics
        // ★ 2026-11-29：**展开态用独立高度**。
        //   收起态 92dp 是"扫一眼"的尺寸；展开后要塞下歌名/歌手/进度条/三个播放键，
        //   两者共用一个值时，展开后的卡片高度不变 → 内容被压扁、控件几乎看不见。
        //   这里一处切换，下游 ensure()/renderExpanded()/关闭按钮全部自动跟着变。
        val itemPx = ((if (expanded) s.itemExpDp else s.itemDp) * dm.density).toInt()
        // 背景开关/模式先落到字段上，卡片取色时要用（见 cardColorNow）
        bgOn = s.bgOn
        bgMode = s.bgMode

        val peekPx = (s.peekDp * dm.density).toInt()
        // ★ 2026-11-21：收起态要「窄」（使用者要短灵动通知），展开态要「宽」（要放内容）。
        //   以前两者共用一个 marginDp，结果要么岛太宽、要么展开时内容挤成一团。
        //   现在展开态固定 8dp 贴边，收起态用配置值（默认 52dp → 胶囊约 264px）。
        val marginDp = if (expanded) 8 else s.marginDp
        val marginPx = (marginDp * dm.density).toInt()
        val padPx = (3 * dm.density).toInt()
        val screenW = dm.widthPixels
        // ★ 2026-11-28 需求「灵动通知可以调长度、宽度」：
        //   widthDp > 0 时用使用者设的固定宽度（居中），否则沿用"左右留 margin"的老算法。
        //   展开态仍然贴边（内容多，撑满更好读）。
        val winW = if (!expanded && s.widthDp > 0) {
            (s.widthDp * dm.density).toInt().coerceAtMost(screenW)
        } else if (marginPx <= 0) {
            screenW
        } else {
            (screenW - marginPx * 2).coerceAtLeast(120)
        }
        // ★ 堆叠圆：收起态且不止一条时，右侧留出圆的宽度 —— 使用者要的是
        //   「一个窄胶囊 + 旁边一个圆」，没有堆叠时这个圆不出现。
        val badgePx = if (!expanded && list.size > 1) (26 * dm.density).toInt() else 0
        val baseW = (winW - padPx * 2 - badgePx).coerceAtLeast(100)
        // 贴在状态栏下面，留 4dp 呼吸
        val topPx = IslandWindow.statusBarHeight(a) + (4 * dm.density).toInt()

        // 先按「单张卡」开窗，render 完再按真实内容高度 update
        val stack = IslandWindow.ensure(a, winW, itemPx + padPx * 2, topPx) ?: return

        // ★ 2026-11-28 需求：更透明 + 支持自定义背景（不透明 / 半透明 / 纯背景）。
        //   实现放在"窗口这一层"，而不是每张卡片各画一遍：
        //     · 背景图铺满整块画布，卡片改成半透明黑压在上面 —— 一张图一个观感；
        //     · 透明度（alphaPct）作用在整块画布上，滑杆一拉立刻见效，不用重建卡片。
        try {
            stack.alpha = (s.alphaPct / 100f).coerceIn(0.2f, 1f)
            IslandWindow.applyBackground(a, s)
        } catch (_: Throwable) {
        }

        if (expanded) {
            renderExpanded(
                a, s, list, stack, itemPx, peekPx, padPx, winW, baseW,
                pop = !wasExpBefore
            )
            return
        }

        IslandWindow.setBackdrop(false)
        val shown = list.take(s.max)

        // 内容没变就别重建。心跳是 1 秒一次，以前每次 removeAllViews + 重建全部卡片：
        //   · 会把「按下态 / 长按计时」一起清掉，正好落在一次点击的 DOWN 与 UP 之间就丢点击；
        //   · 每秒钟新建几十个 View，白白耗电、耗 CPU（这块手表只有 780mAh）。
        // 媒体卡片带进度条，把秒数算进签名，进度才会继续走。
        // 媒体卡片的进度不再算进内容签名：播放时每秒重建整棵叠层，既费电，
        // 又正好落在一次点击的 DOWN/UP 之间就会把点击吃掉。
        // 签名只区分「在播 / 暂停」，位置交给 syncMediaProgress 就地刷新。
        val sigNow = buildString {
            append(s.max).append('|').append(s.itemDp).append('|').append(s.peekDp)
            append('|').append(s.marginDp).append('|').append(s.textSp)
            append('|').append(s.media).append('|').append(s.actions).append('|').append(s.progress)
            shown.forEach { n ->
                append('\n').append(n.key).append('|').append(n.title)
                // ★★ 2026-11-29 修「灵动通知一闪一闪」：
                //   媒体卡的正文里带播放时间（0:26 / 3:55），**每秒都在变**。
                //   它进了签名 → 签名每秒不同 → 每秒整块重建卡片 → 肉眼就是闪。
                //   时间不进签名，进度改由 syncMediaProgress 就地改宽度（不重建视图）。
                if (!n.media) append('|').append(n.text)
                if (n.media) append('|').append(if (mediaOf(a, n)?.playing == true) "1" else "0")
            }
        }
        if (sigNow == stackSig) {
            // 内容没变：只改进度条，其它视图一个都不动（保住按压态与点击）
            syncMediaProgress(a, stack, shown)
            return
        }
        stackSig = sigNow

        stack.removeAllViews()

        // shown 已按重要度/时间排好，倒序后「最不重要先加=最底层，最重要最后加=最上层」
        val ordered = shown.asReversed()
        ordered.forEachIndexed { i, n ->
            val level = ordered.size - 1 - i     // 0 = 最上层
            val w = (baseW - level * (5 * dm.density).toInt()).coerceAtLeast(100)
            val lp = FrameLayout.LayoutParams(w, itemPx, Gravity.TOP or Gravity.START)
            lp.topMargin = padPx + level * peekPx
            lp.leftMargin = padPx

            val card = if (n.media && s.media) {
                buildMediaCard(a, n, mediaOf(a, n), s, itemPx, level, list.size, false)
            } else {
                buildNotiCard(a, n, s, itemPx, level, list.size, false)
            }
            bindSideSwipe(card, n.key)
            card.scaleX = (1f - level * 0.035f).coerceAtLeast(0.82f)
            card.scaleY = (1f - level * 0.035f).coerceAtLeast(0.82f)
            card.alpha = if (level == 0) 1f else (1f - level * 0.12f).coerceAtLeast(0.5f)
            stack.addView(card, lp)
        }

        // ── 堆叠计数圆 ──
        // ★ 原话：窄灵动通知旁边画一个圆，没有堆叠时这个圆不出现。
        //   这里做成「蓝色实心圆 + 白色数字」，圆和胶囊等高居中，视觉上像
        //   灵动通知的「次要活动」。数字超过 9 显示 9+。
        if (badgePx > 0) {
            val d = (22 * dm.density).toInt()
            val badge = TextView(a).apply {
                text = if (shown.size > 9) "9+" else shown.size.toString()
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 9f
                gravity = Gravity.CENTER
                includeFontPadding = false
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF0A84FF.toInt())
                    setStroke((1 * dm.density).toInt(), 0x40FFFFFF)
                }
            }
            val blp = FrameLayout.LayoutParams(d, d, Gravity.TOP or Gravity.END)
            blp.topMargin = padPx + (itemPx - d) / 2
            blp.rightMargin = padPx
            stack.addView(badge, blp)
        }

        val h = itemPx + (shown.size - 1).coerceAtLeast(0) * peekPx + padPx * 2
        // 刚从展开态收回来 → 播「缩回」；否则只是内容变化，直接改尺寸
        IslandWindow.updateAnimated(winW, h, if (wasExpBefore) 2 else 0)
        // 刚建好的树也同步一次播放位置（进度条初值可能与当前进度差半秒）
        syncMediaProgress(a, stack, shown)
    }

    /**
     * 媒体进度就地刷新：只改进度条权重与时间文字，**不重建任何视图**。
     *
     * 为什么必须这么做：指纹里带「播放秒数」的旧写法，播歌时每秒把整棵叠层
     * removeAllViews 再重建一遍 —— 一块 780mAh 的表上这是实打实的耗电，
     * 而且一旦重建正好落在一次点击的 DOWN 与 UP 之间，点击就丢了。
     * 现在改成按 tag 找控件原地改数值，开销只有两次 setLayoutParams。
     */
    /**
     * 就地刷新媒体进度（不重建卡片）。
     *
     * ★ 2026-11-28：改成只更新 [MediaBar] 与时间文本。
     *   上一版是靠改两个子 View 的 weight 实现的，换掉视图类型后那段就废了；
     *   现在一次 findViewWithTag 拿到底层视图，直接把比例/时间塞进去。
     */
    private fun syncMediaProgress(a: Application, stack: ViewGroup, list: List<Noti>) {
        list.forEach { n ->
            if (!n.media) return@forEach
            try {
                val m = mediaOf(a, n) ?: return@forEach
                if (m.durMs <= 0L) return@forEach
                val pct = ((m.posMs * 100f) / m.durMs).coerceIn(0f, 100f)

                val mb = stack.findViewWithTag<View>("bar:${n.key}") as? MediaBar
                mb?.setProgress(pct / 100f, m.playing, m.posMs, m.durMs)

                val timeText = stack.findViewWithTag<View>("time:${n.key}") as? TextView
                val line = "${ms(m.posMs)} / ${ms(m.durMs)}"
                if (timeText != null && timeText.text.toString() != line) {
                    timeText.text = line
                }
            } catch (_: Throwable) {
                // 单张卡片刷新失败不影响其它卡片，更不影响通知栏
            }
        }
    }

    /**
     * 展开态：按一下堆叠后显示全部通知，放进 ScrollView 里向下滑挑选。
     * 每张卡片右侧有 ×，侧滑（左右都行）也能关；纵向拖动一律交给 ScrollView 滚动。
     */
    private fun renderExpanded(
        a: Application, s: IslandCfg.Style, list: List<Noti>,
        stack: FrameLayout, itemPx: Int, peekPx: Int, padPx: Int, winW: Int, baseW: Int, pop: Boolean = false) {
        val ctx = a
        val density = ctx.resources.displayMetrics.density
        stack.removeAllViews()
        // 展开态需要一块底：否则半透明列表压在桌面 / 应用上，字看不清
        // ★ 2026-11-21：展开态底板的圆角 20 → 26dp，配合「圆润一点」的要求；
        //   卡片本身已经是 itemPx 半径的全胶囊，不需要再动
        IslandWindow.setBackdrop(true, (26 * density).toInt())

        val scroll = IslandScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padPx, padPx, padPx, padPx)
        }

        box.addView(
            TextView(ctx).apply {
                text = "▴ 收起（${list.size} 条 · 向下滑选择 · 侧滑 / × 只关卡片）"
                setTextColor(Color.argb(220, 150, 205, 255))
                textSize = (s.textSp - 3).coerceAtLeast(9).toFloat()
                setPadding((4 * density).toInt(), 0, 0, (6 * density).toInt())
                isClickable = true
                setOnClickListener {
                    expanded = false
                    queueRefresh()
                }
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val closeW = (22 * density).toInt()
        list.forEach { n ->
            val card = if (n.media && s.media) {
                buildMediaCard(ctx, n, mediaOf(a, n), s, itemPx, 0, list.size, true)
            } else {
                buildNotiCard(ctx, n, s, itemPx, 0, list.size, true)
            }
            val row = FrameLayout(ctx).apply { tag = n.key }
            row.addView(
                card,
                FrameLayout.LayoutParams(
                    (baseW - closeW).coerceAtLeast(100), itemPx,
                    Gravity.TOP or Gravity.START
                )
            )
            row.addView(
                TextView(ctx).apply {
                    text = "×"
                    gravity = Gravity.CENTER
                    setTextColor(Color.argb(225, 255, 165, 165))
                    textSize = (s.textSp + 2).toFloat()
                    background = roundedBg(closeW, density, 0x33FFFFFF.toInt())
                    isClickable = true
                    setOnClickListener { hideCard(n.key) }
                },
                FrameLayout.LayoutParams(closeW, closeW, Gravity.TOP or Gravity.END).apply {
                    topMargin = (3 * density).toInt()
                }
            )
            // 侧滑整行关闭：手势挂在卡片上（它自己会处理 DOWN），平移的是整行（卡片 + ×）。
            // 横向手势和纵向滚动天然不冲突，所以展开态不需要再靠「快速 / 时间窗」来猜意图。
            bindSideSwipe(card, n.key, row)
            box.addView(
                row,
                LinearLayout.LayoutParams(baseW, itemPx).apply {
                    setMargins(0, 0, 0, peekPx)
                }
            )
        }

        scroll.addView(
            box,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        scroll.onScroll = { expandedScroll = it }
        stack.addView(
            scroll,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        if (expandedScroll > 0) {
            scroll.post {
                try {
                    scroll.scrollTo(0, expandedScroll)
                } catch (_: Throwable) {
                }
            }
        }

        val wanted = padPx * 2 + (itemPx + peekPx) * list.size + (30 * density).toInt()
        val maxH = (a.resources.displayMetrics.displayHeight()).toInt()
        // 刚展开 → 播「弹出」；其余（内容变化）直接改尺寸
        IslandWindow.updateAnimated(winW, wanted.coerceAtMost(maxH), if (pop) 1 else 0)

        // ★ 2026-11-21 反馈「展开的时候不够美观，还卡」。
        //   原来只有窗口尺寸在变，里面的内容是一下子出现的 —— 看着像"啪"地糊上去。
        //   这里补一段内容层的入场：从顶部为轴心、纵向压到 80% 再弹回来，
        //   同时淡入。用 ViewPropertyAnimator（跑在 RenderThread 上，不占主线程），
        //   所以不会加重展开时的卡顿。
        if (pop) {
            // ★ 2026-11-21 第二次改：上一版用 scaleY(0.80→1) 做入场，有两个问题 ——
            //   ① 纵向缩放会把文字压扁再弹回，看着"软"；
            //   ② 缩放整个子树要重新栅格化，和窗口尺寸补间撞在一起就是卡顿源。
            //   现在只做 alpha + 6dp 位移：两者都在 RenderThread 上合成，
            //   不触发布局、不重绘内容，主线程只发一条动画指令。
            stack.alpha = 0f
            stack.translationY = -6 * density
            stack.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f))
                .start()
        }
    }

    private fun android.util.DisplayMetrics.displayHeight(): Int =
        (heightPixels * 0.66f).toInt()

    // ------------------------------------------------------------------
    //  卡片：普通通知
    // ------------------------------------------------------------------
    private fun buildNotiCard(
        ctx: Context, n: Noti, s: IslandCfg.Style,
        itemPx: Int, level: Int, total: Int, expandedMode: Boolean
    ): View {
        val dm = ctx.resources.displayMetrics
        val density = dm.density
        val pad = (10 * density).toInt()
        // ★ 2026-11-29：封面不再跟着卡片高度线性放大。
        //   展开态卡片从 92 → 164dp 后，0.46 的系数把封面撑到 75dp，
        //   一张图占了卡片一半，歌名反倒被挤。改成封顶 52dp（约 0.32 比例）。
        val iconPx = (itemPx * 0.32f).toInt().coerceIn(28, (52 * density).toInt())
        val interactive = expandedMode || level == 0

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, (6 * density).toInt(), pad, (6 * density).toInt())
            background = roundedBg(itemPx, density)
            isClickable = true
            isLongClickable = true
        }

        // 通知自带颜色 → 左侧色条
        if (n.color != 0) {
            card.addView(View(ctx).apply { setBackgroundColor(n.color) },
                LinearLayout.LayoutParams((3 * density).toInt(), itemPx - (12 * density).toInt()))
        }

        card.addView(
            ImageView(ctx).apply {
                setImageDrawable(n.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            LinearLayout.LayoutParams(iconPx, iconPx).apply {
                setMargins((4 * density).toInt(), 0, (9 * density).toInt(), 0)
            }
        )

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(
            TextView(ctx).apply {
                text = n.title
                setTextColor(Color.WHITE)
                textSize = s.textSp.toFloat()
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        // 顶层卡直接告诉你「还有一堆」，点一下就能展开全部
        val badge = when {
            !expandedMode && level == 0 && total > 1 -> "共 $total 条 ▾"
            else -> SimpleDateFormat("HH:mm", Locale.US).format(Date(n.time))
        }
        top.addView(
            TextView(ctx).apply {
                text = badge
                setTextColor(Color.argb(170, 235, 235, 235))
                textSize = (s.textSp - 4).coerceAtLeast(8).toFloat()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        col.addView(top, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        col.addView(
            TextView(ctx).apply {
                text = n.text
                setTextColor(Color.argb(210, 232, 232, 232))
                textSize = (s.textSp - 3).coerceAtLeast(9).toFloat()
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // ★ 2026-11-29 新增：**非媒体通知的进度条**（下载类）。
        //   VIA 浏览器的下载通知带 EXTRA_PROGRESS / EXTRA_PROGRESS_MAX，
        //   以前只在卡片上显示一行"正在下载 45%"，看不见进度本身。
        //   这里复用 MediaBar（同一套蓝青渐变 + 三颗小球），把 pct 喂进去、
        //   playing=false 就不会自驱动画，静止停在当前进度。
        try {
            val maxP = n.progressMax
            val curP = n.progressCur
            if (!n.media && maxP > 0 && curP in 0..maxP) {
                val bar = MediaBar(ctx).apply {
                    tag = "bar:${n.key}"
                    setProgress(curP.toFloat() / maxP.toFloat(), false, 0L, 0L)
                }
                col.addView(bar, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (7 * density).toInt().coerceAtLeast(4)
                ).apply { setMargins(0, (4 * density).toInt(), 0, 0) })
            }
        } catch (_: Throwable) {
        }

        if (interactive && n.actions.isNotEmpty()) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            n.actions.forEach { ac ->
                // ★ 2026-11-21 反馈「挂断控件太小、太丑」。
                //   旧版是 9sp 字 + 上下 2dp 内边距，实际高度不到 18dp，
                //   在 184dp 的表盘上几乎点不中；颜色又是统一的淡蓝，
                //   「挂断」这种危险操作和「接听」长得一样，容易误触。
                //   现在：字 13sp、上下 7dp（高度约 30dp）、最小高 30dp；
                //   挂断/拒接类单独用红底白字，其他保持半透明白底蓝字。
                val label = ac.label?.toString()?.ifEmpty { "操作" } ?: "操作"
                val lower = label.lowercase()
                val isEnd = label.contains("挂断") || label.contains("拒接") ||
                        label.contains("结束") || lower.contains("end") ||
                        lower.contains("hang") || lower.contains("decline")
                val bgColor = if (isEnd) 0xE6FF3B30.toInt() else 0x66FFFFFF.toInt()
                val fgColor = if (isEnd) 0xFFFFFFFF.toInt() else 0xFF9EC5FF.toInt()

                val b = TextView(ctx).apply {
                    text = label
                    setTextColor(fgColor)
                    textSize = (s.textSp - 1).coerceAtLeast(11).toFloat()
                    background = roundedBg((15 * density).toInt(), density, bgColor)
                    setPadding((13 * density).toInt(), (7 * density).toInt(),
                        (13 * density).toInt(), (7 * density).toInt())
                    minHeight = (30 * density).toInt()
                    gravity = Gravity.CENTER
                    isClickable = true
                    setOnClickListener { try { ac.intent?.send() } catch (_: Throwable) {} }
                }
                row.addView(b, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, (4 * density).toInt(), (8 * density).toInt(), 0) })
            }
            col.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        card.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bindCardClicks(card, n, expandedMode)
        return card
    }

    // ------------------------------------------------------------------
    //  卡片：媒体（封面 / 歌名 / 进度 / 播放控制）
    // ------------------------------------------------------------------
    private fun buildMediaCard(
        ctx: Context, n: Noti, m: Media?, s: IslandCfg.Style,
        itemPx: Int, level: Int, total: Int, expandedMode: Boolean
    ): View {
        val density = ctx.resources.displayMetrics.density
        val pad = (9 * density).toInt()
        // ★ 2026-11-29：展开态封面不再占满卡片高度。
        //   164dp 的卡片里封面会是 150dp 见方 —— 一张图吃掉半个岛。
        //   收起态保持原样（胶囊高度就是图的高度），展开态封顶 56dp。
        val cover = if (expandedMode) {
            minOf(itemPx - (14 * density).toInt(), (56 * density).toInt()).coerceAtLeast(30)
        } else {
            (itemPx - (14 * density).toInt()).coerceAtLeast(30)
        }
        val interactive = expandedMode || level == 0

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, (5 * density).toInt(), pad, (5 * density).toInt())
            background = roundedBg(itemPx, density)
            isClickable = true
            isLongClickable = true
        }

        card.addView(
            ImageView(ctx).apply {
                if (m?.art != null) setImageBitmap(m.art) else setImageDrawable(n.icon)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = roundedBg(cover, density, 0x22FFFFFF.toInt())
                clipToOutline = true
            },
            LinearLayout.LayoutParams(cover, cover).apply {
                setMargins(0, 0, (10 * density).toInt(), 0)
            }
        )

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val titleRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        titleRow.addView(
            TextView(ctx).apply {
                text = m?.title ?: n.title
                setTextColor(Color.WHITE)
                textSize = s.textSp.toFloat()
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (!expandedMode && level == 0 && total > 1) {
            titleRow.addView(
                TextView(ctx).apply {
                    text = "共 $total 条 ▾"
                    setTextColor(Color.argb(170, 235, 235, 235))
                    textSize = (s.textSp - 4).coerceAtLeast(8).toFloat()
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        col.addView(titleRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        col.addView(
            TextView(ctx).apply {
                text = m?.artist ?: n.appLabel
                setTextColor(Color.argb(205, 230, 230, 230))
                textSize = (s.textSp - 3).coerceAtLeast(9).toFloat()
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // 进度条：weight 按比例分配，避免依赖未测量的宽度
        if (s.progress && m != null && m.durMs > 0) {
            val pct = ((m.posMs * 100f) / m.durMs).coerceIn(0f, 100f)
            // ★ 2026-11-28 重做进度条：
            //   ① 从 3dp 加粗到 6dp（原来细得像一条分隔线，看不出是进度）；
            //   ② 用自绘 View 在推进端画 3 颗小球，随进度往前"推"，播放时持续滚动 ——
            //      这一套同时适用于播放进度 / 下载进度（见 MediaBar 的注释）；
            //   ③ tag 仍是 `bar:<key>`，syncMediaProgress 靠它就地刷新，不重建卡片。
            val bar = MediaBar(ctx).apply {
                tag = "bar:${n.key}"
                // 高度由下面 addView 的 LayoutParams 决定（View.height 是只读的 getter）
                setProgress(pct / 100f, m.playing, m.posMs, m.durMs)
            }
            col.addView(bar, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (9 * density).toInt().coerceAtLeast(6)
            ).apply { setMargins(0, (5 * density).toInt(), 0, (1 * density).toInt()) })

            col.addView(
                TextView(ctx).apply {
                    tag = "time:${n.key}"
                    text = "${ms(m.posMs)} / ${ms(m.durMs)}"
                    setTextColor(Color.argb(160, 220, 220, 220))
                    textSize = (s.textSp - 5).coerceAtLeast(8).toFloat()
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        // ★ 2026-11-28 需求：**控件只在展开态显示**。
        //   收起态的胶囊本来就只有 92dp 高，塞三个按钮会挤掉歌名；
        //   而且收起态的主操作是"点一下打开应用"，按钮反而容易误触。
        if (!expandedMode) {
            card.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            bindCardClicks(card, n, expandedMode)
            return card
        }

        // 上一首 / 播放·暂停 / 下一首
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // ★ 2026-11-29：按钮从 0.26 缩到 0.20，右边距 12 → 8dp。
        //   164dp 的卡片里三个按钮原来排到右边缘外，第三个（下一首）会被裁掉。
        val btnPx = (itemPx * 0.20f).toInt().coerceIn(22, (34 * density).toInt())
        val playing = m?.playing == true
        val specs = arrayOf(
            android.R.drawable.ic_media_previous,
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            android.R.drawable.ic_media_next
        )
        specs.forEachIndexed { which, res ->
            val b = ImageButton(ctx).apply {
                setImageResource(res)
                background = null
                scaleType = ImageView.ScaleType.FIT_CENTER
                isClickable = interactive
                isEnabled = interactive
                alpha = if (interactive) 1f else 0.6f
                if (interactive) {
                    setOnClickListener { control(n, which) }
                }
            }
            row.addView(b, LinearLayout.LayoutParams(btnPx, btnPx).apply {
                setMargins(0, (2 * density).toInt(), (8 * density).toInt(), 0)
            })
        }
        col.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        card.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bindCardClicks(card, n, expandedMode)
        return card
    }

    /** 堆叠态：点任意卡片 = 展开全部；展开态：点 = 打开对应通知。 */
    private fun bindCardClicks(card: View, n: Noti, expandedMode: Boolean) {
        card.setOnClickListener {
            lastActiveAt = SystemClock.uptimeMillis()
            log("card click (expandedMode=$expandedMode, key=${n.key})")
            // ★ 2026-11-29 按新的交互定义改回：**点击 = 展开**。
            //   岛的第一职责是"看一眼、再决定"，不是"一点就跳走"——
            //   跳转放到长按（明确的意图），打开应用仍由长按 / 展开后的卡片负责。
            if (expandedMode) {
                openNotification(n)
            } else {
                expanded = true
                topKey = n.key
                queueRefresh()
                log("stack expanded by tap")
            }
        }
        card.setOnLongClickListener {
            lastActiveAt = SystemClock.uptimeMillis()
            log("card long press (expandedMode=$expandedMode, key=${n.key})")
            if (expandedMode) {
                hideCard(n.key)
            } else {
                // 收起态长按 = 直接打开该通知对应的应用
                openNotification(n)
            }
            true
        }
    }

    /**
     * 侧滑（左或右）：只把这张卡片从灵动通知移除。
     * 绝不调用 NotificationManager.cancel / deleteIntent.send —— 通知栏里的通知原封不动。
     *
     * 堆叠态的卡片和展开态的列表行共用这一套：
     *   · 只认「水平位移够大、且明显大于纵向位移」的手势，纵向拖动仍然归 ScrollView 滚动；
     *   · DOWN / 未判定的 MOVE / 未提交的 UP 一律返回 false，点击与长按完全不受影响
     *     （这也是坑：# 提前 setPressed(false) 会把点击吃掉，见下面 UP 分支的注释）。
     *
     * @param v      挂手势的视图（必须是自己会处理 DOWN 的那个，否则事件根本到不了这里）
     * @param moving 真正跟着手指平移、跟着淡出的视图。展开态里手势挂在卡片上，
     *               但要让「卡片 + ×」整行一起走，所以两者分开传。
     */
    private fun bindSideSwipe(v: View, key: String, moving: View = v) {
        val density = v.resources.displayMetrics.density
        val slop = SIDE_SLOP_DP * density
        var x0 = 0f
        var y0 = 0f
        var baseAlpha = 1f
        var baseScaleX = 1f
        var baseScaleY = 1f
        var active = false
        var swiping = false

        v.setOnTouchListener { _, ev ->
            try {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        // 排查「点不动」用：能到这一行说明事件已经进了卡片
                        if (IslandWindow.touchDebugOn()) {
                            log("card touch DOWN $key @${ev.x.toInt()},${ev.y.toInt()}")
                        }
                        // ★ 必须用 rawX / rawY（屏幕坐标），不能用 ev.x / ev.y：
                        //   ev.x 是这个视图的局部坐标，视图一旦被 translationX 平移，
                        //   后续事件的 ev.x 会跟着反向补偿 —— dx 越算越小、卡片「黏住」不动，
                        //   松手时 dx 也回不到阈值，侧滑永远提交不了（2026-11-14 踩到）。
                        x0 = ev.rawX
                        y0 = ev.rawY
                        baseAlpha = moving.alpha
                        // 按下反馈：卡片整体缩到 97%。没有这层反馈时使用者会觉得「点不动」
                        baseScaleX = moving.scaleX
                        baseScaleY = moving.scaleY
                        pressScale(moving, baseScaleX, baseScaleY, down = true)
                        active = true
                        swiping = false
                        false
                    }
                    MotionEvent.ACTION_MOVE -> if (!active) false else {
                        val dx = ev.rawX - x0
                        val adx = Math.abs(dx)
                        val ady = Math.abs(ev.rawY - y0)
                        // 横向为主才认：|dx| 过阈值且明显大于 |dy|，否则一律交回给滚动 / 点击
                        if (!swiping && adx > slop && adx > ady * 1.4f) {
                            swiping = true
                            try {
                                // 手势归我们了，别让外面的 ScrollView 抢走纵向解释权
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            } catch (_: Throwable) {
                            }
                        }
                        if (swiping) {
                            moving.translationX = dx
                            val w = moving.width.coerceAtLeast(1)
                            moving.alpha = (baseAlpha - adx / (w * 1.6f)).coerceAtLeast(0.35f)
                            true
                        } else false
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val was = swiping
                        active = false
                        swiping = false
                        // 松开就回到原始大小（先恢复，再决定是点击还是吃掉抬起）
                        pressScale(moving, baseScaleX, baseScaleY, down = false)
                        if (!was) {
                            // ★ 绝对不能在这里 setPressed(false)（踩过的坑，现象是「点了没反应」）：
                            //   OnTouchListener 比 View.onTouchEvent 先执行，而
                            //   View.onTouchEvent(ACTION_UP) 里点击的分支是
                            //     if ((mPrivateFlags & PFLAG_PRESSED) != 0 || prepressed) { ... performClick() }
                            //   提前清掉按下态 → 这个 if 不成立 → 一次点击都发不出来。
                            //   不打算吃掉抬起时直接返回 false，让 View 自己收尾。
                            false
                        } else {
                            // 真正在滑动：这条手势归我们，清掉按下态避免松手时误触发点击
                            moving.isPressed = false
                            val w = moving.width.coerceAtLeast(1)
                            val dx = ev.rawX - x0
                            val commit = ev.actionMasked == MotionEvent.ACTION_UP &&
                                    Math.abs(dx) > w * SIDE_COMMIT_RATIO
                            val reduced = StylePref.reducedMotionSystem()
                            val ip = PathInterpolator(
                                MotionSpec.EASE_OUT_X1, MotionSpec.EASE_OUT_Y1,
                                MotionSpec.EASE_OUT_X2, MotionSpec.EASE_OUT_Y2
                            )
                            if (commit) {
                                // 顺着手指的方向甩出去，动画结束才从数据源移除；通知栏始终不动
                                val dir = if (dx > 0f) 1f else -1f
                                moving.animate()
                                    .translationX(dir * w.toFloat())
                                    .alpha(0f)
                                    .setDuration(if (reduced) MotionSpec.REDUCED_MS else MotionSpec.STANDARD_MS)
                                    .setInterpolator(ip)
                                    .withEndAction { hideCard(key) }
                                    .start()
                            } else {
                                // 没滑够 / 取消：从当前呈现值弹回，不瞬间归零
                                moving.animate()
                                    .translationX(0f).alpha(baseAlpha)
                                    .setDuration(MotionSpec.HINT_MS)
                                    .setInterpolator(ip)
                                    .start()
                            }
                            true        // 吃掉这次抬起，避免侧滑后又误触发点击
                        }
                    }
                    else -> false
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    /**
     * 按下 / 松开的缩放反馈。
     *
     * 只动 scale，不动 alpha —— alpha 在侧滑过程中另有用途（跟手淡出），
     * 两边都改会互相打架。基准值从按下那一刻的 scale 取，所以叠层里
     * 下层卡片本来就缩放过的比例不会被这层反馈破坏。
     */
    private fun pressScale(v: View, baseX: Float, baseY: Float, down: Boolean) {
        try {
            val reduced = StylePref.reducedMotionSystem()
            val target = if (down) MotionSpec.PRESS_SCALE else 1f
            v.animate()
                .scaleX(baseX * target)
                .scaleY(baseY * target)
                .setDuration(if (down) MotionSpec.PRESS_MS else MotionSpec.HINT_MS)
                .setInterpolator(
                    if (reduced) null else PathInterpolator(
                        MotionSpec.EASE_OUT_X1, MotionSpec.EASE_OUT_Y1,
                        MotionSpec.EASE_OUT_X2, MotionSpec.EASE_OUT_Y2
                    )
                )
                .start()
        } catch (_: Throwable) {
        }
    }

    private fun hideCard(key: String) {
        hidden.add(key)
        if (topKey == key) topKey = null
        queueRefresh()
        log("card swiped away, notification kept: $key")
    }

    /**
     * 展开态容器：纵向拖动全部交给 ScrollView（向下滑选择），
     * 横向手势由每一行的 bindSideSwipe 处理 —— 两者方向正交，不会互相抢，
     * 所以这里不需要任何拦截逻辑，只负责把滚动位置报出去（重建后要恢复）。
     */
    private class IslandScrollView(ctx: Context) : ScrollView(ctx) {
        var onScroll: ((Int) -> Unit)? = null

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            try {
                super.onScrollChanged(l, t, oldl, oldt)
            } catch (_: Throwable) {
            }
            try {
                onScroll?.invoke(t)
            } catch (_: Throwable) {
            }
        }
    }

    // ------------------------------------------------------------------
    //  小工具
    // ------------------------------------------------------------------
    /**
     * 监听「通知栏被拉下 / 收起」（2026-11-29 新增）。
     *
     * ★ 为什么不 hook StatusBar 的展开方法：类名与方法是 ROM 混淆的，
     *   换一版系统就失效。这里走 **AIDL 事务码**：
     *   系统把「展开通知栏」下发给 SystemUI 时，最终会走
     *   `com.android.internal.statusbar.IStatusBar$Stub.onTransact(code, ...)`，
     *   而 TRANSACTION_* 这些常量定义在 framework 的接口里 —— 名字不会被混淆，
     *   SystemUI 只混淆自己的实现类。所以拿事务码做判断是最稳的一条路。
     */
    private fun installShadeWatcher() {
        try {
            val cls = Class.forName("com.android.internal.statusbar.IStatusBar\$Stub")
            fun code(name: String): Int? = try {
                cls.getField(name).getInt(null)
            } catch (_: Throwable) {
                null
            }
            val open1 = code("TRANSACTION_animateExpandNotificationsPanel")
            val open2 = code("TRANSACTION_animateExpandSettingsPanel")
            val close1 = code("TRANSACTION_animateCollapsePanels")
            if (open1 == null && close1 == null) {
                log("shade watcher: no transaction codes found")
                return
            }
            Hook.hookAllMethods(cls, "onTransact", object : MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val c = param.args.getOrNull(0) as? Int ?: return
                    when (c) {
                        open1, open2 -> if (!shadeOpen) {
                            shadeOpen = true
                            log("shade opened → hide island")
                            queueRefresh()
                        }
                        close1 -> if (shadeOpen) {
                            shadeOpen = false
                            log("shade closed → island may show")
                            queueRefresh()
                        }
                    }
                }
            })
        } catch (t: Throwable) {
            log("shade watcher failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * 打开一条通知对应的应用。
     *
     * ★ 2026-11-28 需求「点灵动岛打开对应通知的应用，就是安卓上那一套」。
     *   顺序照 Android 自己的做法：
     *     ① 通知带的 contentIntent（PendingIntent）—— 点通知栏时走的就是它，
     *        能直接落到"那条通知指向的页面"（聊天会话 / 播放页 / 下载详情）；
     *     ② 没带的话，退回该应用的启动页（getLaunchIntentForPackage）；
     *     ③ 都失败就什么都不做（绝不抛异常到 SystemUI）。
     *   打开后把岛收起来，不要挡住使用者正在看的界面。
     */
    private fun openNotification(n: Noti) {
        val a = app
        try {
            val pi = n.intent
            if (pi != null) {
                pi.send()
            } else if (a != null) {
                val li = a.packageManager?.getLaunchIntentForPackage(n.pkg)
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    a.startActivity(li)
                } else {
                    log("openNotification: 没有可用的入口 ${n.pkg}")
                }
            }
        } catch (t: Throwable) {
            log("openNotification failed: ${t.javaClass.simpleName}: ${t.message}")
        }
        // 打开后收起，避免盖住应用界面
        try {
            expanded = false
            topKey = null
            releaseAll()
        } catch (_: Throwable) {
        }
    }

    /**
     * 有自定义背景时，卡片要半透明，否则背景图被卡片整块盖住等于没设。
     * 这两个值在每次 render 开头按配置刷新（见 [bgCardAlpha]）。
     */
    @Volatile private var bgOn = false
    @Volatile private var bgMode = 1

    private fun cardColorNow(): Int = when {
        !bgOn -> viewTokens(StylePref.system()).cardBg
        // 纯背景模式给得更透（要让图完整露出来）；带蒙版的模式留一点黑保证字能读
        // 注意：0x4D000000 / 0xB3000000 超过 Int 范围，必须 toInt()
        bgMode == 2 -> 0x4D000000.toInt()
        else -> 0xB3000000.toInt()
    }

    /**
     * MediaBar —— 灵动通知里的进度条（2026-11-28 重做）。
     *
     * ══════════════════════════════════════════════════════════════════
     *  为什么要自己画
     * ══════════════════════════════════════════════════════════════════
     *  ① 上一版是"两个 View 按 weight 分配宽度"，只能做一条 3dp 的细线 ——
     *     在 92dp 高的媒体卡里几乎看不见。
     *  ② 使用者要"几颗小球跟着推动"：这需要沿推进端画几个带相位差的圆，
     *     用 View 拼是拼不出来的，必须上 Canvas。
     *
     *  ★ 这一套是**通用进度条**，不只为播放：
     *    调用方只要给 `progress`（0..1）+ `playing`，就能用于
     *    播放进度、下载进度、充电动画等任何"正在进行"的进度场景。
     *  ★ 小球只在播放中才动（`playing=true` 时 onDraw 里 postInvalidateOnAnimation），
     *    暂停时立刻静止 —— 静止状态零重绘，省电。
     */
    private class MediaBar(ctx: Context) : View(ctx) {

        private var progress = 0f
        private var playing = false
        private var posMs = 0L
        private var durMs = 0L

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x3DFFFFFF
            style = Paint.Style.FILL
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val rect = RectF()

        /**
         * ★ 2026-11-28：播放中**自驱重绘**。
         *
         *   原来只有在 setProgress 收到新值时才 invalidate，而心跳是 1 秒一次 ——
         *   小球的相位和进度都只在这 1 秒里跳一下，观感就是"卡住不动"。
         *   现在播放状态挂一个逐帧回调：位置按 uptime 推算（不依赖下一次回调），
         *   每一帧都重绘。暂停/停止时立刻摘掉回调，静止时零开销。
         */
        private val frameTick = object : Runnable {
            override fun run() {
                if (!playing) return
                invalidate()
                postInvalidateOnAnimation()
            }
        }

        private fun startFrames() {
            removeCallbacks(frameTick)
            postInvalidateOnAnimation()
            post(frameTick)
        }

        private fun stopFrames() {
            removeCallbacks(frameTick)
        }

        override fun onDetachedFromWindow() {
            stopFrames()
            super.onDetachedFromWindow()
        }

        fun setProgress(p: Float, play: Boolean, pos: Long, dur: Long) {
            val np = p.coerceIn(0f, 1f)
            // 只在真的变了才 invalidate：心跳每秒一次，静止时一次都不重绘
            if (np == progress && play == playing && pos == posMs && dur == durMs) return
            val wasPlaying = playing
            progress = np
            playing = play
            posMs = pos
            durMs = dur
            if (play && !wasPlaying) startFrames() else if (!play && wasPlaying) stopFrames()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val r = h / 2f

            // 轨道
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, trackPaint)

            // 已播放部分：蓝色 → 青色渐变（比纯色更有"流动"感）
            val fw = (w * progress).coerceAtLeast(if (progress > 0f) h else 0f)
            if (fw > 0f) {
                fillPaint.shader = LinearGradient(
                    0f, 0f, w.coerceAtLeast(1f), 0f,
                    intArrayOf(0xFF4C8DF6.toInt(), 0xFF5FD4FF.toInt()),
                    null, Shader.TileMode.CLAMP
                )
                rect.set(0f, 0f, fw, h)
                canvas.drawRoundRect(rect, r, r, fillPaint)
            }

            // 三颗小球：贴着推进端往前"推"，播放时按时间相位前后摆动
            val phase = if (playing) {
                ((SystemClock.uptimeMillis() % 900L) / 900f)
            } else 0f
            val dotR = h * 0.72f
            for (i in 0 until 3) {
                // 小球依次落后，越往后越小越淡 —— 像被推着走的一串气泡
                val back = i * (h * 1.55f)
                val wobble = if (playing) (kotlin.math.sin((phase + i * 0.28f) * 2 * Math.PI).toFloat() * h * 0.22f) else 0f
                val cx = (fw - back + wobble).coerceIn(dotR, w - dotR)
                dotPaint.color = when (i) {
                    0 -> 0xFFFFFFFF.toInt()
                    1 -> 0xB3C9E8FF.toInt()
                    else -> 0x66C9E8FF.toInt()
                }
                canvas.drawCircle(cx, h / 2f, dotR * (1f - i * 0.18f), dotPaint)
            }

            // 播放中才继续要下一帧；暂停时到此为止
            if (playing) postInvalidateOnAnimation()
        }
    }

    private fun roundedBg(
        itemPx: Int, density: Float,
        color: Int = cardColorNow()
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        val tk = viewTokens(StylePref.system())
        cornerRadius = (tk.cardRadiusDp * density).coerceAtMost(itemPx / 2f)
    }

    private fun ms(v: Long): String {
        val sec = (v / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(Locale.US, sec / 60L, sec % 60L)
    }

    /**
     * 收自己的窗口。系统那张 Dialog 我们不碰：它本来就被 show() 拦掉了，
     * 也从没被我们创建过，所以不需要"还原"。
     */
    private fun releaseAll() {
        holding = false
        expanded = false
        wasExpanded = false
        expandedSig = ""
        expandedScroll = 0
        // 窗口 hide() 之后 curW/curH 归零，下次开窗只按「单张卡」的高度；
        // 清掉签名强制重画一遍，否则会被「内容没变」的短路跳过，窗口高度就少了。
        stackSig = ""
        topKey = null
        IslandWindow.hide()
    }

    private fun log(s: String) {
        try {
            Hook.log("MIMUPro/Island: $s")
        } catch (_: Throwable) {
        }
    }
}
