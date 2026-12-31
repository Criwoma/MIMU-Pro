package com.mimu.ui.pro.core

import android.content.Context

/**
 * 系统设置搜索的开关状态。
 * Hook（系统设置进程）读系统属性；App 侧同时落一份偏好，方便普通进程读取。
 */
object SettingsSearch {
    const val PROP = "persist.mimupro.settings_search"
    const val GLASS_PROP = "persist.mimupro.settings_search_glass"
    private const val PREF = "mimu_settings"
    private const val KEY = "settings_search_on"
    private const val GLASS_KEY = "settings_search_glass_on"

    fun isOn(c: Context): Boolean = try {
        if (c.getSharedPreferences(PREF, Context.MODE_PRIVATE).contains(KEY)) {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY, true)
        } else {
            val cl = Class.forName("android.os.SystemProperties")
            val get = cl.getMethod("get", String::class.java, String::class.java)
            ((get.invoke(null, PROP, "1") as? String) ?: "1") != "0"
        }
    } catch (_: Throwable) {
        true
    }

    fun set(c: Context, on: Boolean) {
        try {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY, on).apply()
        } catch (_: Throwable) {
        }
        try {
            Root.setProp(PROP, if (on) 1 else 0)
        } catch (_: Throwable) {
        }
    }

    /** 系统设置搜索是否启用真正的青音液态玻璃（默认关闭）。 */
    fun isGlassOn(c: Context): Boolean = try {
        if (c.getSharedPreferences(PREF, Context.MODE_PRIVATE).contains(GLASS_KEY)) {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(GLASS_KEY, false)
        } else {
            val cl = Class.forName("android.os.SystemProperties")
            val get = cl.getMethod("get", String::class.java, String::class.java)
            ((get.invoke(null, GLASS_PROP, "0") as? String) ?: "0") == "1"
        }
    } catch (_: Throwable) {
        false
    }

    fun setGlass(c: Context, on: Boolean) {
        try {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putBoolean(GLASS_KEY, on).apply()
        } catch (_: Throwable) {
        }
        try {
            Root.setProp(GLASS_PROP, if (on) 1 else 0)
        } catch (_: Throwable) {
        }
    }
}
