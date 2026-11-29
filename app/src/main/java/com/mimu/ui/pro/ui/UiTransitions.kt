package com.mimu.ui.pro.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import com.mimu.ui.pro.core.MotionSpec

/**
 * UiTransitions —— 全 App 唯一的「空间语言」，两套界面共用。
 *
 * 连贯性的四条规则（全部在这里一次性定死，页面自己不许另写一套）：
 *   1. 同一路径进出：从右进的子页一定向右退出；返回时左右镜像，形成可逆过渡。
 *   2. 同一节奏：所有转场共用 UiMotion.out(280ms) 的强 ease-out，绝不 ease-in。
 *   3. 同一幅度：横向位移固定为容器宽的 16%，缩放固定 0.98，不凭空 scale(0)。
 *   4. 同一降级：reduced-motion 一律变成 180ms 纯交叉淡入，无位移、无弹性。
 *
 * 层级区分（避免"所有东西都在滑"）：
 *   · 子页前进/返回  → 横向位移 + 淡入淡出（空间一致性）
 *   · 底部 tab 切换  → 只淡入 + 轻微缩放（同一层级，不制造左右方向感）
 *   · 整套风格换树  → 居中的材质式淡入 + 缩放（模态级别，不参与导航方向）
 */
object UiTransitions {

    private fun floatSpec(reduced: Boolean, ms: Int): FiniteAnimationSpec<Float> =
        if (reduced) UiMotion.reduced() else UiMotion.out(ms)

    private fun offsetSpec(reduced: Boolean, ms: Int): FiniteAnimationSpec<IntOffset> =
        if (reduced) UiMotion.reduced() else UiMotion.out(ms)

    /**
     * 子页转场：forward=true 右进左出；false 左进右出（严格镜像）。
     *
     * 非对称进出：进入 280ms（使用者在读新页面），退出 200ms（系统响应要快）。
     * 父页退出时顺带 scale 0.98 + 淡出 —— 形成纵深，而不是两页对滑的平铺感。
     */
    fun page(forward: Boolean, reduced: Boolean): ContentTransform {
        if (reduced) {
            val rs = floatSpec(true, 0)
            return fadeIn(rs) togetherWith fadeOut(rs)
        }
        val enterMs = MotionSpec.SHEET_MS.toInt()
        val exitMs = MotionSpec.STANDARD_MS.toInt()
        val dir = if (forward) 1 else -1
        val enter = fadeIn(floatSpec(false, enterMs)) +
                slideInHorizontally(offsetSpec(false, enterMs)) { w ->
                    (w * MotionSpec.PAGE_SLIDE_FRACTION * dir).toInt()
                }
        val exit = fadeOut(floatSpec(false, exitMs)) +
                slideOutHorizontally(offsetSpec(false, exitMs)) { w ->
                    (-w * MotionSpec.PAGE_SLIDE_FRACTION * dir).toInt()
                } +
                scaleOut(
                    targetScale = MotionSpec.EXIT_SCALE,
                    animationSpec = floatSpec(false, exitMs)
                )
        return enter togetherWith exit
    }

    /**
     * 底部 tab：同层级切换，只做克制的淡入 + 缩放。
     * 用弹簧而不是固定时长 —— 快速连点 tab 时能从当前值接管，不会排队播完。
     */
    fun tab(reduced: Boolean): ContentTransform {
        if (reduced) {
            val rs = floatSpec(true, 0)
            return fadeIn(rs) togetherWith fadeOut(rs)
        }
        val springSpec = UiMotion.still<Float>()
        return (fadeIn(springSpec) + scaleIn(
            initialScale = MotionSpec.EXIT_SCALE, animationSpec = springSpec
        )) togetherWith (fadeOut(springSpec) + scaleOut(
            targetScale = MotionSpec.EXIT_SCALE, animationSpec = springSpec
        ))
    }

    /** 手表适配版 ↔ MIMUX 换风格：居中、材质式，不参与导航方向。 */
    fun style(reduced: Boolean): ContentTransform {
        if (reduced) {
            val rs = floatSpec(true, 0)
            return fadeIn(rs) togetherWith fadeOut(rs)
        }
        // 非对称：新外观进入 280ms（要看清整体变化），旧外观退出 200ms（系统响应要快）
        val enterSpec = floatSpec(false, MotionSpec.SHEET_MS.toInt())
        val exitSpec = floatSpec(false, MotionSpec.STANDARD_MS.toInt())
        return (fadeIn(enterSpec) + scaleIn(
            initialScale = MotionSpec.EXIT_SCALE, animationSpec = enterSpec
        )) togetherWith (fadeOut(exitSpec) + scaleOut(
            targetScale = MotionSpec.EXIT_SCALE, animationSpec = exitSpec
        ))
    }
}
