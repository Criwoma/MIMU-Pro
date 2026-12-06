package com.mimu.ui.pro.ui

import androidx.compose.animation.core.spring
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
/**
 * 旧页后退的比例（iOS 用 0.3 左右；退太多会显得两个页面都跑了很远）。
 *
 * ★ 必须是**顶层**常量：Kotlin 不允许 standalone object 里再嵌 companion object，
 *   而这串数字只有转场自己有语义，没必要塞进 MotionSpec（那是给全 App 的）。
 */
private const val EXIT_RETREAT = 0.30f

/** 新页滑入的位移比例（2026-12-05：整屏改 55%，小屏上整屏滑过视觉距离太长）。 */
private const val ENTER_TRAVEL = 0.55f

/** 纵向推入的位移比例：纵向位移在视觉上更"重"，同样的百分比会比横向显眼。 */
private const val VERT_TRAVEL = 0.14f

/** 纵向退出时旧页后退的比例。 */
private const val VERT_RETREAT = 0.06f

object UiTransitions {

    private fun floatSpec(reduced: Boolean, ms: Int): FiniteAnimationSpec<Float> =
        if (reduced) UiMotion.reduced() else UiMotion.out(ms)

    private fun offsetSpec(reduced: Boolean, ms: Int): FiniteAnimationSpec<IntOffset> =
        if (reduced) UiMotion.reduced() else UiMotion.out(ms)

