package com.mimu.ui.pro.ui.wear

import com.mimu.ui.pro.MainActivity

/**
 * AiThemeDefault —— AI 版主题的「首次使用默认值」（2026-12-06）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  需求是「AI 版默认浅色，深色仍要能选」，难点在于怎么"改默认"而不是"删选项"
 * ══════════════════════════════════════════════════════════════════════
 *  AI 版的明暗由系统属性 persist.mimupro.ai_light 决定（见 WearUi.kt 的 AiTheme）。
 *  它是**未设置时读作 "0"**，也就是说：
 *      「没设置过」和 「用户明确选了深色」读出来完全一样。
 *
 *  如果直接把读取处的默认值改成 "1"：
 *    · 新装机器确实是浅色了，
 *    · 但老用户里**明确选过深色**的那些人也会被翻成浅色 —— 等于删了选项。
 *  反过来，如果只在"属性缺失"时补一次浅色，就必须能区分"缺失"与"0"，
 *  所以这里用 SystemProperties.get(key, 哨兵) 拿原始值，缺失返回 null。
 *
 *  ★ 为什么还要 SharedPreferences 兜一层：
 *    落属性要 root。没 root 的机器上 setprop 是静默失败的，
 *    下次启动又会判成"没设置过"，于是用户刚选的深色被重置回浅色 ——
 *    这种"设置会自动回滚"的 bug 比默认值本身更让人恼火。
 *    所以把用户想要的那一档同时记进 prefs，属性拿不到时用 prefs 兜底。
 */
internal object AiThemeDefault {

    private const val PROP = "persist.mimupro.ai_light"

    /** 用户想要的那一档（prefs 兜底用）。 */
    private const val KEY_STATE = "ai_light_desired"

    /** 是否已经做过"首次默认"这一步，做过之后不再干预。 */
    private const val KEY_DONE = "ai_light_default_done"

    /** 读属性原始值；从未设置过返回 null —— 这是「首次使用」的唯一判据。 */
    private fun rawProp(): String? = try {
        val c = Class.forName("android.os.SystemProperties")
        val m = c.getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, PROP, "") as? String)?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        // 反射不到就当作"读不到"，交给 prefs 兜底，绝不让主题开关把界面搞崩
        null
    }

    /**
     * 在 AI 版第一帧之前调用一次（见 AiAppRoot 开头）。
     *
     * 必须是**同步、无 su** 的：这里如果去 block 等 root，AI 版第一帧会被拖到几百毫秒后，
     * 表现出来就是"点了 AI 风格之后屏幕先空一下"。
     */
    fun ensureLight(a: MainActivity) {
        val p = a.prefs()
        val want = p.getBoolean(KEY_STATE, true)

        if (p.getBoolean(KEY_DONE, false)) {
            // 已经迁移过：只有在属性没落上（无 root）时，才用 prefs 把用户的选择补回界面
            if (rawProp() == null && AiTheme.light != want) AiTheme.set(want)
            return
        }

        // 首次：属性有值 → 老用户，按他原来的选择建档；属性缺失 → 新装，默认浅色
        val light = when (rawProp()) {
            "1" -> true
            "0" -> false
            else -> true
        }
        p.edit().putBoolean(KEY_DONE, true).putBoolean(KEY_STATE, light).apply()
        // 只在需要变的时候调 set：它内部还会写一次属性（异步、不阻塞）
        if (light != AiTheme.light) AiTheme.set(light)
    }

    /** 用户在界面上改明暗时调用，把选择记下来（下次启动才不会被"默认浅色"盖回去）。 */
    fun remember(a: MainActivity, light: Boolean) {
        a.prefs().edit()
            .putBoolean(KEY_DONE, true)
            .putBoolean(KEY_STATE, light)
            .apply()
    }
}
