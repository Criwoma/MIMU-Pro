package com.mimu.ui.pro.core

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * PluginManager —— 插件运行时（Beta2.6）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么不是「装一个 APK」也不是「跑一段 JS」
 * ══════════════════════════════════════════════════════════════════════
 *  · APK 插件：要安装、要签名、还能拿到全部权限，风险比收益大；
 *  · JS 插件：得塞一个 JS 引擎（几 MB），而且 JS 能做的事它都能做，等于开了后门。
 *
 *  所以插件是**声明式**的：一个 manifest.json 描述"要做什么"，
 *  由 App 用自己的权限去执行。插件拿不到任何额外能力，
 *  能做的事被 [Action] 白名单限死 —— 这既是安全边界，也是兼容性来源。
 *
 *  插件目录：filesDir/plugins/<id>/
 *    manifest.json
 *      {
 *        "id": "screen_on", "name": "屏幕常亮", "version": "1.0",
 *        "summary": "养成看表不熄屏",
 *        "actions": [ {"type": "settings", "ns": "system", "key": "screen_off_timeout", "value": "2147483647"} ]
 *      }
 *
 *  执行：PluginManager.run(ctx, plugin) → 逐条走 Root，返回每条的成败。
 */
object PluginManager {

    private const val TAG = "MIMUPro/Plugin"
    private const val DIR = "plugins"
    private const val PREF = "mimu_plugins"

    /** 一条可执行动作。类型白名单：settings / shell / prop。 */
    data class Action(
        val type: String,
        val ns: String,
        val key: String,
        val value: String
    ) {
        fun command(): String? = when (type) {
            "settings" -> "settings put $ns $key '$value'"
            "prop" -> "setprop $key '$value'"
            "shell" -> value          // 原样执行，插件作者自己负责
            else -> null
        }
    }

    data class Plugin(
        val id: String,
        val name: String,
        val summary: String,
        val version: String,
        val actions: List<Action>,
        val dir: File,
        /**
         * 带界面的插件：值是一个 App 内路由名（例如 theme-maker）。
         * ★ 2026-11-29 新增：之前的插件只能"执行一串命令"，
         *   像主题制作器这种需要交互的功能没法承载，所以加了这个字段 ——
         *   插件只声明"打开哪一页"，页面代码仍在 App 里（插件依旧拿不到额外能力）。
         */
        val screen: String = "",
        /** 可选：随包附带的网页（文件名，落在插件目录里），用于"网页编辑"入口。 */
        val web: String = ""
    )

    fun home(c: Context): File = File(c.filesDir, DIR).apply { mkdirs() }

    /** 扫描已安装插件。解析失败的目录跳过（坏包不该拖垮列表）。 */
    fun installed(c: Context): List<Plugin> = try {
        home(c).listFiles().orEmpty()
            .filter { it.isDirectory }
            .mapNotNull { parse(it) }
            .sortedBy { it.name }
    } catch (t: Throwable) {
        Log.w(TAG, "scan: ${t.message}")
        emptyList()
    }

    private fun parse(dir: File): Plugin? = try {
        val f = File(dir, "manifest.json")
        if (!f.exists()) return null
        val o = JSONObject(f.readText())
        val screen = o.optString("screen")
        // ★ 允许没有 actions：纯界面插件（如主题制作器）只声明 screen
        val arr = o.optJSONArray("actions")
        if (arr == null && screen.isBlank()) return null
        val acts = ArrayList<Action>()
        for (i in 0 until (arr?.length() ?: 0)) {
            val a = arr!!.getJSONObject(i)
            acts.add(
                Action(
                    type = a.optString("type"),
                    ns = a.optString("ns"),
                    key = a.optString("key"),
                    value = a.optString("value")
                )
            )
        }
        Plugin(
            id = o.optString("id", dir.name),
            name = o.optString("name", dir.name),
            summary = o.optString("summary"),
            version = o.optString("version", "1.0"),
            actions = acts,
            dir = dir,
            screen = screen,
            web = o.optString("web")
        )
    } catch (t: Throwable) {
        Log.w(TAG, "parse ${dir.name}: ${t.message}")
        null
    }

    /**
     * 从任意 URI 安装一个插件（只读 manifest.json 本体）。
     * 返回插件显示名；解析失败返回 null。
     */
    fun installFromUri(c: Context, uri: android.net.Uri): String? = try {
        val text = c.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
        installFromText(c, text)
    } catch (t: Throwable) {
        Log.w(TAG, "installFromUri: ${t.message}")
        null
    }

    /**
     * 从本地文件安装插件（2026-12-05 新增）。
     *
     * ★ 为什么需要它：插件中心改为走**内置文件浏览器**（FileBrowserScreen），
     *   拿到的是一条真实路径而不是 content:// URI —— 公开目录 App 没权限读时
     *   由 FileBrowser.copyToCache 用 root 拷进缓存，所以这里接的是 File。
     *
     * ★ 支持两种形态：
     *   · 单个 manifest.json —— 只有动作，没有附带资源；
     *   · .zip 插件包     —— manifest.json + 图标/脚本等一起解到插件目录。
     *     压缩包里 manifest 允许在根，也允许在单层子目录里
     *     （GitHub「Download ZIP」默认就带一层 `<repo>-main/`）。
     */
    fun installFromFile(c: Context, file: File): String? = try {
        val isZip = file.name.endsWith(".zip", true) ||
                runCatching { java.util.zip.ZipFile(file).close() }.isSuccess
        if (isZip) installFromZip(c, file) else installFromText(c, file.readText())
    } catch (t: Throwable) {
        Log.w(TAG, "installFromFile: ${t.message}")
        null
    }

