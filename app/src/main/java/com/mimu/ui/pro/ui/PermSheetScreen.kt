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
import com.mimu.ui.pro.core.Root

/**
 * PermSheetScreen —— 权限窗（Hook 版）的说明与开关。
 *
 * ★ 2026-12-19 改回 Hook 方案：
 *   不再需要无障碍服务。模块在 com.android.packageinstaller 进程里 hook
 *   GrantPermissionsActivity.onResume，权限页出现时直接盖一层 Canvas 自绘的全屏界面；
 *   这里只负责读写总开关 persist.mimupro.perm_sheet（默认开）。
 */
@Composable
fun PermSheetScreen(a: Context) {
    val theme = remember { ThemeCenter.current(a) }
    var on by remember { mutableStateOf(readPermSheetOn()) }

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
                    "而是由模块 Hook 系统权限页后直接显示全屏自绘界面：" +
                    "上面是权限说明，下面是「允许」和「拒绝」两个整宽按钮。",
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
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        on = !on
                        Root.setProp("persist.mimupro.perm_sheet", if (on) 1 else 0)
                        runCatching {
                            a.getSharedPreferences("mimu_pro", Context.MODE_PRIVATE)
                                .edit().putBoolean("perm_sheet", on).apply()
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            text = if (on) "已开启" else "已关闭",
                            style = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (on) Color(0xFF7CE38B) else theme.onSurface.copy(alpha = 0.5f)
                            )
                        )
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            text = if (on) "权限窗会显示为全屏自绘界面 · 点击关闭"
                            else "当前显示系统原来的对话框 · 点击开启",
                            style = TextStyle(
                                fontSize = 11.5.sp,
                                color = theme.onSurface.copy(alpha = 0.6f)
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            BasicText(
                text = "不需要开启无障碍服务：模块 Hook 系统权限确认页后直接叠上自绘界面，" +
                    "点按钮时把点击转发给系统原按钮；授权结果、回调、收尾仍然由系统自己处理。\n\n" +
                    "关掉开关立刻恢复系统原样；找不到系统按钮时也会自动保持系统原窗口，不会挡住授权。",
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

private fun readPermSheetOn(): Boolean = runCatching {
    val cl = Class.forName("android.os.SystemProperties")
    val raw = cl.getMethod("get", String::class.java, String::class.java)
        .invoke(null, "persist.mimupro.perm_sheet", "1") as? String
    (raw ?: "1") == "1"
}.getOrDefault(true)