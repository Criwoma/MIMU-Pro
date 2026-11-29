package com.mimu.ui.pro.center

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * ThemeCenter —— 主题中心（Beta2.4）。
 *
 * 只做一件事：给界面提供「一套语义色」。
 * 界面只认语义名（background / surface / primary / onSurface），不认具体主题，
 * 所以第三方主题只要填这张表就能生效，不需要改代码。
 *
 * 主题包（.mimu-theme，本质是 zip）：
 *   theme.json  { id, name, author, version, radius, colors:{background,surface,primary,onSurface} }
 *   bg.png      可选背景图
 */
object ThemeCenter {

    private const val PREF = "mimu_settings"
    private const val K_ID = "theme_id"

    data class Theme(
        val id: String,
        val name: String,
        val background: Color,
        val surface: Color,
        val primary: Color,
        val onSurface: Color,
        val radius: Int
    )

    val builtIns: List<Theme> = listOf(
        Theme("default", "默认", Color(0xFFF2F3F5), Color(0xB3FFFFFF), Color(0xFF3482FF), Color(0xFF0F0F10), 18),
        Theme("warm", "暖沙", Color(0xFFF7E7D6), Color(0xB3FFF7EE), Color(0xFFE08B3C), Color(0xFF3A2A18), 20),
        Theme("ink", "墨青", Color(0xFFE4EDEC), Color(0xB3F2F8F7), Color(0xFF1F8A70), Color(0xFF12211E), 16),
        Theme("night", "夜航", Color(0xFF14171D), Color(0xB3262B33), Color(0xFF6EA8FF), Color(0xFFE8EEF6), 18),
        Theme("rose", "晨曦", Color(0xFFFFE3E7), Color(0xB3FFF2F4), Color(0xFFE0556E), Color(0xFF3A1E22), 20),
        Theme("moss", "苔绿", Color(0xFFE2EFD8), Color(0xB3F4FAEE), Color(0xFF4C9A3F), Color(0xFF1B2A16), 18),
        Theme("lake", "湖光", Color(0xFFD9EEFB), Color(0xB3EEF8FF), Color(0xFF2E8BC0), Color(0xFF10293A), 18),
        Theme("gray", "灰阶", Color(0xFFEDEFF3), Color(0xB3F8F9FB), Color(0xFF5B6472), Color(0xFF1A1D22), 16),
        Theme("deep", "深海", Color(0xFF1E2A3A), Color(0xB3253245), Color(0xFF3FA9F5), Color(0xFFE6F0FA), 18),
        Theme("wine", "酒红", Color(0xFF3A2228), Color(0xB34A2C33), Color(0xFFE0576E), Color(0xFFFBE9EC), 20),
        // ★ 2026-11-29 新增：大肥鱼 —— 橘色主体 + 海蓝底，取自那条胖鱼的配色
        Theme("fatfish", "大肥鱼", Color(0xFFDCEBF7), Color(0xB3FFFFFF), Color(0xFFFF8A3D), Color(0xFF12324A), 22)
    )

    /**
     * 主题版本号（Compose 状态）。
     *
     * ★ 为什么需要它：主题是存在 SharedPreferences 里的，
     *   而 MainActivity 的配色是 `remember(id) { ... }` —— 选完主题回到主界面，
     *   没有任何东西触发重组，**必须杀进程重开才会变**。这就是"开了跟没开一样"的另一半原因。
     *   现在 select() 自增这个状态，所有读它的地方立刻重组。
     */
    var version by mutableIntStateOf(0)
        private set

    fun currentId(c: Context): String =
        c.getSharedPreferences(PREF, 0).getString(K_ID, "default") ?: "default"

    fun current(c: Context): Theme =
        builtIns.firstOrNull { it.id == currentId(c) } ?: builtIns[0]

    fun select(c: Context, id: String) {
        c.getSharedPreferences(PREF, 0).edit()
            .putString(K_ID, id)
            // ★ 换主题时把壁纸一并交还给主题（-1 = 跟随主题），
            //   否则之前选的壁纸会盖住主题底色，看起来"换了个寂寞"。
            .putInt("bg_kind", -1)
            .apply()
        // 图标跟着主题走（暖色系用暖色图标）
        com.mimu.ui.pro.core.IconSwitcher.apply(c, id)
        version++
    }
}
