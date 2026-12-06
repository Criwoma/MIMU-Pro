package com.mimu.ui.pro.core

/**
 * WalkSteps —— 计步步数改写（实验）的开关与状态。
 *
 * ★ 状态只存在系统属性里：真正执行改写的是计步应用进程内的注入代码，
 *   它读不到本应用的私有偏好；属性是两边唯一能共享的一份。
 *
 * ★ persist.* 前缀：设一次以后一直有效，直到主动关掉 ——
 *   这个功能本来就是"我想让它显示成多少"，不是一次性演示。
 */
object WalkSteps {

    private const val PROP = "persist.mimupro.walk_steps"

    /** 当前设定的步数；0 表示关闭。 */
    fun current(): Int = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        ((m.invoke(null, PROP, "0") as? String) ?: "0").toIntOrNull() ?: 0
    } catch (_: Throwable) {
        Root.prop(PROP, "0").toIntOrNull() ?: 0
    }

    /** 设定目标步数；[steps] <= 0 即关闭。 */
    fun set(steps: Int) {
        val v = if (steps <= 0) "0" else steps.toString()
        Root.setProp(PROP, v)
    }
}
