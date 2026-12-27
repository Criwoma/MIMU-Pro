package com.mimu.ui.pro.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import com.mimu.ui.pro.hook.xp.MethodHook.MethodHookParam
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SettingsSearchHook —— 给系统设置主页加一个「搜索入口」（2026-11-28 新增，2026-12-27 重做）。
 *
 * ── 怎么做的 ──
 *   1. Hook `Activity.onCreate`，只在 `com.android.settings` 进程且是设置主页时生效；
 *   2. 往 DecorView 底部叠一条青音玻璃搜索胶囊（只作为入口，不再就地打字/弹结果）；
 *   3. 点击胶囊拉起 MIMU Pro 的独立页面 [com.mimu.ui.pro.ui.SettingsSearchActivity]，
 *      整页搜索 + 整页结果列表，点结果直达系统设置对应子页；
 *   4. 给根 View 加 bottom padding = 搜索条高度 + 12dp 安全区，最后一项不会被压住。
 */
object SettingsSearchHook {

    private const val TAG = "MIMUPro/SetSearch"
    private const val SETTINGS_PKG = "com.android.settings"
    private const val HOST_PKG = "com.mimu.ui.pro"
    private const val SEARCH_ACTIVITY = "com.mimu.ui.pro.ui.SettingsSearchActivity"

    /** 搜索入口高度（dp），安全区就按这个值算。 */
    private const val BAR_HEIGHT_DP = 52f

    private val installed = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())

    /** 每个 Activity 只挂一次入口。 */
    private val touched = java.util.Collections.newSetFromMap(
        java.util.WeakHashMap<View, Boolean>()
    )

    fun installAll() {
        if (!installed.compareAndSet(false, true)) return
        try {
            Hook.hookAllMethods(
                Activity::class.java,
                "onCreate",
                object : MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val act = param.thisObject as? Activity ?: return
                        if (act.packageName != SETTINGS_PKG) return
                        // 只在「设置」主页注入；子页不挂。
                        if (!isSettingsHome(act)) return
                        main.postDelayed({ runCatching { attach(act) } }, 220)
                    }
                }
            )
            Log.i(TAG, "SettingsSearchHook 已安装")
        } catch (t: Throwable) {
            Log.w(TAG, "install fail: ${t.message}")
        }
    }

    /** 是不是「设置」的主页（Dashboard）。判定规则见 2026-11-29 注释。 */
    private fun isSettingsHome(act: Activity): Boolean {
        val cn = try { act.componentName?.className ?: act.javaClass.name } catch (_: Throwable) {
            act.javaClass.name
        }
        val pkg = try { act.packageName } catch (_: Throwable) { "" }
        if (pkg != SETTINGS_PKG) return false
        if (cn.contains("SubSettings")) return false
        try {
            val i = act.intent
            if (i != null) {
                if (!i.getStringExtra(":settings:show_fragment").isNullOrEmpty()) return false
                if (i.dataString.orEmpty().contains("android.settings.")) return false
            }
        } catch (_: Throwable) {}
        return try {
            val probe = Intent(android.provider.Settings.ACTION_SETTINGS)
            probe.addCategory(Intent.CATEGORY_DEFAULT)
            probe.setPackage(pkg)
            val home = act.packageManager.resolveActivity(probe, 0)?.activityInfo?.name
            !home.isNullOrEmpty() && cn == home
        } catch (_: Throwable) {
            false
        }
    }

    private fun dp(ctx: Context, v: Float): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    private fun attach(act: Activity) {
        val root = act.window?.decorView as? ViewGroup ?: return
        if (!touched.add(root)) return

        // 总开关（MIMU Pro → 设置 → 系统设置搜索）：走全局 SystemProperties 属性，跨进程可读。
        val enabled = runCatching {
            val cl = Class.forName("android.os.SystemProperties")
            val get = cl.getMethod("get", String::class.java)
            (get.invoke(null, "persist.mimupro.settings_search") as? String) != "0"
        }.getOrDefault(true)
        if (!enabled) return

        val ctx = act
        val dens = ctx.resources.displayMetrics.density
        val barH = (BAR_HEIGHT_DP * dens + 0.5f).toInt()
        val gap = (10 * dens).toInt()
        applySafeArea(root, barH + gap)

        fun openSearchPage() {
            try {
                val i = Intent().apply {
                    setClassName(HOST_PKG, SEARCH_ACTIVITY)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(i)
            } catch (t: Throwable) {
                Log.w(TAG, "打开搜索页失败: ${t.message}")
            }
        }

        // 搜索入口胶囊：只有图标 + 提示文案 + 右箭头，点一下进入独立搜索页。
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = QyinGlassDrawable(dens, 23f, 0xE6161C26.toInt())
            elevation = 8 * dens
            clipToOutline = false
            setPadding((13 * dens).toInt(), 0, (12 * dens).toInt(), 0)
            isClickable = true
            isFocusable = false
            contentDescription = "搜索设置"
            setOnClickListener { openSearchPage() }
        }
        val icon = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_search)
            setColorFilter(0xD9FFFFFF.toInt())
        }
        pill.addView(icon, LinearLayout.LayoutParams((17 * dens).toInt(), (17 * dens).toInt()))
        pill.addView(TextView(ctx).apply {
            text = "搜索设置项"
            textSize = 14.5f
            setTextColor(0x8CFFFFFF.toInt())
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            setPadding((9 * dens).toInt(), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -1, 1f))
        pill.addView(TextView(ctx).apply {
            text = "›"
            textSize = 20f
            setTextColor(0x8CFFFFFF.toInt())
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams((20 * dens).toInt(), -1))

        root.addView(pill, FrameLayout.LayoutParams(-1, barH, Gravity.BOTTOM).apply {
            leftMargin = (12 * dens).toInt()
            rightMargin = (12 * dens).toInt()
            bottomMargin = (10 * dens).toInt()
        })

        Log.i(TAG, "已挂载搜索入口：${act.javaClass.simpleName}")
    }

    /** 安全区：给 DecorView 最外层内容容器加底部 padding，避免列表最后一项被搜索条压住。 */
    private fun applySafeArea(root: ViewGroup, extraBottom: Int) {
        try {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                if (child is ViewGroup && child.id != android.R.id.content) {
                    child.setPadding(
                        child.paddingLeft,
                        child.paddingTop,
                        child.paddingRight,
                        child.paddingBottom + extraBottom
                    )
                    return
                }
            }
            val content = root.findViewById<ViewGroup>(android.R.id.content)
            content?.setPadding(
                content.paddingLeft,
                content.paddingTop,
                content.paddingRight,
                content.paddingBottom + extraBottom
            )
        } catch (t: Throwable) {
            Log.w(TAG, "safeArea fail: ${t.message}")
        }
    }
}