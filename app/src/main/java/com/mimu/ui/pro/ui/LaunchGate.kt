package com.mimu.ui.pro.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.BuildConfig
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.MotionSpec
import com.mimu.ui.pro.core.PerfEngine
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.viewTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min

/**
 * LaunchGate —— **三套界面共用**的启动加载闸门。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  上一版为什么"不可用"（三个叠加起来的问题）
 * ══════════════════════════════════════════════════════════════════════
 *  ① **写死 1.1 秒**：不管准备得怎么样都硬等，而且 **不看 anim_on 开关** ——
 *     使用者在设置里关了启动动画，进 App 还是要傻等 1.1 秒。
 *  ② **只挂在 MIMUX 一棵树上**：手表版 / AI 自绘版直接没有加载层，
 *     冷启动先是白屏再"啪"地出现内容，三套界面体验不一致。
 *  ③ **动画是无限循环**：三环每 900ms 从 1 硬跳回 0，1.1 秒只看到一小半就消失，
 *     读起来像"卡住被掐掉"（见 WatchLoader.kt 注释）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  现在的规则
 * ══════════════════════════════════════════════════════════════════════
 *  · **真的在等准备**：首屏要用的 sysfs / prefs 先在 IO 上读一遍（预热），
 *    读的这段时间正好放动画；读完就放行，不是硬等。
 *  · **最短 420ms**：低于这个数使用者看不到"一次完整的填充"，会读成闪一下；
 *  · **最长取设置里的 anim_ms（默认 900，范围 300–2000）**：预热卡住也不会一直挡着，
 *    到点无条件放行 —— 加载态永远不能变成"更加起不来"。
 *  · **关掉就真的没有**：anim_on=false 时这层完全不参与组合，一行都不画。
 *  · **reduced-motion**：不做填充动画，只保留 120ms 淡出，避免眩晕。
 *  · 内容树始终在下面**正常组合**（不是等加载完才开始画），
 *    所以圆环一消失，底下已经是热的首页，不会再"加载完还顿一下"。
 */