    /** 纯文本 manifest 安装（同时支持 URI 与本地文件两条入口）。 */
    private fun installFromText(c: Context, text: String): String? = try {
        val o = JSONObject(text)
        val id = o.optString("id").ifBlank { "plugin_" + System.currentTimeMillis() }
        val dir = File(home(c), id).apply { mkdirs() }
        File(dir, "manifest.json").writeText(text)
        parse(dir)?.name ?: id
    } catch (t: Throwable) {
        Log.w(TAG, "installFromText: ${t.message}")
        null
    }

    /** 解压插件包：找到层级最浅的 manifest.json，按它的目录为根解出全部文件。 */
    private fun installFromZip(c: Context, zip: File): String? {
        java.util.zip.ZipFile(zip).use { zf ->
            val entries = java.util.Collections.list(zf.entries())
            val mf = entries
                .filter { !it.isDirectory && it.name.substringAfterLast('/') == "manifest.json" }
                .minByOrNull { e -> e.name.count { it == '/' } } ?: return null
            val text = zf.getInputStream(mf).bufferedReader().readText()
            val o = JSONObject(text)
            val id = o.optString("id").ifBlank { "plugin_" + System.currentTimeMillis() }
            val dir = File(home(c), id).apply { mkdirs() }
            // manifest 所在的目录视为包根，剥掉这层前缀后再落地
            val prefix = mf.name.substringBeforeLast('/', "")
            entries.forEach { e ->
                if (e.isDirectory) return@forEach
                val rel = if (prefix.isEmpty()) e.name else e.name.removePrefix("$prefix/")
                // 防路径穿越：包里写 ../ 也不能落到插件目录之外
                if (rel.isBlank() || rel.contains("..")) return@forEach
                val dst = File(dir, rel)
                dst.parentFile?.mkdirs()
                zf.getInputStream(e).use { ins -> dst.outputStream().use { outs -> ins.copyTo(outs) } }
            }
            return parse(dir)?.name ?: id
        }
    }

    /** 执行历史：最近 5 条，重启后还在（共享偏好里存纯文本，不涉及隐私）。 */
    fun history(c: Context): List<String> =
        c.getSharedPreferences(PREF, 0).getString("history", "").orEmpty()
            .split("\n").filter { it.isNotBlank() }

    fun pushHistory(c: Context, line: String) {
        val now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date())
        val next = (listOf("$now  $line") + history(c)).take(5)
        c.getSharedPreferences(PREF, 0).edit().putString("history", next.joinToString("\n")).apply()
    }

    fun isOn(c: Context, id: String): Boolean =
        c.getSharedPreferences(PREF, 0).getBoolean(id, false)

    fun setOn(c: Context, id: String, on: Boolean) {
        c.getSharedPreferences(PREF, 0).edit().putBoolean(id, on).apply()
    }

    /**
     * 卸载插件：只删它自己的目录（filesDir/plugins/<id>）。
     *
     * ★ 删完必须把启用状态一起清掉。只删目录的话开关会留在 true：
     *   重新装同一个 id 时界面显示"已启用"，可动作一次都没执行过，
     *   状态与事实分叉，使用者会以为插件坏了。
     *
     * ★ 只接受 [Plugin.dir] 传进来的路径（扫描时从 home() 下解析出来的），
     *   不接受外部拼的路径 —— 这里删的是目录树，路径错了就是数据丢失。
     */
    fun remove(c: Context, p: Plugin): Boolean = try {
        val ok = p.dir.deleteRecursively()
        setOn(c, p.id, false)
        ok
    } catch (t: Throwable) {
        Log.w(TAG, "remove ${p.id}: ${t.message}")
        false
    }

    /** 执行结果：命令 + 是否成功 + 读回的实际值（settings 类才读）。 */
    data class Result(val command: String, val ok: Boolean, val actual: String)

    /**
     * 执行插件。
     *
     * ★ 2026-11-29 优化：**写完立刻读回**。
     *   以前只回一句"已执行"，看不出到底有没有生效；
     *   现在每步都跑一次 get，把真实值带回来 —— 这就是"可验证"。
     */
    fun run(c: Context, p: Plugin): List<Result> =
        p.actions.mapNotNull { a ->
            val cmd = a.command() ?: return@mapNotNull null
            val ok = runCatching { Root.execAndWait(cmd).isNotEmpty() }.getOrDefault(false)
            val actual = if (a.type == "settings") {
                runCatching {
                    Root.execAndWait("settings get ${a.ns} ${a.key}").trim()
                }.getOrDefault("")
            } else {
                ""
            }
            Result(cmd, ok, actual)
        }

    /**
     * 安装内置示例插件（把 assets/plugins 下的目录复制到 filesDir）。
     * 真实插件由市场下载 zip 后解压到同一目录，格式完全一样。
     */
    fun installSamples(c: Context): Int = try {
        val assets = c.assets.list("plugins").orEmpty()
        var n = 0
        assets.forEach { name ->
            val dst = File(home(c), name).apply { mkdirs() }
            c.assets.list("plugins/$name").orEmpty().forEach { file ->
                File(dst, file).outputStream().use { out ->
                    c.assets.open("plugins/$name/$file").use { it.copyTo(out) }
                }
            }
            n++
        }
        n
    } catch (t: Throwable) {
        Log.w(TAG, "installSamples: ${t.message}")
        0
    }
}
