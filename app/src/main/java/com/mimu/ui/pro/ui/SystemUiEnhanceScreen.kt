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
    // ★ 2026-12-27：按用户要求，液态玻璃只保留「最强档」。
    //   所有预设的参数统一拉满（折射 40px / 100%、模糊 25、采样 100%），界面隐藏样式选择与其他弱样式入口。
    fun applyPreset(item: SystemUiGlassPreset, liquidActive: Boolean) {
        Root.setProp(GlassCfg.P_REFRACT, 40)
        Root.setProp(GlassCfg.P_REFRACT_PCT, 100)
        Root.setProp(GlassCfg.P_COLOR, "#00FFFFFF")
        Root.setProp(GlassCfg.P_TINT, 0)
        if (liquidActive) {
            Root.setProp(GlassCfg.P_BLUR, 25)
            Root.setProp(GlassCfg.P_DOWNSCALE, 100)
            Root.setProp(GlassCfg.P_BTN_AGGRESSIVE, 1)
        }
    }
    fun setMaster(value: Boolean) {
        enabled = value
        frosted = false
        prefs.edit().putBoolean("sys_glass_on", false).putBoolean("lens_on", false).apply()
        Root.setProp("persist.mimupro.glass2_on", 0)
        Root.setProp(GlassCfg.P_LIQUID, if (value) 1 else 0)
        Root.setProp(GlassCfg.P_ON, if (value) 1 else 0)
        if (value) applyPreset(systemUiGlassPresets[0], liquidActive = true)
    }
    fun setHost(key: String, property: String, value: Boolean, update: (Boolean) -> Unit) {
        update(value)
        prefs.edit().putBoolean(key, value).apply()
        Root.setProp(property, if (value) 1 else 0)
    }

    LaunchedEffect(Unit) {
        if (legacyLiquidEnabled && GlassCfg.getProp(GlassCfg.P_LIQUID, "0") != "1") {
            Root.setProp(GlassCfg.P_LIQUID, 1)
            Root.setProp(GlassCfg.P_ON, 1)
        }
        if (enabled || legacyLiquidEnabled) {
            enabled = true
            frosted = false
            applyPreset(systemUiGlassPresets[0], liquidActive = true)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicText(
            "液态玻璃已锁定青音 3.0.1 最高档（HIGH）：折射、厚度、磨砂、高光与反射全部拉满；样式选择已隐藏，只保留这一套最强效果。",
            style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, color = theme.onSurface.copy(alpha = 0.68f))
        )
        SystemUiToggle("液态玻璃（最强档）", "青音 3.0.1 HIGH · 满参数折射 / 磨砂 / 高光，样式锁定不切换", enabled, theme) { setMaster(!enabled) }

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
