package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.ui.design.Hx
import com.mimu.ui.pro.ui.design.HxCard
import com.mimu.ui.pro.ui.design.HxPage
import com.mimu.ui.pro.ui.design.HxSection
import com.mimu.ui.pro.ui.design.HxSwitch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * PermSheetScreen —— 权限窗（Hook 版）的说明与开关。
 *
 * ★ 2026-12-19 改回 Hook 方案：
 *   不再需要无障碍服务。模块在 com.android.packageinstaller 进程里 hook
 *   GrantPermissionsActivity.onResume，权限页出现时直接盖一层 Canvas 自绘的全屏界面；
 *   这里只负责读写总开关 persist.mimupro.perm_sheet（默认开）。
 *
 * ★ 2026-12-20 统一：旧版手写的 Box/Column/BasicText/圆角底卡片（和全站 Hx 设计系统
 *   完全不是一套）已改为 HxPage + HxSwitch + HxCard + 官方 Text，配色/间距/字号
 *   全部取 MiuixTheme 与 Hx token。
 */
@Composable
fun PermSheetScreen(a: Context) {
    var on by remember { mutableStateOf(readPermSheetOn()) }

    HxPage {
        HxSection("权限窗")
        HxSwitch(
            title = "自定义权限窗",
            summary = if (on) "已开启 · 应用申请权限时显示 MIMU Pro 权限界面"
            else "已关闭 · 使用系统原始权限对话框",
            checked = on,
            onCheckedChange = { v ->
                on = v
                Root.setProp("persist.mimupro.perm_sheet", if (v) 1 else 0)
                runCatching {
                    a.getSharedPreferences("mimu_pro", Context.MODE_PRIVATE)
                        .edit().putBoolean("perm_sheet", v).apply()
                }
            }
        )
    }
}

private fun readPermSheetOn(): Boolean = runCatching {
    val cl = Class.forName("android.os.SystemProperties")
    val raw = cl.getMethod("get", String::class.java, String::class.java)
        .invoke(null, "persist.mimupro.perm_sheet", "1") as? String
    (raw ?: "1") == "1"
}.getOrDefault(true)