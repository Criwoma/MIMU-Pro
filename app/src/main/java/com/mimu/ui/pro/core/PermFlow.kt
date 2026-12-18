package com.mimu.ui.pro.core

import android.content.Context
import android.provider.Settings

/**
 * PermFlow —— 启动 / 使用向导阶段自动检查权限状态的只读工具。
 *
 * ★ 为什么单独抽出来：
 *   MainActivity 要做启动闸门、向导的权限步骤也要做同一套检查，
 *   两处各写一遍迟早对「什么叫已开启无障碍」判断不一致。
 *   这里只放纯查询，不碰任何界面逻辑；真正拉起系统窗口仍在 Activity 里做
 *   （只有 Activity 才能用 requestPermissions / startActivity 请求权限对话框）。
 */
object PermFlow {

    /** 本应用声明的两个无障碍服务（类名与 AndroidManifest.xml 保持一致）。 */
    private val A11Y_SERVICES = listOf(
        "com.mimu.ui.pro.core.KeepAliveA11yService",
        "com.mimu.ui.pro.core.perm.PermService"
    )

    /**
     * 本应用是否至少有一个无障碍服务被系统启用。
     *
     * ★ 判据：系统 secure 表里的 enabled_accessibility_services 包含本包名下的服务名。
     *   不只看 accessibility_enabled —— 那个总开关开着但本应用服务没勾上的情况很常见。
     */
    fun isAccessibilityEnabled(c: Context): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            c.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val prefix = "${c.packageName}/"
        A11Y_SERVICES.any { name ->
            enabled.contains(prefix + name) || enabled.contains(name)
        }
    }.getOrDefault(false)
}
