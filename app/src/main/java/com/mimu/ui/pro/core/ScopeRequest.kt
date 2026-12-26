package com.mimu.ui.pro.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * ScopeRequest —— 把使用者送到框架的「作用域」页面。
 *
 * ★ 为什么不能"应用自己勾上"：
 *   作用域等于"允许这段代码跑进别的进程"，框架把它锁在管理器里，
 *   第三方应用没有任何接口能替用户勾选 —— 这是安全边界，不是能力不足。
 *   能自动做的只有一件事：把推荐清单**写进模块声明**（arrays.xml 的 xposedscope
 *   与 META-INF/xposed/scope.list），框架在启用模块时据此预先勾选。
 *
 * ★ 这里负责"剩下那一小步"：直接跳到管理器的模块详情页，
 *   而不是让人自己去应用列表里翻。找不到管理器时返回 false，
 *   由调用方给出文字指引。
 */
object ScopeRequest {

    /** 框架管理器的常见包名（不同版本/分支改过几次）。 */
    private val MANAGERS = listOf(
        "org.lsposed.manager",
        "org.lsposed.manager.debug",
        "io.github.lsposed.manager",
        "com.solohsu.android.edxp.manager"
    )

    /** 管理器里"模块详情"的常见 Activity（同样随版本变化，逐个试）。 */
    private val DETAILS = listOf(
        ".ui.activity.ModuleActivity",
        ".ui.activity.ModulesActivity",
        ".ui.activity.MainActivity"
    )

    /** 打开管理器；成功返回 true。 */
    fun openManager(ctx: Context): Boolean {
        for (pkg in MANAGERS) {
            // 先试直接进模块详情，把应用包名作为参数带过去
            for (act in DETAILS) {
                val i = Intent().apply {
                    component = ComponentName(pkg, pkg + act)
                    putExtra("module_package_name", ctx.packageName)
                    putExtra("modulePackageName", ctx.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { ctx.startActivity(i) }.isSuccess) return true
            }
            // 退一步：只把管理器拉起来
            ctx.packageManager.getLaunchIntentForPackage(pkg)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { ctx.startActivity(it) }.isSuccess) return true
            }
        }
        return false
    }

    /** 模块声明的推荐作用域（与 arrays.xml / scope.list 保持同一份口径）。 */
    val RECOMMENDED = listOf(
        "com.android.settings" to "系统设置里的入口",
        "com.android.systemui" to "灵动岛 / 侧边栏",
        "com.android.packageinstaller" to "权限询问窗换皮",
        "com.hsc.walk" to "步数改写",
        "com.hsc.emotion" to "情绪健康授权",
        "system" to "无障碍守护"
    )
}