    /**
     * 子页转场：forward=true 右进左出；false 左进右出（严格镜像）。
     *
     * ★ 2026-12-04 改成 iOS 的「视差推入」（parallax push）。
     * ★ 2026-12-05 二轮修正（反馈「不够流畅」）：
     *
     *   根源在**驱动方式**，不在位移量。原来用 `tween(280ms, EaseOut)`：
     *   tween 是"定速播放"，曲线再漂亮也只是把速度表改了个形状 ——
     *   开头一记猛冲、结尾慢慢爬，在 368 宽的小屏上表现为"文字一路扫过去"，
     *   眼睛读到的是**晃**，不是**推**。
     *
     *   换成弹簧之后：
     *     · 起步快、落位自然减速，符合人对"有质量的东西被推动"的直觉；
     *     · 关键是**可中断**：快速连点返回/进入时能从当前速度接管，
     *       不会像 tween 那样先跳回起点再重播（那一下才是"不顺"的来源）。
     *
     *   位移同步收到 55%：整屏滑过在这么小的表盘上视觉距离太长，
     *   55% 已经足够表达"从右侧进来"，而且和旧页 22% 的后退形成明确速度差。
     */
    fun page(forward: Boolean, reduced: Boolean): ContentTransform {
        if (reduced) {
            val rs = floatSpec(true, 0)
            return fadeIn(rs) togetherWith fadeOut(rs)
        }
        val dir = if (forward) 1 else -1

        val slide = spring<IntOffset>(
            dampingRatio = MotionSpec.SPRING_CARD_DAMPING,   // 0.86，收尾微微一顿
            stiffness = MotionSpec.SPRING_STIFFNESS          // 420
        )
        val fade = spring<Float>(
            dampingRatio = 1f,                                // 淡入淡出不过冲
            stiffness = MotionSpec.SPRING_STIFFNESS
        )

        // ★ 2026-12-05：进场补上 scaleIn(0.98)。
        //   原来退场有 scaleOut(0.98)、进场只有位移，两侧不对称 ——
        //   新页像是被"贴"上去的。补上之后进出是同一句话的正反说。
        val enter = fadeIn(fade) +
                slideInHorizontally(slide) { w -> (w * ENTER_TRAVEL * dir).toInt() } +
                scaleIn(initialScale = MotionSpec.EXIT_SCALE, animationSpec = fade)
        val exit = fadeOut(fade) +
                slideOutHorizontally(slide) { w -> (-w * EXIT_RETREAT * dir).toInt() } +
                scaleOut(targetScale = MotionSpec.EXIT_SCALE, animationSpec = fade)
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
        // ★ 2026-12-05：阻尼 0.80 → 0.92。tab 是一天点几十次的高频动作，
        //   回弹在这个频次下不是"活"，是噪音；只保留极轻的落位感。
        val sp = spring<Float>(
            dampingRatio = 0.92f,
            stiffness = MotionSpec.SPRING_STIFFNESS
        )
        // ★ 2026-12-05：旧页的 1.02 **放大**改成 1.00。
        //   放大退出会让整个容器先"胀"一下再消失 —— 在手表这种满屏内容里，
        //   那一胀就是把所有文字往外推 2%，读起来像抖了一下。
        //   新页的 0.94 保留（"从略小处推上来"是对的），旧页只要淡出就够。
        return (fadeIn(sp) + scaleIn(initialScale = 0.94f, animationSpec = sp)) togetherWith
                (fadeOut(sp) + scaleOut(targetScale = 1.00f, animationSpec = sp))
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
        // 前进：新页从下方推上来、旧页向上退走；返回时严格镜像。
        // 不做镜像的话「返回」和「进入」看起来一样，用户会丢失方向感。
        //
        // ★ 2026-12-05：与 [page] 统一改成弹簧驱动。
        //   之前这里还是 tween，于是同一台设备上"横向转场"是弹簧、
        //   "纵向转场"是定速播放 —— 两种质感混在一起，切换风格时会觉得
        //   哪个都不对。一致性本身就是流畅感的一部分。
        val dir = if (forward) 1 else -1
        val slide = spring<IntOffset>(
            dampingRatio = MotionSpec.SPRING_CARD_DAMPING,
            stiffness = MotionSpec.SPRING_STIFFNESS
        )
        val fade = spring<Float>(
            dampingRatio = 1f,
            stiffness = MotionSpec.SPRING_STIFFNESS
        )
        val enter = fadeIn(fade) +
                slideInVertically(slide) { h -> (h * VERT_TRAVEL * dir).toInt() }
        val exit = fadeOut(fade) +
                slideOutVertically(slide) { h -> (-h * VERT_RETREAT * dir).toInt() }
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

    /**
     * 浮层整屏页（开发者选项这类，挂在三棵界面树外面）的进出场。
     *
     * ★ 为什么要单独有这一条：这类页面不进 AnimatedContent 的导航栈，
     *   原来只写了 fadeIn/fadeOut —— 于是"进开发者选项"是整屏直接亮起来，
     *   而进其它任何一页都是右侧推入，手感立刻断层。
     *   这里用和 [page] 同一套弹簧与方向：从右侧 16% 推入、旧界面淡出并微缩，
     *   只是幅度更小（它是"盖上来的一层"，不是"换了一页"）。
     */
    fun overlayEnter(reduced: Boolean): EnterTransition {
        if (reduced) return fadeIn(floatSpec(true, 0))
        val slide = spring<IntOffset>(
            dampingRatio = MotionSpec.SPRING_CARD_DAMPING,
            stiffness = MotionSpec.SPRING_STIFFNESS
        )
        val fade = spring<Float>(dampingRatio = 1f, stiffness = MotionSpec.SPRING_STIFFNESS)
        return fadeIn(fade) + slideInHorizontally(slide) { w -> (w * 0.16f).toInt() }
    }

    /** 与 [overlayEnter] 严格镜像：向右退出，同时轻微缩小。 */
    fun overlayExit(reduced: Boolean): ExitTransition {
        if (reduced) return fadeOut(floatSpec(true, 0))
        val slide = spring<IntOffset>(
            dampingRatio = MotionSpec.SPRING_CARD_DAMPING,
            stiffness = MotionSpec.SPRING_STIFFNESS
        )
        val fade = spring<Float>(dampingRatio = 1f, stiffness = MotionSpec.SPRING_STIFFNESS)
        return fadeOut(fade) +
                slideOutHorizontally(slide) { w -> (-w * 0.10f).toInt() } +
                scaleOut(targetScale = MotionSpec.EXIT_SCALE, animationSpec = fade)
    }
}
