package com.mimu.ui.pro.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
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

/**
 * PermSheetScreen —— 权限窗的说明与开启入口。
 *
 * ★ 为什么需要这一页：
 *   权限窗现在由本应用自己的无障碍服务接管。无障碍服务只能由使用者在
 *   系统设置里手动勾选（这是系统给的安全边界，应用替不了），
 *   所以这里把"现在开没开"说清楚，再给一个直接跳过去的按钮。
 *
 * ★ 接管方式与老版本不同：
 *   以前是往系统权限页所在的进程里注入代码改外观；现在不碰任何系统进程，
 *   只是"在权限页上盖一层自己的全屏界面，点按钮时把点击转交给原按钮"。
 *   授权逻辑、回调、收尾全部还是系统的。
 */
@Composable
fun PermSheetScreen(a: Context) {
    val theme = remember { ThemeCenter.current(a) }
    // 从系统设置页返回时这里会重新组合，所以用 remember 记一次即可；
    // 想立刻刷新可以在外面重进本页。
    var on by remember { mutableStateOf(isPermServiceOn(a)) }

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
                text = "开启之后，应用申请权限时不再弹系统那个小对话框，" +
                    "而是在整块屏上显示确认页：上面是要申请的权限说明，" +
                    "下面是「允许」和「拒绝」两个整宽按钮。",
                style = TextStyle(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = theme.onSurface.copy(alpha = 0.8f)
                )
            )

            Spacer(Modifier.height(14.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(theme.surface)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                Column {
                    BasicText(
                        text = if (on) "已开启" else "未开启",
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (on) Color(0xFF111114) else theme.onSurface.copy(alpha = 0.5f)
                        )
                    )
                    Spacer(Modifier.height(3.dp))
                    BasicText(
                        text = if (on) "权限窗会显示为全屏界面"
                        else "现在仍然是系统原来的对话框",
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            color = theme.onSurface.copy(alpha = 0.6f)
                        )
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(theme.primary)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        runCatching {
                            a.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        // 从设置页回来时状态可能已经变了，重读一次
                        on = isPermServiceOn(a)
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = if (on) "去系统设置里修改" else "去开启",
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                )
            }

            Spacer(Modifier.height(14.dp))

            BasicText(
                text = "在系统设置里找到「权限窗」并打开开关即可。\n\n" +
                    "授权结果由系统处理，本服务不保存密码、不联网、" +
                    "也不会拦截任何应用的正常权限请求；关掉开关立刻恢复系统原样。",
                style = TextStyle(
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = theme.onSurface.copy(alpha = 0.6f)
                )
            )

            Spacer(Modifier.height(72.dp))
        }
    }
}

/** 读系统的无障碍服务列表，判断自己这个服务有没有被勾上。 */
private fun isPermServiceOn(c: Context): Boolean = runCatching {
    val enabled = Settings.Secure.getString(
        c.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ).orEmpty()
    enabled.contains("${c.packageName}/com.mimu.ui.pro.core.perm.PermService")
}.getOrDefault(false)
