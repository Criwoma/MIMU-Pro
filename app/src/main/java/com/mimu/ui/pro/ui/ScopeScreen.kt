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
import androidx.compose.foundation.rememberScrollState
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
import com.mimu.ui.pro.core.ScopeRequest

/**
 * ScopeScreen —— 作用域说明与一键前往。
 *
 * ★ 为什么要有这一页：模块用到的进程不止"系统设置"一个（还要进包安装器、
 *   计步应用），但作用域是框架管的，应用没法替使用者勾。与其让人去翻管理器，
 *   不如把"要哪些、为什么"摊开写清楚，再给一个直接跳过去的按钮。
 */
@Composable
fun ScopeScreen(a: Context) {
    val theme = remember { ThemeCenter.current(a) }
    var failed by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(12.dp))
            BasicText(
                text = "模块要生效，需要下面这些进程在作用域里。推荐清单已经写进模块声明，" +
                    "重新启用模块时框架会预先勾选；如果还没勾上，点下面的按钮直接去框架里改。",
                style = TextStyle(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = theme.onSurface.copy(alpha = 0.8f)
                )
            )
            Spacer(Modifier.height(12.dp))

            ScopeRequest.RECOMMENDED.forEach { (pkg, why) ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(theme.surface)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column {
                        BasicText(
                            text = pkg,
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = theme.onSurface
                            )
                        )
                        BasicText(
                            text = why,
                            style = TextStyle(
                                fontSize = 11.5.sp,
                                color = theme.onSurface.copy(alpha = 0.6f)
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(theme.primary)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        failed = !ScopeRequest.openManager(a)
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = "打开框架管理器",
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                )
            }

            if (failed) {
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = "没找到框架管理器：请在桌面上打开它，进入 MIMU Pro 的模块详情，" +
                        "把以上进程逐个勾上，然后重启设备。",
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        color = theme.onSurface.copy(alpha = 0.6f)
                    )
                )
            }

            Spacer(Modifier.height(72.dp))
        }
    }
}
