import io

def patch(path, pairs):
    s = io.open(path, encoding="utf-8").read()
    for a, b in pairs:
        if a not in s:
            print("MISS %s :: %s" % (path, a[:40].replace("\n", " ")))
            continue
        s = s.replace(a, b, 1)
    io.open(path, "w", encoding="utf-8").write(s)

# 路由 + 标题 + MIMUX 分支
patch("app/src/main/java/com/mimu/ui/pro/ui/AppRoot.kt", [
    ('const val R_SCOPE = "scope"',
     'const val R_SCOPE = "scope"\n\n'
     '/** 楷体下载与保存（2026-12-06）。 */\n'
     'const val R_WENKAI = "wenkai"'),
    ('    R_SCOPE -> "作用域"',
     '    R_SCOPE -> "作用域"\n    R_WENKAI -> "楷体字体"'),
    ('                        R_SCOPE -> ScopeScreen(a)',
     '                        R_WENKAI -> WenKaiScreen(a)\n'
     '                        R_SCOPE -> ScopeScreen(a)'),
])

# 功能清单：放进外观组（字体属于外观）
patch("app/src/main/java/com/mimu/ui/pro/ui/FeatureCatalog.kt", [
    ('            // 2026-12-06：作用域说明（模块要进哪些进程、为什么）',
     '            // 2026-12-06：楷体（霞鹜文楷）的下载与保存\n'
     '            Feature("wenkai", "楷体字体", "霞鹜文楷 · 下载与保存", Icons.Rounded.Build),\n'
     '            // 2026-12-06：作用域说明（模块要进哪些进程、为什么）'),
])

# 两只手表界面
patch("app/src/main/java/com/mimu/ui/pro/ui/wear/WearApp.kt", [
    ('                            r == "scope" -> ScopeScreen(a)',
     '                            r == "wenkai" -> WenKaiScreen(a)\n'
     '                            r == "scope" -> ScopeScreen(a)'),
    ('import com.mimu.ui.pro.ui.ScopeScreen',
     'import com.mimu.ui.pro.ui.ScopeScreen\nimport com.mimu.ui.pro.ui.WenKaiScreen'),
])

patch("app/src/main/java/com/mimu/ui/pro/ui/wear/AiApp.kt", [
    ('                    "scope" -> ScopeScreen(a)',
     '                    "wenkai" -> WenKaiScreen(a)\n'
     '                    "scope" -> ScopeScreen(a)'),
    ('import com.mimu.ui.pro.ui.ScopeScreen',
     'import com.mimu.ui.pro.ui.ScopeScreen\nimport com.mimu.ui.pro.ui.WenKaiScreen'),
])

print("wired")
