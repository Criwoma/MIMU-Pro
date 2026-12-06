import io

p = "app/src/main/java/com/mimu/ui/pro/core/WenKaiFont.kt"
s = io.open(p, encoding="utf-8").read()

anchor = """    /**
     * 联网时静默下载（幂等，可重复调用）。"""

add = """    /**
     * 从下载目录导入一份字体（已存在就跳过联网下载）。
     *
     * ★ 为什么要这条路：直连 GitHub 在这类设备上只有几 KB/s，
     *   26 MB 能下很久。把文件放进 下载/ 再打开应用，一秒就能用上；
     *   也顺带支持"自己换一份字重"的用法。
     *
     * 选这个文件名是为了和「保存到本地」产出的名字对齐：
     * 从本机导出一份、换台设备再导入，名字不用改。
     */
    private fun importFromDownloads(ctx: Context): Boolean {
        return runCatching {
            val pub = java.io.File(
                android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                ),
                "LXGWWenKai-Regular.ttf"
            )
            if (!pub.exists() || pub.length() <= MIN_BYTES) return false
            val dst = file(ctx)
            dst.parentFile?.mkdirs()
            pub.copyTo(dst, overwrite = true)
            cached = null
            true
        }.getOrDefault(false)
    }

    /**
     * 联网时静默下载（幂等，可重复调用）。"""

assert anchor in s
s = s.replace(anchor, add, 1)

# ensure() 开头先尝试本地导入
s = s.replace(
    "    fun ensure(ctx: Context) {\n        if (ready(ctx) || downloading) return",
    "    fun ensure(ctx: Context) {\n        if (ready(ctx) || downloading) return\n"
    "        // 本地已有现成的就先用本地，省掉一次几十兆的下载\n"
    "        if (importFromDownloads(ctx)) return",
    1,
)

io.open(p, "w", encoding="utf-8").write(s)
print("import path added")
