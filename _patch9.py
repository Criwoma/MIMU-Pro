import io

def patch(path, pairs):
    s = io.open(path, encoding="utf-8").read()
    for a, b in pairs:
        if a not in s:
            print("MISS %s :: %s" % (path, a[:50].replace("\n", " ")))
            continue
        s = s.replace(a, b, 1)
    io.open(path, "w", encoding="utf-8").write(s)

# 1) 手表版顶栏标题：有楷体就用楷体
patch("app/src/main/java/com/mimu/ui/pro/ui/wear/WearApp.kt", [
    ("        Text(\n            text = title,\n            style = MaterialTheme.typography.title3,",
     "        // 楷体：下载好就用它（标题是唯一值得换字体的地方，正文用 BasicText 逐处改不划算）\n"
     "        val kai = com.mimu.ui.pro.core.WenKaiFont.familyOrNull(\n"
     "            androidx.compose.ui.platform.LocalContext.current\n"
     "        )\n"
     "        Text(\n            text = title,\n"
     "            style = kai?.let { MaterialTheme.typography.title3.copy(fontFamily = it) }\n"
     "                ?: MaterialTheme.typography.title3,"),
])

# 2) AI 版顶栏标题
patch("app/src/main/java/com/mimu/ui/pro/ui/wear/WearUi.kt", [
    ("        BasicText(\n            text = title,\n            modifier = Modifier\n                .align(Alignment.Center)\n                .padding(horizontal = 44.dp),",
     "        val kai = com.mimu.ui.pro.core.WenKaiFont.familyOrNull(\n"
     "            androidx.compose.ui.platform.LocalContext.current\n"
     "        )\n"
     "        BasicText(\n            text = title,\n            modifier = Modifier\n                .align(Alignment.Center)\n                .padding(horizontal = 44.dp),"),
    ("            style = if (onBack == null) {\n                T_TITLE.copy(fontSize = 22.sp, textAlign = TextAlign.Center)\n            } else {\n                T_HEAD.copy(textAlign = TextAlign.Center)\n            },",
     "            style = (if (onBack == null) {\n"
     "                T_TITLE.copy(fontSize = 22.sp, textAlign = TextAlign.Center)\n"
     "            } else {\n"
     "                T_HEAD.copy(textAlign = TextAlign.Center)\n"
     "            }).let { st -> kai?.let { st.copy(fontFamily = it) } ?: st },"),
])

# 3) MainActivity：联网时静默下载一份
patch("app/src/main/java/com/mimu/ui/pro/MainActivity.kt", [
    ("        super.onCreate(savedInstanceState)",
     "        super.onCreate(savedInstanceState)\n"
     "        // 楷体：联网时在后台下一份（已存在就跳过）；下不到不影响任何功能\n"
     "        com.mimu.ui.pro.core.WenKaiFont.ensure(this)"),
])

print("done")
