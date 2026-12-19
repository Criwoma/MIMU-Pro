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
 *       USB 调试 / 开发者选项 / Vector 状态等系统常驻提示 → 直接忽略。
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

    private const val F_DATA = "asn"        // StatusBar -> NotificationData
    private const val F_ENTRIES = "eji"     // NotificationData -> ArrayMap<key, Entry>
    private const val F_SBN = "ejq"         // Entry -> StatusBarNotification

    private const val TICK_MS = 1000L

    private const val FLAG_FG_SERVICE = 0x40       // Notification.FLAG_FOREGROUND_SERVICE
    private const val KEY_TEMPLATE = "android.template"
    private const val ACTION_RESET = "com.mimu.ui.pro.ISLAND_RESET"
    private const val SIDE_SLOP_DP = 14f         // 判定为「侧滑」的水平位移（左、右都算）
    private const val SIDE_COMMIT_RATIO = 0.32f  // 松手时水平位移超过卡片宽度的这个比例才真的移除

    // ★ 2026-12-19 灵动岛重写：相机状态由 PrivacyBagHook（system_server）广播过来。
    //   岛自己拿不到 AppOps 的调用栈，只能靠系统服务把「谁开了相机」告诉 SystemUI。
    private const val ACTION_PRIVACY = "com.mimu.ui.pro.PRIVACY_OP"
    private const val OP_CAMERA = 26

    @Volatile private var app: Application? = null
    @Volatile private var statusBar: Any? = null
    @Volatile private var handler: Handler? = null
    @Volatile private var islandCls: Class<*>? = null
    @Volatile private var booted = false
    @Volatile private var holding = false
    /** 上一轮提交的模型是否带相机：无通知且相机关闭时用它决定是否收起岛。 */
    @Volatile private var lastCamShown = false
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

    // ★ 2026-12-19：正在使用相机的包名集合（可能不止一个应用同时占用）。
    //   超过 120 秒没有任何广播就自动清空，避免进程被杀 / 广播丢失导致黄点常亮。
    private val cameraPkgs = java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile private var cameraPkg: String? = null
    @Volatile private var cameraAt = 0L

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
        // ★ 2026-12-19：本机 SystemUI 还带一个常驻子进程 com.android.systemui:ImageWallpaper。
        //   框架按包名（com.android.systemui）注入，会把灵动岛也装进这个壁纸进程，
        //   结果同一个岛有两个进程各建一个 overlay 窗口：退出相机后主进程的窗口收掉了，
        //   壁纸进程那份幽灵窗口还留在屏幕上（就是「没开相机黄点还在」的另一半根因）。
        //   只在主进程装；子进程直接跳过。只在进程名明确带 ':' 时跳过，进程名还没设好的
        //   早期阶段不误杀。
        try {
            val cmd = java.io.File("/proc/self/cmdline").readBytes()
                .toString(Charsets.ISO_8859_1).trim { it <= ' ' || it == '\u0000' }
            if (cmd.startsWith("$SYSUI:")) {
                Hook.log("MIMUPro/Island: skip subprocess $cmd")
                return
            }
        } catch (_: Throwable) {
        }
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

        // ★ 2026-12-19：接收 system_server 的隐私广播 —— 相机被调用时亮黄点，
        //   停止时熄灭。只认 op==26（相机），麦克风/定位仍走原来的中心提示卡。
        try {
            a.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    try {
                        if (i == null || i.getIntExtra("op", -1) != OP_CAMERA) return
                        val on = i.getBooleanExtra("on", false)
                        val pkg = i.getStringExtra("pkg") ?: return
                        var changed = false
                        if (on) {
                            if (cameraPkgs.add(pkg)) {
                                cameraPkg = pkg
                                changed = true
                            }
                        } else {
                            if (cameraPkgs.remove(pkg)) {
                                cameraPkg = cameraPkgs.firstOrNull()
                                changed = true
                            }
                        }
                        // ★ 2026-12-19：相机活跃期间 system_server 每 2 秒发一次 on=true 心跳，
                        //   心跳只续命 cameraAt 不再刷日志/重复 refresh。
                        cameraAt = SystemClock.uptimeMillis()
                        if (changed) {
                            log("privacy broadcast: on=$on pkg=$pkg count=${cameraPkgs.size}")
                            queueRefresh()
                        }
                    } catch (_: Throwable) {
                    }
                }
            }, IntentFilter(ACTION_PRIVACY))
        } catch (t: Throwable) {
            log("privacy receiver failed: $t")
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

        // ★ 2026-12-19：新版岛只有一个总开关。旧版「自动隐藏 / 堆叠 / 尺寸 / 背景」
        //   全部暂时隐藏不读；「下拉通知栏时收起」保留，否则会压住通知列表。
        if (shadeOpen || IslandWindow.shadeExpanded(a)) {
            releaseAll()
            return
        }

        // 相机状态兜底：广播可能丢（system_server 被杀 / 进程重启），120 秒无动静就清掉
        val now = SystemClock.uptimeMillis()
        // 心跳每 2 秒一次，6 秒收不到说明 system_server 已经没在推相机状态，自动清掉假黄点
        if (cameraPkgs.isNotEmpty() && now - cameraAt > 6_000L) {
            try {
                cameraPkgs.clear()
            } catch (_: Throwable) {
            }
            cameraPkg = null
        }
        val cam = cameraPkgs.isNotEmpty()

        // null = 读取失败 / 当前确实没有任何通知，保持上一轮通知状态，不误判成「通知栏空了」。
        // ★ 2026-12-19 关键修复：相机刚关闭时通知缓存是空的，collect() 返回 null；
        //   旧逻辑直接 return 永远不会执行 releaseAll()，相机胶囊（黄点）就常驻不消失，
        //   看起来就是「没开相机还显示正在使用」。raw=null 且 cam=false 且上一轮是相机撑着时立刻释放。
        val raw = try {
            collect(a, style)
        } catch (t: Throwable) {
            log("collect: $t")
            null
        }
        if (raw == null && !cam) {
            if (lastCamShown) {
                releaseAll()
                log("camera off + no notifications -> release island")
            }
            return
        }
        val list: List<Noti> = raw ?: emptyList()

        if (list.isEmpty() && !cam) {
            releaseAll()
            return
        }

        // ★ 2026-12-19：两个行为开关（设置页可改，默认：打开普通通知后自动消失 / 侧滑删除关闭）
        val swipeDel = propInt("persist.mimupro.island_swipe_delete", 0) == 1
        val autoDismiss = propInt("persist.mimupro.island_auto_dismiss", 1) == 1
        holding = true
        try {
            val items = ArrayList<IslandUi.Item>(5)
            for (n in list) {
                if (items.size >= 5) break
                try {
                    items.add(uiItem(a, n, style, autoDismiss))
                } catch (t: Throwable) {
                    log("uiItem ${n.pkg}: ${t.message}")
                }
            }
            IslandUi.submit(a, IslandUi.Model(items, cam, if (cam) cameraLabel(a) else null, swipeDel))
            lastCamShown = cam
        } catch (t: Throwable) {
            log("island submit: $t")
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
                // ★ 2026-12-19：系统（pkg=android）的「正在使用位置信息 / USB 调试 / 充电」等通知也不进岛，
                //   否则相机启动时系统位置提示会顶着绿色齿轮图标抢主卡位（实测）。
                if (pkg == "android") continue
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

                // USB 调试 / 开发者选项 / Vector 状态：常驻但没意义，忽略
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

    /**
     * 把一条通知包装成新 UI 的条目（2026-12-19 灵动岛重写）。
     * 媒体卡优先用 MediaSession 的歌名/歌手/封面/进度；普通通知直接取标题和正文。
     */
    private fun uiItem(a: Application, n: Noti, s: IslandCfg.Style, autoDismiss: Boolean): IslandUi.Item {
        val m = if (n.media && s.media) mediaOf(a, n) else null
        val pct = if (n.progressMax > 0) {
            (n.progressCur.toFloat() / n.progressMax).coerceIn(0f, 1f)
        } else null
        val acts = ArrayList<IslandUi.Action>(2)
        if (s.actions) {
            for (ac in n.actions) {
                val label = ac.label.toString().trim()
                if (label.isEmpty()) continue
                acts.add(
                    IslandUi.Action(label, isDestructive(label)) {
                        try {
                            ac.intent?.send()
                        } catch (t: Throwable) {
                            log("action failed: ${t.message}")
                        }
                        hideCard(n.key)
                    }
                )
            }
        }
        return IslandUi.Item(
            key = n.key,
            appLabel = n.appLabel.toString(),
            title = (m?.title ?: n.title).toString(),
            text = (m?.artist ?: n.text).toString(),
            time = n.time,
            icon = n.icon,
            color = n.color,
            media = n.media,
            art = m?.art,
            playing = m?.playing ?: false,
            posMs = m?.posMs ?: 0L,
            durMs = m?.durMs ?: 0L,
            progressPct = pct,
            actions = acts,
            onOpen = {
                openNotification(n)
                // ★ 2026-12-19：普通通知点开后自动解除岛上的状态（媒体 / 常驻 / 进度类保留）
                //   开关关闭时保留在岛上，只把展开卡片收回成胶囊，不盖住刚打开的应用。
                if (autoDismiss && !n.media && !n.persistent && n.progressMax <= 0) {
                    hideCard(n.key)
                } else {
                    IslandUi.collapse()
                }
            },
            onMediaControl = { which -> control(n, which) },
            onDismiss = { hideCard(n.key) }
        )
    }

    /** 红色危险按钮的判定：挂断 / 拒接 / 结束之类会中断对方的操作。 */
    private fun isDestructive(label: String): Boolean {
        val l = label.lowercase()
        return l.contains("挂断") || l.contains("拒接") || l.contains("结束") ||
                l.contains("拒绝") || l.contains("end") || l.contains("hang") ||
                l.contains("decline")
    }

    private fun cameraLabel(a: Application): String? {
        val pkg = cameraPkg ?: cameraPkgs.firstOrNull() ?: return null
        return try {
            val pm = a.packageManager
            val name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            "$name 正在使用相机"
        } catch (_: Throwable) {
            pkg
        }
    }

    /** 只把这条通知从岛上移除（通知栏原封不动）。 */
    private fun hideCard(key: String) {
        hidden.add(key)
        if (topKey == key) topKey = null
        queueRefresh()
        log("card swiped away, notification kept: $key")
    }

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
        // ★ 2026-12-19 修 bug：这里原来无条件 releaseAll()，导致「打开普通通知后自动消失」
        //   开关关掉后点开通知岛还是会消失。现在收起/消失只由 onOpen 回调按开关决定。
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
        lastCamShown = false
        IslandUi.hide()
    }

    /** 读系统属性（新 UI 的两个行为开关由设置页写在这里）。 */
    private fun propInt(key: String, def: Int): Int = try {
        val cl = Class.forName("android.os.SystemProperties")
        val get = cl.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, def.toString()) as? String)?.trim()?.toIntOrNull() ?: def
    } catch (_: Throwable) {
        def
    }

    private fun log(s: String) {
        try {
            Hook.log("MIMUPro/Island: $s")
        } catch (_: Throwable) {
        }
    }
}
