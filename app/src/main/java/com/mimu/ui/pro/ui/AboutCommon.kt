package com.mimu.ui.pro.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mimu.ui.pro.BuildConfig
import com.mimu.ui.pro.MainActivity
import com.mimu.ui.pro.core.A11yCfg
import com.mimu.ui.pro.core.Credits
import com.mimu.ui.pro.core.Root
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * AboutCommon —— 关于页的**共用数据**（三套界面各画各的版式，但说的是同一件事）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要有这个文件（2026-11-28）
 * ══════════════════════════════════════════════════════════════════════
 *  用户要求：「关于页面按不同的风格做不同的」。
 *
 *  在这之前，关于页是三套界面**共用同一份 MIMUX 版式**、只换配色 ——
 *  好处是不用维护三份，坏处是在手表版 / AI 版里打开它，一眼就能看出
 *  "这不是这套界面的东西"：卡片圆角、行高、分组标题全是 HyperOS 的样子。
 *
 *  现在改成三份版式（ui/AboutContent.kt / ui/wear/WearAbout.kt / ui/wear/AiAbout.kt），
 *  但**内容必须完全一致** —— 版本、包名、SDK、作用域、致谢都从这里取。
 *  否则又回到"三套界面各说各话"的老毛病（历史上关于页就出现过
 *  统计写 19 项、实际列表 1 行的情况）。
 *
 *  ★ 这里只放数据和"要跑什么命令"，不放任何 @Composable 版式：
 *    版式是三套界面各自的事，数据是全产品唯一的事。
 */
object AboutData {

    /** 设备与系统。★ 不写品牌臆造：系统属性显示 M53/M60t，芯片 sc8541e。 */
    const val DEVICE = "M53 · 展锐 sc8541e · Android 8.1"

    /** 一句话定位：一个 APK 两种身份。 */
    const val TAGLINE = "普通应用 + 系统模块，一个 APK 两种身份"

    const val PKG = "com.mimu.ui.pro"

    /** 编译与目标 SDK。 */
    const val SDK = "minSdk 25 / targetSdk 36"

    /** 注入作用域（与 scope.list 一致）。 */
    const val SCOPE = "systemui / settings / phone / system"

    /** 版本号一行（三套界面的「版本条」都显示这个）。 */
    val versionLine: String get() = BuildConfig.VERSION_NAME

    /** 构建号。 */
    val versionCode: Int get() = BuildConfig.VERSION_CODE

    /**
     * 构建信息（键值对）。顺序就是界面上的顺序，三套界面都照这个排。
     *
     * ★ 这里刻意**不写框架名与构建工具名**（见项目铁律 5）：
     *   "libxposed 101"、"R8"、"Gradle" 这些是源码里的事，
     *   写在用户能看到的界面上属于泄底，而且对用户没有任何用处。
     */
    fun buildRows(): List<Pair<String, String>> = listOf(
        "包名" to PKG,
        "版本" to "${versionLine} · ${versionCode}",
        "SDK" to SDK,
        "系统" to "Android 8.1（API 27）"
    )

    /** 致谢统计那一行。 */
    fun creditsSummary(): String =
        "开源组件 ${Credits.openSourceCount} 项 · 设计参考 ${Credits.designCount} 项 · " +
                "开发期 AI 模型 ${Credits.aiModelCount} 项"

    /**
     * 诊断要跑的命令（三套界面的「采集状态」按钮共用）。
     *
     * ★ 一条命令把所有要看的都打出来：root / 模块路径 / 注入日志 / 无障碍 / 抓栈。
     *   分成多条会让界面卡在"一条一条等"，而手表上一次 root 往返就是几百毫秒。
     */
    fun diagCommand(): String =
        "echo '--- root ---'; id; " +
                "echo '--- 模块 ---'; pm path com.mimu.ui.pro; " +
                "echo '--- 注入 ---'; logcat -d -t 6000 2>/dev/null | " +
                "grep -aE 'MIMUPro|Failed to instantiate' | tail -12; " +
                "echo '--- 无障碍 ---'; settings get secure ${A11yCfg.K_SERVICES}; " +
                "settings get secure ${A11yCfg.K_ENABLED}; " +
                "echo '--- 抓栈 ---'; cat ${A11yCfg.F_TRACE} 2>/dev/null"
}

/**
 * Root 授权状态的异步读取（三套关于页共用）。
 *
 * ★ 为什么不直接 `Root.available()`：它要起一次 su，主线程上会卡住一帧以上。
 *   这里统一在 IO 上跑，初值是 null（"检测中…"），避免出现"未授权"的假结论。
 */
@Composable
fun rememberRootState(): Boolean? {
    var ok by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        ok = withContext(Dispatchers.IO) {
            runCatching { Root.available() }.getOrDefault(false)
        }
    }
    return ok
}

/** Root 状态 → 文案（三套界面同一套措辞，不要各写一份）。 */
fun rootText(ok: Boolean?): String = when (ok) {
    null -> "检测中…"
    true -> "已授权"
    false -> "未授权"
}

/** 致谢分组（三套关于页都按这个顺序渲染）。 */
val aboutCreditGroups get() = Credits.groups
