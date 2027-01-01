package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mimu.ui.pro.center.ThemeCenter
import com.mimu.ui.pro.core.UpdateQuickCheck

/** 关于页点击版本号后的轻量更新检查提示框（三套风格共用）。 */
@Composable
fun UpdateQuickCheckHost(ctx: Context) {
    val st = UpdateQuickCheck.state.value
    if (st is UpdateQuickCheck.State.Idle) return
    val themeId = ThemeCenter.currentId(ctx)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(ctx) }
    val checking = st is UpdateQuickCheck.State.Checking
    val shape = RoundedCornerShape(20.dp)

    Dialog(
        onDismissRequest = { if (!checking) UpdateQuickCheck.dismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !checking,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.46f))
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(theme.surface.copy(alpha = 1f))
                    .border(1.dp, theme.primary.copy(alpha = 0.22f), shape)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BasicText(
                    text = when (st) {
                        is UpdateQuickCheck.State.Checking -> "应用更新"
                        is UpdateQuickCheck.State.Latest -> "应用更新"
                        is UpdateQuickCheck.State.Error -> "检查失败"
                        else -> "应用更新"
                    },
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = theme.primary
                    )
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = when (st) {
                        is UpdateQuickCheck.State.Checking -> "正在检查更新中…"
                        is UpdateQuickCheck.State.Latest -> st.message
                        is UpdateQuickCheck.State.Error -> "检查失败：${st.message}"
                        else -> ""
                    },
                    style = TextStyle(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.onSurface
                    )
                )
                if (checking) {
                    Spacer(Modifier.height(5.dp))
                    BasicText(
                        text = "正在获取云端版本信息",
                        style = TextStyle(
                            fontSize = 10.5.sp,
                            color = theme.onSurface.copy(alpha = 0.55f)
                        )
                    )
                } else {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(theme.primary, theme.primary.copy(alpha = 0.84f))
                                )
                            )
                            .clickable { UpdateQuickCheck.dismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = "确定",
                            style = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        )
                    }
                }
            }
        }
    }
}
