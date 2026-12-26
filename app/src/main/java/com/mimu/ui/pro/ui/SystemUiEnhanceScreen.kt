package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.mimu.ui.pro.core.GlassCfg
import com.mimu.ui.pro.core.Root
import com.mimu.ui.pro.center.ThemeCenter
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Slider

private data class SystemUiGlassPreset(
    val id: Int,
    val name: String,
    val summary: String
)

private val systemUiGlassPresets = listOf(
    SystemUiGlassPreset(0, "棱晶高光", "折射更明显，边缘和顶缘高光更亮"),
    SystemUiGlassPreset(1, "清透水晶", "低染色、细折射，突出底层内容"),
    SystemUiGlassPreset(2, "蓝晶边缘", "冷蓝轮廓与更柔和的折射")
)

/** Separate settings page for SystemUI glass hosts and rendering presets. */
@Composable
fun SystemUiEnhanceScreen(context: Context) {
    val themeId = ThemeCenter.currentId(context)
    val themeVersion = ThemeCenter.version
    val theme = remember(themeId, themeVersion) { ThemeCenter.current(context) }
    val prefs = remember(context) { context.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE) }
    val legacyLiquidEnabled = remember { GlassCfg.getProp("persist.mimupro.lens_on", "0") == "1" }
    var enabled by remember {
        mutableStateOf(GlassCfg.getProp(GlassCfg.P_ON, "1") != "0" &&
            (GlassCfg.getProp(GlassCfg.P_LIQUID, "0") == "1" || legacyLiquidEnabled))
    }
    var frosted by remember {
        mutableStateOf(GlassCfg.getProp(GlassCfg.P_ON, "1") != "0" && GlassCfg.getProp(GlassCfg.P_LIQUID, "0") != "1")
    }
    var notifications by remember { mutableStateOf(GlassCfg.getProp(GlassCfg.P_NOTIFICATIONS, "1") != "0") }
    var volume by remember { mutableStateOf(GlassCfg.getProp(GlassCfg.P_VOLUME, "1") != "0") }
    var brightness by remember { mutableStateOf(GlassCfg.getProp(GlassCfg.P_BRIGHTNESS, "1") != "0") }
    var preset by remember {
        mutableStateOf(prefs.getInt("sysui_glass_preset", prefs.getInt("lens_style", 0)).coerceIn(0, 2))
    }
    // ★ 2026-12-26：通知（下拉面板 / 控制中心）底图模糊强度 0–100%，映射到盒式模糊半径 0–25px。
    //   拖动时只更新本地状态，防抖 180ms 后再写属性，避免连续拖拽时反复起 su。
    var blurPct by remember {
        mutableStateOf(
            prefs.getInt("sysui_noti_blur_pct", -1).takeIf { it in 0..100 }
                ?: ((GlassCfg.getProp(GlassCfg.P_BLUR, GlassCfg.DEF_BLUR.toString()).toIntOrNull()
                    ?: GlassCfg.DEF_BLUR).coerceIn(0, 25) * 100 / 25)
        )
    }
    var blurTouched by remember { mutableStateOf(false) }
    var hasSavedBlur by remember { mutableStateOf(prefs.contains("sysui_noti_blur_pct")) }
    LaunchedEffect(blurPct, blurTouched) {
        if (!blurTouched) return@LaunchedEffect
        delay(180L)
        val radius = ((blurPct.coerceIn(0, 100) * 25 + 50) / 100).coerceIn(0, 25)
        Root.setProp(GlassCfg.P_BLUR, radius)
        prefs.edit().putInt("sysui_noti_blur_pct", blurPct).apply()
    }

    fun applyPreset(item: SystemUiGlassPreset, liquidActive: Boolean) {
        when (item.id) {
            0 -> {
                Root.setProp(GlassCfg.P_REFRACT, 18)
                Root.setProp(GlassCfg.P_REFRACT_PCT, 80)
                Root.setProp(GlassCfg.P_COLOR, "#10FFFFFF")
                Root.setProp(GlassCfg.P_TINT, 6)
            }
            1 -> {
                Root.setProp(GlassCfg.P_REFRACT, 12)
                Root.setProp(GlassCfg.P_REFRACT_PCT, 55)
                Root.setProp(GlassCfg.P_COLOR, "#08E8EEFF")
                Root.setProp(GlassCfg.P_TINT, 3)
            }
            else -> {
                Root.setProp(GlassCfg.P_REFRACT, 14)
                Root.setProp(GlassCfg.P_REFRACT_PCT, 65)
                Root.setProp(GlassCfg.P_COLOR, "#1A7EC4FF")
                Root.setProp(GlassCfg.P_TINT, 8)
            }
        }
        if (liquidActive) {
            // 用户手动调过「通知模糊」滑杆就尊重滑杆值；没调过才跟随预设给默认模糊半径
            if (!hasSavedBlur) {
                val b = when (item.id) { 0 -> 8; 1 -> 4; else -> 6 }
                Root.setProp(GlassCfg.P_BLUR, b)
                blurPct = (b * 100 / 25).coerceIn(0, 100)
            }
            Root.setProp(GlassCfg.P_DOWNSCALE, 50)
        }
    }
    fun setMaster(value: Boolean) {
        enabled = value
        frosted = false
        prefs.edit().putBoolean("sys_glass_on", false).putBoolean("lens_on", false).apply()
        Root.setProp("persist.mimupro.glass2_on", 0)
        Root.setProp(GlassCfg.P_LIQUID, if (value) 1 else 0)
        Root.setProp(GlassCfg.P_ON, if (value) 1 else 0)
        if (value) applyPreset(systemUiGlassPresets[preset], liquidActive = true)
    }
    fun setFrosted(value: Boolean) {
        frosted = value
        enabled = false
        prefs.edit().putBoolean("lens_on", false).putBoolean("sys_glass_on", value).apply()
        Root.setProp("persist.mimupro.glass2_on", 0)
        Root.setProp(GlassCfg.P_LIQUID, 0)
        Root.setProp(GlassCfg.P_ON, if (value) 1 else 0)
    }
    fun setHost(key: String, property: String, value: Boolean, update: (Boolean) -> Unit) {
        update(value)
        prefs.edit().putBoolean(key, value).apply()
        Root.setProp(property, if (value) 1 else 0)
    }
    fun choosePreset(item: SystemUiGlassPreset) {
        preset = item.id
        // 换预设时把模糊滑杆恢复为该预设的默认值
        prefs.edit().putInt("sysui_glass_preset", item.id).remove("sysui_noti_blur_pct").apply()
        hasSavedBlur = false
        blurTouched = false
        applyPreset(item, liquidActive = enabled)
    }

    LaunchedEffect(Unit) {
        if (legacyLiquidEnabled && GlassCfg.getProp(GlassCfg.P_LIQUID, "0") != "1") {
            Root.setProp(GlassCfg.P_LIQUID, 1)
            Root.setProp(GlassCfg.P_ON, 1)
        }
        if (enabled || legacyLiquidEnabled) {
            enabled = true
            frosted = false
            applyPreset(systemUiGlassPresets[preset], liquidActive = true)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicText(
            "液态模式：背景保持原色，由实时高斯模糊提供通透玻璃底；控制中心磁贴保持透明，不扭曲画面、不叠假高光。",
            style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, color = theme.onSurface.copy(alpha = 0.68f))
        )
        SystemUiToggle("液态玻璃（实时高斯模糊）", "背景原色虚化 · 透明磁贴 · 通透高斯模糊", enabled, theme) { setMaster(!enabled) }
        SystemUiToggle("毛玻璃（现有样式）", "与液态模式互斥，保留原渲染效果", frosted, theme) {
            setFrosted(!frosted)
        }

        SystemUiSection("覆盖界面")
        SystemUiToggle("下拉面板", "状态栏展开面板的背景层", notifications, theme) {
            setHost("sys_glass_notifs", GlassCfg.P_NOTIFICATIONS, !notifications) { notifications = it }
        }
        SystemUiToggle("音量调节", "SystemUI 音量对话框背景", volume, theme) {
            setHost("sys_glass_volume", GlassCfg.P_VOLUME, !volume) { volume = it }
        }
        SystemUiToggle("亮度调节", "SystemUI 亮度对话框背景", brightness, theme) {
            setHost("sys_glass_brightness", GlassCfg.P_BRIGHTNESS, !brightness) { brightness = it }
        }

        // ★ 2026-12-26：通知模糊滑杆 0–100%（映射到盒式模糊半径 0–25px，防抖写入）
        SystemUiSection("模糊强度")
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(theme.surface)
                .padding(horizontal = 13.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "通知模糊",
                    Modifier.weight(1f),
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = theme.onSurface)
                )
                BasicText("$blurPct%", style = TextStyle(fontSize = 12.sp, color = theme.primary))
            }
            Spacer(Modifier.height(2.dp))
            BasicText(
                "下拉面板 / 控制中心底图的模糊程度：0 为不模糊，100 为最强",
                style = TextStyle(fontSize = 10.5.sp, lineHeight = 14.sp, color = theme.onSurface.copy(alpha = 0.62f))
            )
            Slider(
                value = blurPct.toFloat(),
                onValueChange = { v ->
                    blurPct = v.toInt().coerceIn(0, 100)
                    blurTouched = true
                    hasSavedBlur = true
                },
                valueRange = 0f..100f,
                modifier = Modifier.fillMaxWidth()
            )
        }

        SystemUiSection("玻璃样式")
        systemUiGlassPresets.forEach { item ->
            SystemUiPresetRow(item, selected = preset == item.id, theme = theme) { choosePreset(item) }
        }
        Spacer(Modifier.height(36.dp))
    }
}

