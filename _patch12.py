import io

def patch(path, pairs):
    s = io.open(path, encoding="utf-8").read()
    for a, b in pairs:
        if a not in s:
            print("MISS %s :: %s" % (path, a[:40].replace("\n", " ")))
            continue
        s = s.replace(a, b, 1)
    io.open(path, "w", encoding="utf-8").write(s)

# 1) 下载成功后立刻应用全局字体
patch("app/src/main/java/com/mimu/ui/pro/core/WenKaiFont.kt", [
    ("                if (tmp.length() > MIN_BYTES) {\n"
     "                    // 先写临时文件再改名：中途断网不会留下一个\"看起来存在\"的半截字体\n"
     "                    if (file(ctx).exists()) file(ctx).delete()\n"
     "                    tmp.renameTo(file(ctx))\n"
     "                    cached = null",
     "                if (tmp.length() > MIN_BYTES) {\n"
     "                    // 先写临时文件再改名：中途断网不会留下一个\"看起来存在\"的半截字体\n"
     "                    if (file(ctx).exists()) file(ctx).delete()\n"
     "                    tmp.renameTo(file(ctx))\n"
     "                    cached = null\n"
     "                    // 下好就立刻换成全局字族，不用等下次启动\n"
     "                    KaiTypeface.apply(ctx)"),
])

# 2) 启动时：已存在就应用；不存在就下载
patch("app/src/main/java/com/mimu/ui/pro/MainActivity.kt", [
    ("        // 楷体：联网时在后台下一份（已存在就跳过）；下不到不影响任何功能\n"
     "        com.mimu.ui.pro.core.WenKaiFont.ensure(this)",
     "        // 楷体：已下好就换上全局字族；没有就在后台下一份（下不到不影响任何功能）\n"
     "        com.mimu.ui.pro.core.WenKaiFont.ensure(this)\n"
     "        com.mimu.ui.pro.core.KaiTypeface.apply(this)"),
])

# 3) 版本号两端统一：35（本地不再抬号）
patch("app/build.gradle.kts", [
    ("        versionCode = 323", "        versionCode = 35"),
])

print("done")
