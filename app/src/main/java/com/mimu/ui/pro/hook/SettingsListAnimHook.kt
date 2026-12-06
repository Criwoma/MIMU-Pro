package com.mimu.ui.pro.hook

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.LayoutAnimationController
import android.view.animation.TranslateAnimation
import com.mimu.ui.pro.hook.xp.Hook
import com.mimu.ui.pro.hook.xp.MethodHook
import java.util.WeakHashMap

/**
 * SettingsListAnimHook —— 给系统设置（设置2）的列表接上本应用那套入场动画。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么用 LayoutAnimationController，而不是自己写滚动驱动
 * ══════════════════════════════════════════════════════════════════════
 *  设置页的列表是 support-v7 的 RecyclerView（真机抓到的控件树确认），
 *  它的布局、回收、复用逻辑一行都不能碰 —— 碰了就是滑动错位、焦点乱跳。
 *  [LayoutAnimationController] 是平台自带的"布局完成后统一播一段入场"，
 *  只影响**子项第一次被摆上屏**的那一刻，滚动与复用完全不受影响。
 *  这也是唯一能在不接管 RecyclerView 的前提下加动画的干净做法。
 *
 * ★ 为什么在 onResume 里做、而不是在 RecyclerView 初始化时：
 *   RecyclerView 的实例是异步创建、并且同一个页面会反复重建；
 *   钩住 Activity 生命周期，每次进页面重新挂一次最稳。
 *
 * ★ 每个 View 只挂一次（WeakHashMap 记录）：
 *   设置页里嵌套了几个 RecyclerView（首页、二级页、搜索），
 *   反复 scheduleLayoutAnimation 会让同一批条目反复重播，看着像卡住。
 */
object SettingsListAnimHook {

    private const val P_ON = "persist.mimupro.settings_list_anim"
    private const val TAG = "MIMUPro/SettingsList"
    private const val TARGET = "com.android.settings"

    /** 已经挂过动画的控件，避免重复排播。 */
    private val done = WeakHashMap<View, Boolean>()

    fun installAll() {
        if (!enabled()) return
        try {
            val cls = Hook.findClass("android.app.Activity", null)
            Hook.hookAllMethods(cls, "onResume", object : MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        if (!act.packageName.startsWith(TARGET)) return
                        if (!enabled()) return
                        val root = act.window?.decorView as? ViewGroup ?: return
                        applyToList(root)
                    } catch (_: Throwable) {
                    }
                }
            })
            Hook.log("$TAG installed")
        } catch (t: Throwable) {
            Hook.log("$TAG install failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /** 深度有限地扫一遍视图树：列表就是列表，不需要找它的祖先。 */
    private fun applyToList(vg: ViewGroup, depth: Int = 0) {
        if (depth > 12) return
        // ★ 不直接引用 RecyclerView 类：模块里没有 support-v7 的编译依赖，
        //   按类名判断即可（ViewGroup 的 setLayoutAnimation 对所有容器都成立）。
        if (vg.javaClass.name.endsWith("RecyclerView")) {
            applyTo(vg)
            return
        }
        for (i in 0 until vg.childCount) {
            (vg.getChildAt(i) as? ViewGroup)?.let { applyToList(it, depth + 1) }
        }
    }

    private fun applyTo(vg: ViewGroup) {
        if (done.containsKey(vg)) return
        try {
            // 入场：淡入 + 从下方 16dp 抬上来，和本应用列表的入场同一套参数
            val set = AnimationSet(false).apply {
                addAnimation(TranslateAnimation(0f, 0f, 16f, 0f).apply {
                    duration = 260
                    interpolator = DecelerateInterpolator(1.6f)
                })
                addAnimation(AlphaAnimation(0f, 1f).apply { duration = 200 })
            }
            val controller = LayoutAnimationController(set, 0.12f).apply {
                // 12% 的间隔：第一个立刻起、后面的依次跟上半拍，滚到底不会等太久
                order = LayoutAnimationController.ORDER_NORMAL
            }
            vg.layoutAnimation = controller
            vg.scheduleLayoutAnimation()
            done[vg] = true
        } catch (t: Throwable) {
            Hook.log("$TAG apply failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun enabled(): Boolean = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        ((m.invoke(null, P_ON, "1") as? String) ?: "1") == "1"
    } catch (_: Throwable) {
        true
    }
}
