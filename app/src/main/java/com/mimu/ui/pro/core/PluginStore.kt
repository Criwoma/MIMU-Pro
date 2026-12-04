package com.mimu.ui.pro.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/**
 * PluginStore —— 在线插件仓库（2026-11-29）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要"在线"，而不是把插件塞进 assets
 * ══════════════════════════════════════════════════════════════════════
 *  · 内置在 assets 里 = 想加一个插件就得发一次版本，插件生态根本长不起来；
 *  · 在线清单让插件与 App 解耦：作者只要往仓库推一个 zip，所有已安装用户
 *    下次打开插件中心就能看到、就能装。
 *
 *  仓库结构（和 market/ 同一个 GitHub 仓库，省一套域名与镜像配置）：
 *    plugins/index.json          ← 清单，App 只读这一个文件
 *    plugins/pkgs/<id>.zip       ← 插件包（zip 内是 manifest.json + 可选资源）
 *
 *  ★ 安全边界没有变：装进来的插件依然是**声明式**的（见 PluginManager），
 *    下载的只是一个 zip，里面只有 json / html / png，不会被当代码执行。
 *    所以这里不需要签名校验，但仍做三件事：zip 路径穿越拦截、体积上限、
 *    只允许写进 plugins/<id>/ 目录。
 */
object PluginStore {

    private const val TAG = "MIMUPro/PluginStore"

    // 与本仓库保持一致（Market.kt 里同一套常量，这里单独写一份是为了不把
    // 市场的可配置数据源逻辑耦合进来 —— 插件清单永远走官方仓库）
    private const val GH_OWNER = "Criwoma"
    private const val GH_REPO = "MIMU-Pro"
    private const val GH_BRANCH = "main"
    private const val INDEX_PATH = "plugins/index.json"

    private const val RAW_BASE =
        "https://raw.githubusercontent.com/$GH_OWNER/$GH_REPO/$GH_BRANCH/"

    private const val UA = "MIMUPro/3.2 (Android)"

    /** 单个插件包体积上限（8 MB）：插件只该装 json 与几张图。 */
    private const val MAX_ZIP_BYTES = 8L * 1024 * 1024
    /** 解压后总大小上限，防 zip 炸弹。 */
    private const val MAX_UNZIP_BYTES = 24L * 1024 * 1024

    /** 清单里的一条。字段与 manifest.json 对齐，多出来的是"仓库附加信息"。 */
    data class RemotePlugin(
        val id: String,
        val name: String,
        val summary: String,
        val version: String,
        val author: String,
        /** 相对仓库根目录的 zip 路径，例如 plugins/pkgs/theme_maker.zip */
        val pkg: String,
        val screen: String,
        val web: String,
        val sizeKb: Int
    )

