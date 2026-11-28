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

    /** 临界阻尼，不过冲；从当前值起步，可被手势中断。 */
    fun <T> still(): SpringSpec<T> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

    /** 只有手势带动量时才用微弹（甩卡片 / 抽屉释放）。 */
    fun <T> gesture(): SpringSpec<T> =
        spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
}
