package com.mimu.ui.pro.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.mimu.ui.pro.core.MotionSpec

/**
 * UiMotion —— 两套界面共用的动效凭证（只依赖 Compose animation，不依赖任何 UI 组件库）。
 *
 * 放在中性 ui 包：手表适配版与 MIMUX 共用同一套曲线与时长。
 *
 * 门禁：所有 UI 动效 < 300ms；进场/退场 ease-out；绝不 ease-in；
 * 只动 transform / opacity；减少动态效果 = 短交叉淡入（更轻柔，不是清零）。
 */
object UiMotion {

    /** 强 ease-out：cubic-bezier(0.23, 1, 0.32, 1) */
    val EaseOut = CubicBezierEasing(
        MotionSpec.EASE_OUT_X1, MotionSpec.EASE_OUT_Y1,
        MotionSpec.EASE_OUT_X2, MotionSpec.EASE_OUT_Y2
    )

    /** 屏上变形 / 可逆过渡：cubic-bezier(0.77, 0, 0.175, 1) */
    val EaseInOut = CubicBezierEasing(
        MotionSpec.EASE_INOUT_X1, MotionSpec.EASE_INOUT_Y1,
        MotionSpec.EASE_INOUT_X2, MotionSpec.EASE_INOUT_Y2
    )

    fun <T> out(ms: Int = MotionSpec.STANDARD_MS.toInt()): TweenSpec<T> =
        tween(durationMillis = ms, easing = EaseOut)

    fun <T> reduced(): TweenSpec<T> =
        tween(durationMillis = MotionSpec.REDUCED_MS.toInt(), easing = LinearEasing)

    /**
     * 全局唯一按压反馈（2026-12-20 统一）：120ms 强 ease-out，缩到 0.97。
     * 所有按钮/行/返回键/底栏胶囊都用它，不再各写 140ms/160ms/spring。
     */
    fun <T> press(): TweenSpec<T> =
        tween(durationMillis = MotionSpec.PRESS_MS.toInt(), easing = EaseOut)

    /** 通用淡入淡出 / 状态过渡（200ms 强 ease-out）。 */
    fun <T> fade(): TweenSpec<T> =
        tween(durationMillis = MotionSpec.FADE_MS.toInt(), easing = EaseOut)

    /**
     * 兼容旧调用名：现在不再是 spring，统一回到全局的标准时长 ease-out，
     * 避免「有的地方弹、有的地方滑、有的地方淡」。
     */
    fun <T> still(): TweenSpec<T> = out()

    /** 只有手势带动量时才用微弹（甩卡片 / 抽屉释放）。 */
    fun <T> gesture(): SpringSpec<T> =
        spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
}
