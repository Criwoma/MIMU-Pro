package com.mimu.ui.pro.ui.design

import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import com.mimu.ui.pro.hook.glass.AppGlass
import com.mimu.ui.pro.hook.glass.AppGlassHost

/**
 * RealGlass —— 应用内「真实液态玻璃」Compose 接入层。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  开关 / 保底链路
 * ══════════════════════════════════════════════════════════════════════
 *  · 外观 → 液态玻璃外观（偏好 [AppGlass.KEY_LIQUID]）：使用者主动打开才出真玻璃；
 *  · 继续尊重 SystemUiGuard 第三级保底（master_off=1 全停）与第一级保底
 *    （persist.mimupro.glass_on=0 全停）；
 *  · 关闭时本组件只渲染原内容，不插任何 GL 层、不占额外 GPU 开销。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  用法（保持原有 UI 结构与布局不变，只换玻璃外观）
 * ══════════════════════════════════════════════════════════════════════
 *  ```
 *  RealGlassSurface(modifier = Modifier.fillMaxWidth(), cornerDp = 18f) {
 *      // 原有内容，布局 / 间距 / 字重一律不动
 *  }
 *  ```
 *  玻璃层铺在内容**下方**：文字 / 图标仍由 Compose 绘制在最上层，
 *  底层是 GLSL 模糊 + 折射 + 菲涅尔银边 + 高光的真实液态玻璃质感。
 */
@Composable
fun RealGlassSurface(
    modifier: Modifier = Modifier,
    cornerDp: Float = 18f,
    content: @Composable () -> Unit
) {
    val ctx = LocalContext.current
    // 读取 GlassState.version：任何开关位置切换 2.0 后，所有已挂载的玻璃面立即重组生效。
    val glassVer = com.mimu.ui.pro.ui.GlassState.version
    val active = remember(glassVer) { AppGlass.active(ctx) }
    Box(modifier) {
        if (active) {
            AppGlassLayer(cornerDp)
        }
        content()
    }
}

/**
 * 单块玻璃宿主：FrameLayout 内挂一层 [AppGlassHost] 的 GlassView。
 *
 * FrameLayout 由 remember 持有，跨重组不重建；DisposableEffect 在离开组合时
 * 释放宿主（EGL / Bitmap / 捕获线程）。AndroidView 只负责把已有 FrameLayout
 * 接进 Compose 布局，不在 factory 里起线程。
 */
@Composable
private fun AppGlassLayer(cornerDp: Float) {
    val ctx = LocalContext.current
    val density = ctx.resources.displayMetrics.density
    val frame = remember { FrameLayout(ctx) }
    DisposableEffect(frame) {
        val host = AppGlassHost(frame, cornerDp * density)
        onDispose { host.release() }
    }
    AndroidView(factory = { frame })
}
