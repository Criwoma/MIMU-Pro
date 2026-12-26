package com.mimu.ui.pro.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.unit.IntOffset
import com.mimu.ui.pro.core.MotionSpec

/**
 * UiTransitions —— 全 App 唯一的「空间语言」，三套界面（手表适配 / MIMUX / AI）共用。
 *
 * ★ 2026-12-20 统一（用户反馈「全局动画一片混乱」）：
 *   过去这里同时存在两种 spring（damping 0.86 / 0.92 / 1.0）、两种 tween（280 / 220 / 200ms）、
 *   几种不同缩放（0.94 / 0.96 / 0.98）和不对称时长。现在全部收口成**一套**：
 *     · 时长：统一 MotionSpec.STANDARD_MS（220ms）
 *     · 曲线：统一 UiMotion.out() 强 ease-out，不再用弹簧/回弹
 *     · 缩放：统一 MotionSpec.EXIT_SCALE（0.98）
 *     · 淡入淡出：与位移使用同一个 spec，同时开始、同时结束
 *   只保留方向差异（子页横向、手表纵向、同层 tab 无方向），位移幅度都收小并统一
 *   到同一量级；减少动态效果仍降级为 180ms 线性交叉淡入。
 */
private const val PAGE_TRAVEL = 0.16f
private const val PAGE_RETREAT = 0.08f
private const val VERT_TRAVEL = 0.10f
private const val VERT_RETREAT = 0.05f
private const val OVERLAY_TRAVEL = 0.10f
private const val OVERLAY_RETREAT = 0.06f

object UiTransitions {

    /** 全 App 唯一的转场 spec：reduced=180ms 线性；否则 220ms 强 ease-out。 */
    private fun <T> spec(reduced: Boolean): TweenSpec<T> =
        if (reduced) UiMotion.reduced<T>() else UiMotion.out<T>(MotionSpec.STANDARD_MS.toInt())

    private fun fadeOnly(reduced: Boolean): ContentTransform {
        val s = spec<Float>(reduced)
        return fadeIn(s) togetherWith fadeOut(s)
    }

    /** 子页转场：forward=true 右进左出；false 左进右出（严格镜像）。 */
    fun page(forward: Boolean, reduced: Boolean): ContentTransform {
        if (reduced) return fadeOnly(true)
        val sf = spec<Float>(false)
        val si = spec<IntOffset>(false)
        val dir = if (forward) 1 else -1
        val enter = fadeIn(sf) +
                slideInHorizontally(si) { w -> (w * PAGE_TRAVEL * dir).toInt() } +
                scaleIn(initialScale = MotionSpec.EXIT_SCALE, animationSpec = sf)
        val exit = fadeOut(sf) +
                slideOutHorizontally(si) { w -> (-w * PAGE_RETREAT * dir).toInt() } +
                scaleOut(targetScale = MotionSpec.EXIT_SCALE, animationSpec = sf)
        return enter togetherWith exit
    }

    /** 底部 tab：同层级切换，只做淡入淡出 + 统一的 0.98 缩放，不带方向。 */
    fun tab(reduced: Boolean): ContentTransform {
        if (reduced) return fadeOnly(true)
        val s = spec<Float>(false)
        return (fadeIn(s) + scaleIn(initialScale = MotionSpec.EXIT_SCALE, animationSpec = s)) togetherWith
                (fadeOut(s) + scaleOut(targetScale = MotionSpec.EXIT_SCALE, animationSpec = s))
    }

    /** 旧入口保留给 AI 版 / MIMUX 调用；现在与 [tab] 完全一致，不再单独回弹。 */
    fun tabBouncy(reduced: Boolean): ContentTransform = tab(reduced)

    /** 手表适配版：子页纵向推入/退回，曲线时长与横向完全一致。 */
    fun pageVertical(forward: Boolean, reduced: Boolean): ContentTransform {
        if (reduced) return fadeOnly(true)
        val sf = spec<Float>(false)
        val si = spec<IntOffset>(false)
        val dir = if (forward) 1 else -1
        val enter = fadeIn(sf) +
                slideInVertically(si) { h -> (h * VERT_TRAVEL * dir).toInt() }
        val exit = fadeOut(sf) +
                slideOutVertically(si) { h -> (-h * VERT_RETREAT * dir).toInt() }
        return enter togetherWith exit
    }

    /** 手表适配版 ↔ MIMUX 换风格：与 tab 同一套居中淡入 + 缩放。 */
    fun style(reduced: Boolean): ContentTransform = tab(reduced)

    /** 浮层整屏页（开发者选项这类）：与子页同一方向，幅度更小。 */
    fun overlayEnter(reduced: Boolean): EnterTransition {
        if (reduced) return fadeIn(spec<Float>(true))
        val sf = spec<Float>(false)
        val si = spec<IntOffset>(false)
        return fadeIn(sf) + slideInHorizontally(si) { w -> (w * OVERLAY_TRAVEL).toInt() }
    }

    /** 与 [overlayEnter] 严格镜像：向右退出并轻微缩小。 */
    fun overlayExit(reduced: Boolean): ExitTransition {
        if (reduced) return fadeOut(spec<Float>(true))
        val sf = spec<Float>(false)
        val si = spec<IntOffset>(false)
        return fadeOut(sf) +
                slideOutHorizontally(si) { w -> (-w * OVERLAY_RETREAT).toInt() } +
                scaleOut(targetScale = MotionSpec.EXIT_SCALE, animationSpec = sf)
    }
}