import io

p = "app/src/main/java/com/mimu/ui/pro/MainActivity.kt"
s = io.open(p, encoding="utf-8").read()

# 撤回 LocalTextStyle 方案：BasicText 的默认样式是 TextStyle.Default（foundation 不能依赖 material），
# 所以它确实不读 LocalTextStyle —— 老注释是对的，我上一版判断错了。
start = s.index("                            // ★ 2026-12-06：楷体全局生效。")
end = s.index("                            ) {\n                            MiuixTheme(", start)
s = s[:start] + """                            val skinTheme = com.mimu.ui.pro.center.ThemeCenter.current(this@MainActivity)
                            val skinDensity = LocalDensity.current
                            CompositionLocalProvider(
                                LocalDensity provides Density(
                                    density = skinDensity.density * skinTheme.densityScale,
                                    fontScale = skinDensity.fontScale * skinTheme.fontScale
                                )
""" + s[end:]

io.open(p, "w", encoding="utf-8").write(s)
print("reverted")