@Composable
fun LaunchGate(a: MainActivity, content: @Composable () -> Unit) {
    val p = a.prefs()
    val enabled = p.getBoolean("anim_on", true)

    // 关掉的时候不进任何加载逻辑，也不留空转的协程
    if (!enabled) {
        content()
        return
    }

    val reduced = StylePref.reducedMotion(a)
    // 上限：设置里的「停留时长」。同时兼容老版本写过的 1000。
    val cap = p.getInt("anim_ms", MotionSpec.LOADER_CAP_MS.toInt())
        .coerceIn(MotionSpec.LOADER_MIN_MS.toInt(), MotionSpec.LOADER_MAX_MS.toInt())

    val tokens = viewTokens(StylePref.system())
    val bg = Color(tokens.background)
    val fg = Color(tokens.onSurface)

    var done by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val t0 = SystemClock.uptimeMillis()

        // ── 预热：首屏要读的东西先读一遍（都不慢，但别让首页自己去付这笔钱）──
        // ★ 只给 LOADER_WARM_MS（260ms）：预热是"顺带帮一把"，不是"必须等它读完"。
        //   实测低端机首次走 IO 要 750ms，给多了会把整个预算吃光、顶穿 cap。
        // ★ 2026-11-29 启动优化：预热预算从 420ms 收到 260ms。
        //   实测这台机器读一次 CPU 状态就要几百毫秒，给多了会把整个启动预算吃光；
        //   预热本身只是顺手帮一把，不该成为首帧的前置条件。
        withTimeoutOrNull(MotionSpec.LOADER_WARM_MS) {
            withContext(Dispatchers.IO) {
                try {
                    PerfEngine.readMode(a)
                    PerfEngine.currentFreqGhz()
                    PerfEngine.onlineCores()
                } catch (_: Throwable) {
                }
            }
        }

        if (reduced) {
            // 减少动态效果：直接把环画满，只留一次短淡出
            progress.snapTo(1f)
            delay(MotionSpec.REDUCED_MS)
            done = true
            return@LaunchedEffect
        }

        // ── 一次完整填充：时长按**剩余**预算取，绝不越过 cap ──
        val used = SystemClock.uptimeMillis() - t0
        val remaining = (cap - used).coerceAtLeast(0L)
        var ringMs = 0L

        if (remaining < MotionSpec.LOADER_RING_MIN_MS) {
            // 预算已经被预热吃光：不放半截动画，直接给满 —— 只走淡出
            progress.snapTo(1f)
        } else {
            ringMs = min(MotionSpec.LOADER_RING_MS, remaining)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = ringMs.toInt(),
                    easing = CubicBezierEasing(
                        MotionSpec.EASE_OUT_X1, MotionSpec.EASE_OUT_Y1,
                        MotionSpec.EASE_OUT_X2, MotionSpec.EASE_OUT_Y2
                    )
                )
            )
        }

        // ── 最短停留：让"填满"这个动作被看清（但不超过上限）──
        val spent = SystemClock.uptimeMillis() - t0
        val floor = min(MotionSpec.LOADER_MIN_MS, cap.toLong())
        if (spent < floor) delay(floor - spent)

        done = true
        // 真机验证用：一次就能看出闸门到底挡了多久、预热花了多少、有没有踩到上限
        val total = SystemClock.uptimeMillis() - t0
        android.util.Log.i(
            "MIMUPro/Launch",
            "gate done in ${total}ms " +
                    "(cap=${cap}ms, floor=$floor, warm=${used}ms, ring=${ringMs}ms, " +
                    "reduced=$reduced, overCap=${total > cap})"
        )
    }

    Box(Modifier.fillMaxSize()) {
        // 内容先**组合 + 布局**（这样圆环一消失首页就是热的），
        // 但加载期间**跳过绘制** —— 8541E 上同时画「首页 + 三环」会掉帧，
        // 掉帧的加载态比没有加载态更糟。drawWithContent 只跳过 draw，不跳过 measure。
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (done) drawContent()
                }
        ) {
            content()
        }

        AnimatedVisibility(
            visible = !done,
            exit = fadeOut(tween(MotionSpec.FADE_MS.toInt())) +
                    scaleOut(
                        targetScale = MotionSpec.EXIT_SCALE,
                        animationSpec = tween(MotionSpec.FADE_MS.toInt())
                    )
        ) {
            // ★ 2026-11-28 需求「应用第一屏重做」。
            //
            //   上一版是一块纯色底 + 三环 + 14sp 的 "MIMU Pro" + 10sp 版本号，
            //   信息量太少、层次也平：看起来像"加载失败页"，不像这个应用的脸。
            //
            //   现在按"品牌页"重排（仍然只用 Compose 基础组件，不引资源）：
            //     ① 底色从纯色改成**纵向渐变**（同色系深→更深），有体积感；
            //     ② 中间是三环 + 居中的字母块 "M"（渐变底 + 圆角），Logo 和进度合在一起；
            //     ③ 名称 20sp SemiBold，版本号做成浅底小胶囊；
            //     ④ 最下面一行 11sp 的"正在启动"——告诉使用者"在动"，不是卡住。
            //   时长逻辑一行没动（420ms 下限 / anim_ms 上限 / 弱动效直接满环）。
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to bg,
                            1f to bg.copy(alpha = 0.88f)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // ★ 2026-11-29 按需求：**去掉外面几圈圆环**，只显示应用图标。
                    //   环虽然能表达"在加载"，但也把图标淹了；启动只有 1 秒左右，
                    //   一个干净的图标反而更像"应用正在打开"。
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .size(64.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(19.dp))
                                .background(
                                    androidx.compose.ui.graphics.Brush.linearGradient(
                                        listOf(Color(0xFF4C8DF6), Color(0xFF2C5FD0))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            BasicText(
                                text = "M",
                                style = TextStyle(
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    BasicText(
                        text = "MIMU Pro",
                        style = TextStyle(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = fg
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                            .background(fg.copy(alpha = 0.10f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        BasicText(
                            text = BuildConfig.VERSION_NAME,
                            style = TextStyle(
                                fontSize = 11.sp,
                                color = fg.copy(alpha = 0.62f)
                            )
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    BasicText(
                        text = "正在启动",
                        style = TextStyle(
                            fontSize = 11.sp,
                            color = fg.copy(alpha = 0.38f),
                            textAlign = TextAlign.Center
                        )
                    )
                }
            }
        }
    }
}
