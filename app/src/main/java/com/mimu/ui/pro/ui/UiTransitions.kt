package com.mimu.ui.pro.ui

import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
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

    /**
     * AI 自绘版的 tab 切换（2026-12-04 差异化）。
     *
     * ★ 为什么单独给一条，而不是继续用 [tab]：
     *   三套界面现在共用同一套空间语言，但**同一种性格**并不等于"都一样"。
     *   AI 版整体是 Apple 语言（大标题、材质卡片、分段控件），它切 tab 时
     *   应该带一点点"活"——新页从 0.94 推上来、旧页放大到 1.02 退出，
     *   形成一次轻微的推拉；MIMUX 则保持克制（只淡入 + 0.98），因为它信息密度高，
     *   动效一多就吵。
     *
     *   弹性只出现在「点 tab」这个低频路径上，不进滚动/悬停那种高频路径，
     *   所以加 bounce 不会累积成累赘。
     */
    fun tabBouncy(reduced: Boolean): ContentTransform {
        if (reduced) {
            val rs = floatSpec(true, 0)
            return fadeIn(rs) togetherWith fadeOut(rs)
        }
        // damping 0.80：落位时有一点点回弹，但不会晃两下
        val sp = androidx.compose.animation.core.spring<Float>(
            dampingRatio = MotionSpec.SPRING_DAMPING_DRAWER,
            stiffness = MotionSpec.SPRING_STIFFNESS
        )
        return (fadeIn(sp) + scaleIn(initialScale = 0.94f, animationSpec = sp)) togetherWith
                (fadeOut(sp) + scaleOut(targetScale = 1.02f, animationSpec = sp))
    }

    /**
     * 手表适配版专用：子页从下往上推入（2026-12-04 差异化）。
     *
     * ★ 为什么手表版不该用左右滑：
     *   watchOS 的页面栈是**垂直堆叠**的 —— 子页从下方推上来，返回时落回去。
     *   左右滑是手机的隐喻（两页并排铺在桌面上），在 368px 的圆表面上
     *   横向位移既走不远、又和"滚动"这个主导手势撞车。纵向推入更符合直觉，
     *   也更省横向空间。
     *
     * 位移只给 14%，比 page 的 16% 略小 —— 纵向位移在视觉上更"重"，
     * 同样的百分比会比横向显眼。
     */
    fun pageVertical(forward: Boolean, reduced: Boolean): ContentTransform {
        if (reduced) {
            val rs = floatSpec(true, 0)
            return fadeIn(rs) togetherWith fadeOut(rs)
        }
        val enterMs = MotionSpec.SHEET_MS.toInt()
        val exitMs = MotionSpec.STANDARD_MS.toInt()
        // 前进：新页从下方推上来、旧页向上退走；返回时严格镜像。
        // 不做镜像的话「返回」和「进入」看起来一样，用户会丢失方向感。
        val dir = if (forward) 1 else -1
        val enter = fadeIn(floatSpec(false, enterMs)) +
                slideInVertically(offsetSpec(false, enterMs)) { h -> (h * 0.14f * dir).toInt() }
        val exit = fadeOut(floatSpec(false, exitMs)) +
                slideOutVertically(offsetSpec(false, exitMs)) { h -> (-h * 0.06f * dir).toInt() }
        return enter togetherWith exit
    }

    /** 手表适配版 ↔ MIMUX 换风格：居中、材质式，不参与导航方向。 */
    fun style(reduced: Boolean): ContentTransform {        if (reduced) {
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
