package com.mimu.ui.pro.core

import android.content.Context
import android.graphics.Typeface

/**
 * KaiTypeface —— 把系统默认字族换成楷体，让整个应用（含 BasicText）一次生效。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么不是提供 LocalTextStyle
 * ══════════════════════════════════════════════════════════════════════
 *  界面大量用 `BasicText`，它的默认样式是 `TextStyle.Default`。
 *  `LocalTextStyle` 属于 material，foundation 里的 BasicText 读不到它，
 *  所以在根部提供一次并不会改变这些文本 —— 要么逐处改样式（几百处），
 *  要么从更底层把"默认字族"换掉。
 *
 *  这里走后者：把系统默认字族（sans-serif）与 Typeface.DEFAULT 指向楷体文件。
 *  这样所有"没显式指定字体"的文本都会跟着变，一处生效、不可能漏页面。
 *  显式指定了等宽（代码块、日志）的地方不受影响 —— 它们是刻意的。
 *
 * ★ 全程反射 + runCatching：这些字段是系统的私有实现，
 *   某台设备上取不到就静默放弃，退回原来的字体，绝不影响功能。
 */
object KaiTypeface {

    @Volatile private var applied = false

    /** 已成功替换？ */
    fun isApplied(): Boolean = applied

    /**
     * 尝试替换默认字族。字体没就绪时直接返回。
     *
     * ★ 幂等：成功后置位，之后每次调用都直接返回，避免反复改系统表。
     */
    fun apply(ctx: Context) {
        if (applied) return
        val path = WenKaiFont.localPath(ctx) ?: return
        val tf = runCatching { Typeface.createFromFile(path) }.getOrNull() ?: return

        // ① 直接改 Typeface.DEFAULT / DEFAULT_BOLD：最直白的一条路
        runCatching {
            val d = Typeface::class.java.getDeclaredField("DEFAULT").apply { isAccessible = true }
            d.set(null, tf)
            val b = Typeface::class.java.getDeclaredField("DEFAULT_BOLD").apply { isAccessible = true }
            b.set(null, tf)
        }

        // ② 改字体表里 sans-serif 那一族：Typeface.create("sans-serif", style) 走的是它。
        //    这里全部用反射构造 FontFamily —— 它在不同 SDK 上的可见性不一致，
        //    编译期引用会直接报找不到符号；反射拿不到就跳过，由 ① 兜底。
        runCatching {
            val f = Typeface::class.java.getDeclaredField("sSystemFontMap").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val map = f.get(null) as? MutableMap<Any?, Any?> ?: return@runCatching
            val famCls = Class.forName("android.graphics.FontFamily")
            val fam = famCls.getConstructor().newInstance()
            val added = runCatching {
                famCls.getMethod("addFont", String::class.java, Int::class.javaPrimitiveType)
                    .invoke(fam, path, 0) as? Boolean ?: false
            }.getOrDefault(false)
            if (added) {
                val arr = java.lang.reflect.Array.newInstance(famCls, 1)
                java.lang.reflect.Array.set(arr, 0, fam)
                map["sans-serif"] = arr
            }
        }

        applied = true
    }
}
