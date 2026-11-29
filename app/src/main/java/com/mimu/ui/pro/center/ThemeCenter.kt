package com.mimu.ui.pro.center

import android.content.Context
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
        Theme("rose", "晨曦", Color(0xFFFFE3E7), Color(0xB3FFF2F4), Color(0xFFE0556E), Color(0xFF3A1E22), 20)
    )

    fun currentId(c: Context): String =
        c.getSharedPreferences(PREF, 0).getString(K_ID, "default") ?: "default"

    fun current(c: Context): Theme =
        builtIns.firstOrNull { it.id == currentId(c) } ?: builtIns[0]

    fun select(c: Context, id: String) {
        c.getSharedPreferences(PREF, 0).edit().putString(K_ID, id).apply()
    }
}
