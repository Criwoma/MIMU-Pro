package com.mimu.ui.pro.core

/**
 * SysUiMotion —— 系统界面动效开关（实验性）。
 *
 * ★ 状态只存在系统属性里，不存在本地偏好：
 *   这个开关影响的是**系统界面进程**，那边读不到本应用的私有数据；
 *   属性是唯一一份，App 与系统界面读同一个值，不会出现两边分叉。
 *
 * ★ 属性是 persist.* 前缀，重启设备后仍然保留 ——
 *   刻意如此：使用者打开它，是希望"以后系统界面的过渡都统一"，不是一次性效果。
 */
object SysUiMotion {

    private const val PROP = "persist.mimupro.sysui_motion"

    /** 当前是否开启。读不到按关闭处理（默认关闭，高风险能力不主动开）。 */
    fun isOn(): Boolean = read() == "1"

    /**
     * 读属性。
     *
     * ★ 优先反射 SystemProperties：不需要 root、几十微秒；读不到（个别 ROM 收紧隐藏 API）
     *   才退回 `getprop`，那条路要过一次 su，慢但不依赖反射。
     */
    private fun read(): String = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, PROP, "0") as? String) ?: "0"
    } catch (_: Throwable) {
        Root.prop(PROP, "0")
    }

    /** 写入并读回校验：setprop 失败时命令仍可能返回成功，不能只看返回码。 */
    fun set(on: Boolean): Boolean {
        Root.setProp(PROP, if (on) "1" else "0")
        return isOn() == on
    }

    /**
     * 重启系统界面。
     *
     * 注入只在系统界面启动时装配，改完属性必须让它重启一次才生效。
     * 这里只是"请求重启"——系统会自己把状态栏拉起来，过程中会黑一下，属于正常。
     */
    fun restart() {
        Root.exec(
            "killall com.android.systemui 2>/dev/null || pkill -f com.android.systemui"
        )
    }
}
