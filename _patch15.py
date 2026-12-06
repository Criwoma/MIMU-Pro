import io

p = "app/src/main/java/com/mimu/ui/pro/core/WenKaiFont.kt"
s = io.open(p, encoding="utf-8").read()

old = """    /** 官方发行资产（GitHub Releases 直链，跟随 302 到 objects 域名）。 */
    private const val URL_TTF =
        "https://github.com/lxgw/LxgwWenKai/releases/download/v1.530/LXGWWenKai-Regular.ttf\""""

new = """    /**
     * 下载源，按顺序尝试。
     *
     * ★ 为什么不是只留官方直链：实测直连 GitHub 在这台表上只有几 KB/s，
     *   26 MB 要下近一个半小时；前面两个镜像同一个文件能到几百 KB/s。
     *   镜像都不通了再回官方，慢总比没有强。
     */
    private val URLS = listOf(
        "https://ghfast.top/https://github.com/lxgw/LxgwWenKai/releases/download/v1.530/LXGWWenKai-Regular.ttf",
        "https://gh-proxy.com/https://github.com/lxgw/LxgwWenKai/releases/download/v1.530/LXGWWenKai-Regular.ttf",
        "https://github.com/lxgw/LxgwWenKai/releases/download/v1.530/LXGWWenKai-Regular.ttf"
    )"""

assert old in s
s = s.replace(old, new, 1)

old_dl = """                val conn = (URL(URL_TTF).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "MIMUPro")
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    return@Thread
                }
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                }
                conn.disconnect()"""

new_dl = """                for (url in URLS) {
                    var ok = false
                    try {
                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15_000
                            readTimeout = 30_000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "MIMUPro")
                        }
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.use { input ->
                                tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                            }
                            ok = tmp.length() > MIN_BYTES
                        }
                        conn.disconnect()
                    } catch (_: Throwable) {
                    }
                    if (ok) break
                    tmp.delete()
                }"""

assert old_dl in s
s = s.replace(old_dl, new_dl, 1)

io.open(p, "w", encoding="utf-8").write(s)
print("mirrors added")
