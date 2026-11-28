package com.mimu.ui.pro

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.MutableState
import com.mimu.ui.pro.ui.UiTransitions
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.mimu.ui.pro.core.StylePref
import com.mimu.ui.pro.core.UiStyle
import com.mimu.ui.pro.ui.AppRoot
import com.mimu.ui.pro.ui.LaunchGate
import com.mimu.ui.pro.ui.watch.ProvideWatchStyle
import com.mimu.ui.pro.ui.watch.mimuxColors
import com.mimu.ui.pro.ui.watch.watchColors
import com.mimu.ui.pro.ui.wear.AiAppRoot
import com.mimu.ui.pro.ui.wear.WearAppRoot
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * MainActivity —— 按「界面风格」挂载两棵彼此独立的 Compose 代码树。
 *
 * ★ 三套外观（三棵彼此独立的 Compose 树，但从同一份 Catalog 取功能清单）：
 *   · 手表适配版（默认）：ui/wear/WearApp —— 官方 Wear Compose。
 *     导航三级：分类列表 → 分类页（一个分类一页）→ 功能页（一个功能一页）。
 *   · AI 自绘版：ui/wear/AiApp + WearUi —— 纯 Compose Foundation 手绘，分类网格。
 *   · MIMUX：ui/AppRoot + SubScreens —— miuix 官方组件，功能最全。
 *   · 关于页三套统一用 MIMUX 版式（ui/AboutContent），只有配色不同。
 *   · 动效不随风格分叉：MotionSpec / UiMotion / UiTransitions 全局唯一，
 *     两套外观共用同一套曲线、时长与非对称进出。
 *   · 切换只改 uiStyleState.value，Compose 直接重组，不需要重启 Activity。
 *
 * 用 ComponentActivity 而不是 Activity：ComposeView 需要 Lifecycle 宿主。
 */
class MainActivity : ComponentActivity() {

    private lateinit var styleState: MutableState<UiStyle>

    /** 只读暴露给两套界面，读它会订阅重组。 */
    val uiStyleState: State<UiStyle> get() = styleState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)



        // Activity 字段初始化阶段 Context 还没 attach，SharedPreferences 必须等 onCreate
        styleState = mutableStateOf(StylePref.read(this))

        val cv = ComposeView(this).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindow
            )
            setContent {
                val style = styleState.value
                val route = intent?.getStringExtra("route").orEmpty()
                val reduced = StylePref.reducedMotion(this@MainActivity)
                // ★ 统一启动闸门：三套界面共用，不再是 MIMUX 私有的一层、
                //   也不会再出现"手表版直接白屏出现在你脸上"。
                //   内容树在闸门下面正常组合，圆环消失时首页已经是热的。
                LaunchGate(this@MainActivity) {
                // 换风格走同一套动效语言：居中材质式淡入 + 0.98 缩放，280ms 进 / 200ms 出
                AnimatedContent(
                    targetState = style,
                    transitionSpec = { UiTransitions.style(reduced) },
                    label = "styleSwitch"
                ) { s ->
                    when (s) {
                        // 手表版：官方 Wear Compose（ScalingLazyColumn 弧形滚动 + Chip）
                        UiStyle.WATCH -> WearAppRoot(this@MainActivity, route)
                        // AI 自绘版：纯 Foundation 手绘，另一种审美
                        UiStyle.AI -> AiAppRoot(this@MainActivity, route)
                        // MIMUX：原有 miuix 界面
                        UiStyle.MIUIX -> {
                            ProvideWatchStyle(false) {
                                MiuixTheme(colors = remember { mimuxColors() }) {
                                    AppRoot(
                                        a = this@MainActivity,
                                        initialRoute = route
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }
        setContentView(cv)
    }

    /** 两套界面共用的唯一切换入口：写偏好 + 同步系统侧属性 + 触发重组。 */
    fun setUiStyle(style: UiStyle) {
        StylePref.write(this, style)
        styleState.value = style
    }

    /** 统一偏好文件，界面设置都存这里。 */
    fun prefs() = getSharedPreferences("mimu_settings", MODE_PRIVATE)

    fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
