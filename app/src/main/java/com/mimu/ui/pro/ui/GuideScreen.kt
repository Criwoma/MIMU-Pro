package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
    val last = step == GUIDE_STEPS.lastIndex

    fun next() {
        if (last) onDone() else step++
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
            // 顶部：标题 + 步骤点。步骤点比"1/4"更好读，也不占一行文字
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = "使用向导",
                    style = TextStyle(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Medium,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    GUIDE_STEPS.indices.forEach { i ->
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (i == step) theme.primary
                                    else theme.onSurface.copy(alpha = 0.18f)
                                )
                        )
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                Spacer(Modifier.height(12.dp))
                BasicText(
                    text = GUIDE_STEPS[step].title,
                    style = TextStyle(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.onSurface
                    )
                )
                Spacer(Modifier.height(10.dp))
                GUIDE_STEPS[step].lines.forEach { line ->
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

            // 底部两个动作：跳过（次要）与 下一步/完成（主要）
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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

/** 胶囊按钮：34dp 高、半径等于半高，和另外两套界面的按压手感一致。 */
@Composable
private fun Capsule(
    text: String,
    background: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(34.dp)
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
