package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.center.ThemeCenter

/**
 * GuideScreen —— 应用使用向导。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要有这一页
 * ══════════════════════════════════════════════════════════════════════
 *  功能已经有二十多个，首页一屏塞满卡片。第一次打开的人根本分不清
 *  「性能选择」和「快充加速」哪个该先动，也不知道侧边栏要先给权限。
 *  向导只讲四件事，每页一段话，最多两点：
 *
 *    ① 三套界面怎么切
 *    ② 哪两件事必须先给权限（无障碍 / root）
 *    ③ 日常最常用的三个入口
 *    ④ 市场与投稿（上传后会先审核）
 *
 *  ★ 颜色用 [ThemeCenter] 当前主题而不是某一套界面的组件：
 *    向导属于全局页，三套界面都要能打开，跟着主题色走最不容易串味。
 *  ★ 不做输入、不做跳转按钮的堆叠：这块屏只有 368×448，
 *    一页两个动作（上一步 / 下一步）已经是上限。
 */
private data class GuideStep(val title: String, val lines: List<String>)

private val GUIDE_STEPS = listOf(
    GuideStep(
        "认识三套界面",
        listOf(
            "「外观 → 界面风格」里可以在三套界面之间随时切换，功能完全一致，只是排版不同。",
            "不确定用哪套时先用「手表适配版」：它按这块圆屏重排过，手指最容易点中。"
        )
    ),
    GuideStep(
        "先给两项权限",
        listOf(
            "无障碍：用于「无障碍守护」，系统关掉它时会被拦回来，保活也靠它。",
            "root：锁频、快充、侧边栏、重启系统界面这些要用到；没有 root 时相关页面会直接说明，不会假装成功。"
        )
    ),
    GuideStep(
        "日常最快的三个入口",
        listOf(
            "侧边栏：右缘把手往左一推就是应用列表，不用回桌面。",
            "性能选择：三档频率上限，切完立刻生效；节能最省电，高性能最跟手。",
            "护眼与快充：晚上看表调护眼，充电时开快充。"
        )
    ),
    GuideStep(
        "市场与投稿",
        listOf(
            "市场里的应用点一下就会下载并安装；网页类条目交给浏览器打开。",
            "自己做的主题可以提交到市场：上传后会先进行审核，通过后才会出现在清单里。"
        )
    )
)

@Composable
fun GuideScreen(a: Context, onDone: () -> Unit) {
    val theme = remember { ThemeCenter.current(a) }
    var step by remember { mutableStateOf(0) }
    // 翻页方向：1 = 往后翻（新内容从右进），-1 = 往前进（从左边回来）。
    // 方向感来自"内容往哪边滑"，不是按钮往哪边点 —— 这一条决定动画像不像物理世界。
    var forward by remember { mutableStateOf(true) }
    val last = step == GUIDE_STEPS.lastIndex

    fun next() {
        if (last) {
            onDone()
        } else {
            forward = true
            step++
        }
    }

    fun prev() {
        if (step > 0) {
            forward = false
            step--
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            // 顶部只放步骤点。标题由外层导航栏统一显示（这三套界面都这么做），
            // 这里再写一次"使用向导"就会在屏幕上出现两行一样的字。
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GUIDE_STEPS.indices.forEach { i ->
                        // 当前那一颗拉长成小胶囊：比单纯变色更容易在余光里读到"走到第几步"
                        val on = i == step
                        val w by animateDpAsState(
                            targetValue = if (on) 14.dp else 6.dp,
                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            label = "dotW$i"
                        )
                        val c by animateColorAsState(
                            targetValue = if (on) theme.primary else theme.onSurface.copy(alpha = 0.18f),
                            animationSpec = tween(durationMillis = 220),
                            label = "dotC$i"
                        )
                        Box(
                            Modifier
                                .size(w, 6.dp)
                                .clip(CircleShape)
                                .background(c)
                        )
                    }
                }
            }

            // ★ 翻页用 AnimatedContent：新页从侧边滑入 + 淡入，旧页往反方向走一小段淡出。
            //   之前是直接换内容 —— 一块文字瞬间变成另一块，看着像"闪了一下"。
            //   滑距只给 36dp：整屏横移在这块小屏上太夸张，短距离位移才像"翻卡片"。
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val dir = if (forward) 1 else -1
                    (
                        slideInHorizontally(
                            animationSpec = tween(260, easing = FastOutSlowInEasing),
                            initialOffsetX = { it / 6 * dir }
                        ) + fadeIn(tween(220))
                        ).togetherWith(
                        slideOutHorizontally(
                            animationSpec = tween(200, easing = FastOutSlowInEasing),
                            targetOffsetX = { -it / 8 * dir }
                        ) + fadeOut(tween(160))
                    )
                },
                modifier = Modifier.weight(1f),
                label = "guideStep"
            ) { s ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(Modifier.height(12.dp))
                    BasicText(
                        text = GUIDE_STEPS[s].title,
                        style = TextStyle(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = theme.onSurface
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                    GUIDE_STEPS[s].lines.forEach { line ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(theme.surface)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            BasicText(
                                text = line,
                                style = TextStyle(
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    color = theme.onSurface.copy(alpha = 0.82f)
                                )
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }

            // 底部动作：上一页（第 1 页不显示，用跳过代替）、跳过、下一步/完成
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (step > 0) {
                    Capsule(
                        text = "上一步",
                        background = theme.surface,
                        textColor = theme.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier.weight(0.8f),
                        onClick = { prev() }
                    )
                }
                if (!last) {
                    Capsule(
                        text = "跳过",
                        background = theme.surface,
                        textColor = theme.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier.weight(0.7f),
                        onClick = onDone
                    )
                }
                Capsule(
                    text = if (last) "开始使用" else "下一步",
                    background = theme.primary,
                    textColor = Color.White,
                    modifier = Modifier.weight(1f),
                    onClick = { next() }
                )
            }
        }
    }
}

/**
 * 胶囊按钮：34dp 高、半径等于半高，和另外两套界面的按压手感一致。
 *
 * ★ 按压反馈用缩放而不是涟漪：这块屏幕小、按压面积也小，
 *   涟漪刚散开就已经抬手了，看起来像"没反应"；缩小 4% 立刻就有"按下去"的实感。
 *   140ms 是短于系统默认 200ms 的：手表上的动作都在一瞥之内完成。
 */
@Composable
private fun Capsule(
    text: String,
    background: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "capsuleScale"
    )
    Box(
        modifier
            .height(34.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(17.dp))
            .background(background)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = textColor
            ),
            maxLines = 1
        )
    }
}
