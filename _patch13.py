import io

p = "app/src/main/java/com/mimu/ui/pro/core/KaiTypeface.kt"
s = io.open(p, encoding="utf-8").read()

old = """        // ② 改字体表里 sans-serif 那一族：Typeface.create("sans-serif", style) 走的是它
        runCatching {
            val f = Typeface::class.java.getDeclaredField("sSystemFontMap").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val map = f.get(null) as? MutableMap<String, Any?> ?: return@runCatching
            val family = android.graphics.FontFamily()
            // addFont(String, int)：API 26+ 才有；8.1 满足。加失败就没得谈，靠①兜底。
            val ok = runCatching { family.addFont(path, 0) }.getOrDefault(false)
            if (ok) {
                map["sans-serif"] = arrayOf(family)
            }
        }"""

new = """        // ② 改字体表里 sans-serif 那一族：Typeface.create("sans-serif", style) 走的是它。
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
        }"""

assert old in s
s = s.replace(old, new, 1)
io.open(p, "w", encoding="utf-8").write(s)
print("fixed reflection")
