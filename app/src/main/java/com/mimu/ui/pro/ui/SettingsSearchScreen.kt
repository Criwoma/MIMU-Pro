package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import com.mimu.ui.pro.core.SettingsSearch

/**
 * 系统设置搜索 —— 系统增强下的独立功能选项卡页面（2026-12-31）。
 *
 * 页内只有两个开关：
 *  1) 系统设置搜索总开关；
 *  2) 系统设置搜索的「青音液态玻璃」开关（默认关闭；开启后悬浮入口和独立搜索页
 *     全部使用真正的 GlassLens 背景取样玻璃，而不是分层光影假玻璃）。
 */
@Composable
fun SettingsSearchScreen(a: Context) {
    val themeId = ThemeCenter.currentId(a)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(a) }
    var on by remember { mutableStateOf(SettingsSearch.isOn(a)) }
    var glassOn by remember { mutableStateOf(SettingsSearch.isGlassOn(a)) }
    val cardShape = RoundedCornerShape(18.dp)

    fun apply(v: Boolean) {
        on = v
        SettingsSearch.set(a, v)
    }

    fun applyGlass(v: Boolean) {
        glassOn = v
        SettingsSearch.setGlass(a, v)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(theme.background)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            SettingsToggleCard(
                theme = theme,
                title = "系统设置搜索",
                summary = if (on) "已开启 · 系统设置主页显示悬浮搜索入口"
                else "已关闭 · 隐藏系统设置主页搜索入口",
                checked = on,
                shape = cardShape,
                onClick = { apply(!on) }
            )
            Spacer(Modifier.height(8.dp))
            SettingsToggleCard(
                theme = theme,
                title = "青音液态玻璃",
                summary = if (glassOn) "已开启 · 悬浮入口与搜索结果页使用真正的青音液态玻璃"
                else "已关闭 · 使用普通实色样式（默认）",
                checked = glassOn,
                shape = cardShape,
                onClick = { applyGlass(!glassOn) }
            )
            Spacer(Modifier.height(10.dp))
            BasicText(
                text = "修改后重启系统设置生效；液态玻璃可在本页关闭",
                modifier = Modifier.padding(start = 4.dp),
                style = TextStyle(
                    fontSize = 10.sp,
                    color = theme.onSurface.copy(alpha = 0.45f)
                )
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsToggleCard(
    theme: ThemeCenter.Theme,
    title: String,
    summary: String,
    checked: Boolean,
    shape: RoundedCornerShape,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(theme.surface.copy(alpha = 1f))
            .border(1.dp, theme.onSurface.copy(alpha = 0.08f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                text = title,
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = theme.onSurface
                )
            )
            Spacer(Modifier.height(3.dp))
            BasicText(
                text = summary,
                style = TextStyle(
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    color = theme.onSurface.copy(alpha = 0.60f)
                )
            )
        }
        Spacer(Modifier.width(10.dp))
        val track by animateColorAsState(
            targetValue = if (checked) theme.primary else theme.onSurface.copy(alpha = 0.18f),
            animationSpec = tween(160),
            label = "settingsSearchTrack"
        )
        val knobX by animateDpAsState(
            targetValue = if (checked) 19.dp else 3.dp,
            animationSpec = spring(stiffness = 900f, dampingRatio = 0.86f),
            label = "settingsSearchKnob"
        )
        Box(
            Modifier
                .width(40.dp)
                .height(24.dp)
                .clip(CircleShape)
                .background(track)
        ) {
            Box(
                Modifier
                    .padding(start = knobX)
                    .align(Alignment.CenterStart)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}