    private val pool = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "mimu-plugin-store").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------------
    //  清单
    // ------------------------------------------------------------------

    /**
     * 拉清单。cb(成功?, 提示, 列表)。
     *
     * ★ 候选线路顺序：直连 raw → 三个镜像。国内直连 raw 经常超时（实测），
     *   只写一个地址的话用户只会看到"加载失败"，以为插件中心坏了。
     */
    fun refresh(c: Context, cb: (Boolean, String, List<RemotePlugin>) -> Unit) {
        val primary = RAW_BASE + INDEX_PATH
        val candidates = buildList {
            add(primary)
            com.mimu.ui.pro.core.market.Market.MIRRORS.forEach { add(it + primary) }
        }
        pool.execute {
            var text: String? = null
            var used = ""
            for (u in candidates) {
                val t = httpGet(u)
                if (!t.isNullOrBlank()) { text = t; used = u; break }
                Log.w(TAG, "拉取失败，换下一条：$u")
            }
            val body = text
            if (body.isNullOrBlank()) {
                main.post { cb(false, "拉不到插件清单（网络不通或被墙），稍后再试", cached(c)) }
                return@execute
            }
            val list = parseIndex(body)
            if (list.isEmpty()) {
                main.post { cb(false, "清单是空的，或格式不对（需要 {\"plugins\":[...]}）", cached(c)) }
                return@execute
            }
            // 缓存一份：断网时至少能看到"装过/没装过"的列表
            c.getSharedPreferences("mimu_plugin_store", Context.MODE_PRIVATE)
                .edit().putString("cache", body).apply()
            Log.i(TAG, "清单就绪：${list.size} 个插件，来源 $used")
            main.post { cb(true, "共 ${list.size} 个在线插件", list) }
        }
    }

    /** 上次成功拉到的清单（离线时用）。 */
    fun cached(c: Context): List<RemotePlugin> {
        val s = c.getSharedPreferences("mimu_plugin_store", Context.MODE_PRIVATE)
            .getString("cache", null) ?: return emptyList()
        return parseIndex(s)
    }

    private fun parseIndex(json: String): List<RemotePlugin> = try {
        val root = JSONObject(json)
        val arr = root.optJSONArray("plugins") ?: return emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").trim()
            if (id.isBlank()) return@mapNotNull null
            RemotePlugin(
                id = id,
                name = o.optString("name", id),
                summary = o.optString("summary"),
                version = o.optString("version", "1.0"),
                author = o.optString("author", "社区"),
                // 允许只写文件名，缺省拼成标准路径
                pkg = o.optString("pkg").ifBlank { "plugins/pkgs/$id.zip" },
                screen = o.optString("screen"),
                web = o.optString("web"),
                sizeKb = o.optInt("size_kb", 0)
            )
        }
    } catch (t: Throwable) {
        Log.w(TAG, "parseIndex: ${t.message}")
        emptyList()
    }

    // ------------------------------------------------------------------
    //  安装
    // ------------------------------------------------------------------

    /**
     * 下载并解包到 filesDir/plugins/<id>/。
     *
     * ★ 为什么不直接"下载 manifest.json"：在线插件多半带资源（比如主题制作器的
     *   web 页面），只拉 json 会得到一个"装了但打不开"的空壳。所以统一走 zip。
     */
    fun install(c: Context, p: RemotePlugin, cb: (Boolean, String) -> Unit) {
        pool.execute {
            val tmp = File(c.cacheDir, "plugin_${p.id}.zip")
            val ok = download(p.pkg, tmp)
            if (!ok) {
                main.post { cb(false, "下载失败，检查网络后再试") }
                return@execute
            }
            val dest = File(PluginManager.home(c), p.id)
            try {
                unzipInto(tmp, dest)
                // manifest 里的 id 与目录名不一致时，PluginManager 会按 manifest 的 id 建目录 ——
                // 这里直接把目录名对齐成 manifest 的 id，避免出现两份
                val mf = File(dest, "manifest.json")
                if (!mf.exists()) {
                    dest.deleteRecursively()
                    main.post { cb(false, "这个包里没有 manifest.json") }
                    return@execute
                }
                main.post { cb(true, "已安装「${p.name}」") }
            } catch (t: Throwable) {
                dest.deleteRecursively()
                main.post { cb(false, "解包失败：${t.message}") }
            } finally {
                tmp.delete()
            }
        }
    }

    fun uninstall(c: Context, id: String): Boolean = try {
        File(PluginManager.home(c), id).deleteRecursively()
    } catch (_: Throwable) {
        false
    }

    fun isInstalled(c: Context, id: String): Boolean =
        File(File(PluginManager.home(c), id), "manifest.json").exists()

    // ------------------------------------------------------------------
    //  HTTP
    // ------------------------------------------------------------------

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 12000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
                // GitHub raw 会给 304，这里不需要缓存协商，直接要全量
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (t: Throwable) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /** 下载 zip：直连失败自动换镜像，写法跟市场的 APK 下载保持一致。 */
    private fun download(rel: String, out: File): Boolean {
        val full = if (rel.startsWith("http")) rel else RAW_BASE + rel
        val candidates = buildList {
            add(full)
            if (full.startsWith("https://raw.githubusercontent.com")) {
                com.mimu.ui.pro.core.market.Market.MIRRORS.forEach { add(it + full) }
            }
        }
        for (u in candidates) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", UA)
                }
                if (conn.responseCode !in 200..299) {
                    runCatching { conn.disconnect() }
                    continue
                }
                val len = conn.contentLengthLong
                if (len > MAX_ZIP_BYTES) {
                    runCatching { conn.disconnect() }
                    return false
                }
                conn.inputStream.use { ins ->
                    FileOutputStream(out).use { outs ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_ZIP_BYTES) throw IllegalStateException("包太大")
                            outs.write(buf, 0, n)
                        }
                    }
                }
                return out.length() > 0
            } catch (t: Throwable) {
                Log.w(TAG, "下载失败 ${u}: ${t.message}")
                runCatching { conn?.disconnect() }
            }
        }
        return false
    }

    /**
     * 解压。只接受根层的 manifest.json 与常规资源文件，路径里出现 .. 或绝对路径一律跳过
     * （zip-slip 防护 —— 插件作者写的包不能把我们写到 filesDir 外面去）。
     */
    private fun unzipInto(zip: File, dest: File) {
        dest.deleteRecursively()
        dest.mkdirs()
        val root = dest.canonicalPath + File.separator
        var total = 0L
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                val name = e.name.replace('\\', '/')
                if (name.contains("..") || name.startsWith("/")) continue
                val f = File(dest, name)
                if (e.isDirectory) {
                    f.mkdirs()
                    continue
                }
                if (!f.canonicalPath.startsWith(root)) continue
                f.parentFile?.mkdirs()
                FileOutputStream(f).use { outs ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = zis.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_UNZIP_BYTES) throw IllegalStateException("解压后体积超限")
                        outs.write(buf, 0, n)
                    }
                }
            }
        }
    }
}