@Composable
private fun SystemUiSection(title: String) {
    BasicText(
        title,
        Modifier.padding(top = 8.dp, start = 3.dp),
        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8B91A0))
    )
}

@Composable
private fun SystemUiToggle(
    title: String,
    summary: String,
    checked: Boolean,
    theme: ThemeCenter.Theme,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.975f else 1f,
        animationSpec = UiMotion.press(),
        label = "systemUiTogglePress"
    )
    val knob by animateDpAsState(
        if (checked) 21.dp else 3.dp,
        animationSpec = UiMotion.out(180),
        label = "systemUiToggleKnob"
    )
    val track by animateFloatAsState(
        if (checked) 1f else 0f,
        animationSpec = UiMotion.out(180),
        label = "systemUiToggleTrack"
    )
    Box(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp)).background(theme.surface)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(title, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = theme.onSurface))
                Spacer(Modifier.height(2.dp))
                BasicText(summary, style = TextStyle(fontSize = 10.5.sp, lineHeight = 14.sp, color = theme.onSurface.copy(alpha = 0.62f)))
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.width(42.dp).height(24.dp).clip(RoundedCornerShape(12.dp))
                    .background(androidx.compose.ui.graphics.lerp(Color(0xFF858A94), theme.primary, track))
            ) {
                Box(
                    Modifier.offset(x = knob, y = 3.dp).size(18.dp).clip(RoundedCornerShape(9.dp)).background(Color.White)
                )
            }
        }
    }
}

@Composable
private fun SystemUiPresetRow(item: SystemUiGlassPreset, selected: Boolean, theme: ThemeCenter.Theme, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, UiMotion.press(), label = "glassPresetPress")
    Box(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) theme.primary.copy(alpha = 0.14f) else theme.surface)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(item.name, style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = if (selected) theme.primary else theme.onSurface))
                BasicText(item.summary, style = TextStyle(fontSize = 10.sp, color = theme.onSurface.copy(alpha = 0.62f)))
            }
            if (selected) BasicText("已选", style = TextStyle(fontSize = 10.sp, color = theme.primary))
        }
    }
}
