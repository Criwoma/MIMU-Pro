package com.mimu.ui.pro.core

import android.content.Context

/** 三套界面共用的外观与动效偏好键。 */
object AppearancePrefs {
    const val KEY_FLOAT_DOCK = "floating_dock"
    const val KEY_DOCK_OFFICIAL = "dock_official"
    const val KEY_REDUCED = "reduced_motion"

    private const val PREF = "mimu_settings"

    fun floating(c: Context): Boolean =
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_FLOAT_DOCK, false)

    fun setFloating(c: Context, v: Boolean) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FLOAT_DOCK, v).apply()
    }

    fun officialDock(c: Context): Boolean =
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_DOCK_OFFICIAL, false)

    fun setOfficialDock(c: Context, v: Boolean) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DOCK_OFFICIAL, v).apply()
    }

    fun reduced(c: Context): Boolean =
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_REDUCED, false)

    fun setReduced(c: Context, v: Boolean) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_REDUCED, v).apply()
        try {
            Root.setProp("persist.mimupro.reduced_motion", if (v) 1 else 0)
        } catch (_: Throwable) {
        }
    }
}
