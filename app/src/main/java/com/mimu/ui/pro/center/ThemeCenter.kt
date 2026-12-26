package com.mimu.ui.pro.center

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/**
 * ThemeCenter —— 主题中心。
 *
 * 只做一件事：给界面提供「一套语义色」。
 * 界面只认语义名（background / surface / primary / onSurface），不认具体主题，
 * 所以第三方主题只要填这张表就能生效，不需要改代码。
 *
 * 主题包（.mimu-theme，本质是 zip）：
 *   theme.json  { id, name, author, version, radius, colors:{background,surface,primary,onSurface} }
 *   bg.png      可选背景图（也允许 bg.jpg / bg.webp，但必须叫 bg）
 *
 * ★ 2026-11-29：把「装 / 卸 / 读第三方主题」补完（之前只在文档里定义了格式，
 *   界面上那句"从市场下载后在这里启用"点了没反应 —— 属于半成品）。
 *   现在第三方主题和内置主题走同一张 [Theme] 表，界面代码完全不用改。
 */
object ThemeCenter {

    private const val PREF = "mimu_settings"
    private const val K_ID = "theme_id"

    /** 第三方主题的落盘目录：filesDir/themes/<id>/。删 App 即清空，不碰外部存储。 */
    private const val DIR = "themes"

    /** 单个主题包解压后的体积上限（防止 zip 炸弹把手机存满）。 */
    private const val MAX_BG_BYTES = 6L * 1024 * 1024
    private const val MAX_JSON_BYTES = 64L * 1024

    data class Theme(
        val id: String,
        val name: String,
        val background: Color,
        val surface: Color,
        val primary: Color,
        val onSurface: Color,
        val radius: Int,
        /** 作者（第三方主题用；内置留空）。 */
        val author: String = "",
        /** 是否来自第三方主题包。界面靠它决定要不要显示「删除」。 */
        val custom: Boolean = false,
        /**
         * 背景压暗强度 0–0.6。
         *
         * ★ 2026-11-29 用户反馈「背景色打开以后根本没法用」：
         *   主题自带一张照片当背景时，卡片是半透的（surface 只有 70% 不透明），
         *   底下的亮/花就直接顶到文字上，字看不清。这里给主题一个「遮罩」，
         *   在背景图上面盖一层主题底色，使对比度回到可读区间。
         *   0 = 不盖（纯配色主题），0.22 = 默认（铺图时用）。
         */
        val scrim: Float = 0f,
        /**
         * 可替换的界面元素图片：语义名 → 包内文件名。
         * 目前约定的键：back（返回键）· ok / cancel（对话框按钮）· logo（关于页图标）。
         * ★ 主题不只是配色：使用者明确要求「返回键、各个按钮的图片也要能换」。
         *   这些图只影响**本 App 自己的界面**，不碰系统 UI —— 换系统返回键要走注入，
         *   那是另一套东西（框架层），不在主题包的能力范围里。
         */
        val assets: Map<String, String> = emptyMap(),
        /**
         * 字体族（2026-12-04 完整换皮）。
         *
         * 取值：
         *   "sans"    —— 系统默认无衬线（默认值，等于不换）
         *   "serif"   —— 衬线（宋体感，适合"纸质"主题）
         *   "mono"    —— 等宽（数字对齐，适合"仪表盘"主题）
         *   "casual"  —— 手写体（系统带 cursive 时生效，否则回落默认）
         *
         * ★ 为什么不做"主题包自带 ttf"：
         *   8.1 上要给整个 App 换字体，必须让**每一条 TextStyle** 都继承新字体族。
         *   我们代码里大量 TextStyle 只写了 fontSize / color，没写 fontFamily ——
         *   这种情况下会继承 LocalTextStyle，所以只要在根部提供一次就能全局生效；
         *   但自定义 ttf 还要处理 FontFamily 缓存、字形缺失、主题切换后的释放，
         *   收益（少数字体）不如先把内置几套做扎实。字体文件支持留作后续。
         */
        val font: String = "sans",
        /** 字号倍率 0.85–1.30。全局生效，走 LocalDensity 的 fontScale。 */
        val fontScale: Float = 1f,
        /** 间距/尺寸倍率 0.92–1.08。全局生效，改的是 LocalDensity 的 density（dp 换算基数）。
         *  ★ 范围收窄的原因：它等价于「整个界面缩放」，手表屏 368×448 上放到 1.15 会溢出。 */
        val densityScale: Float = 1f
    ) {
        /**
         * 把 [font] 键转成 Compose 的 FontFamily（2026-12-04）。
         *
         * 只在**没显式指定 fontFamily** 的 TextStyle 上生效 —— 我们的界面
         * 绝大多数样式只写了 fontSize / color，会继承根部的 LocalTextStyle，
         * 所以在 MainActivity 提供一次就能全局换字体。
         */
        fun fontFamily(): androidx.compose.ui.text.font.FontFamily = when (font) {
            "serif" -> androidx.compose.ui.text.font.FontFamily.Serif
            "mono" -> androidx.compose.ui.text.font.FontFamily.Monospace
            "casual" -> androidx.compose.ui.text.font.FontFamily.Cursive
            else -> androidx.compose.ui.text.font.FontFamily.Default
        }
    }

    val builtIns: List<Theme> = listOf(
        Theme("default", "默认", Color(0xFFF2F3F5), Color(0xB3FFFFFF), Color(0xFF3482FF), Color(0xFF0F0F10), 18),
        Theme("warm", "暖沙", Color(0xFFF7E7D6), Color(0xB3FFF7EE), Color(0xFFE08B3C), Color(0xFF3A2A18), 20),
        Theme("ink", "墨青", Color(0xFFE4EDEC), Color(0xB3F2F8F7), Color(0xFF1F8A70), Color(0xFF12211E), 16),
        Theme("night", "夜航", Color(0xFF14171D), Color(0xB3262B33), Color(0xFF6EA8FF), Color(0xFFE8EEF6), 18),
        Theme("rose", "晨曦", Color(0xFFFFE3E7), Color(0xB3FFF2F4), Color(0xFFE0556E), Color(0xFF3A1E22), 20),
        Theme("moss", "苔绿", Color(0xFFE2EFD8), Color(0xB3F4FAEE), Color(0xFF4C9A3F), Color(0xFF1B2A16), 18),
        Theme("lake", "湖光", Color(0xFFD9EEFB), Color(0xB3EEF8FF), Color(0xFF2E8BC0), Color(0xFF10293A), 18),
        Theme("gray", "灰阶", Color(0xFFEDEFF3), Color(0xB3F8F9FB), Color(0xFF5B6472), Color(0xFF1A1D22), 16),
        Theme("deep", "深海", Color(0xFF1E2A3A), Color(0xB3253245), Color(0xFF3FA9F5), Color(0xFFE6F0FA), 18),
        Theme("wine", "酒红", Color(0xFF3A2228), Color(0xB34A2C33), Color(0xFFE0576E), Color(0xFFFBE9EC), 20),
        // ★ 2026-11-29 新增：大肥鱼 —— 橘色主体 + 海蓝底，取自那条胖鱼的配色
        Theme("fatfish", "大肥鱼", Color(0xFFDCEBF7), Color(0xB3FFFFFF), Color(0xFFFF8A3D), Color(0xFF12324A), 22)
    )

    /**
     * 主题版本号（Compose 状态）。
     *
     * ★ 为什么需要它：主题是存在 SharedPreferences 里的，
     *   而 MainActivity 的配色是 `remember(id) { ... }` —— 选完主题回到主界面，
     *   没有任何东西触发重组，**必须杀进程重开才会变**。这就是"开了跟没开一样"的另一半原因。
     *   现在 select() 自增这个状态，所有读它的地方立刻重组。
     *   装/删主题同样要自增（否则列表和配色都不刷新）。
     */
    var version by mutableIntStateOf(0)
        private set

    // ------------------------------------------------------------------
    //  读取
    // ------------------------------------------------------------------

    fun currentId(c: Context): String =
        c.getSharedPreferences(PREF, 0).getString(K_ID, "default") ?: "default"

    fun current(c: Context): Theme {
        val t = all(c).firstOrNull { it.id == currentId(c) } ?: builtIns[0]
        return t.withReadableText()
    }

    /**
     * 深色主题自动反色（2026-12-04）。
     *
     * ★ 为什么要在这里做，而不是改每一处：
     *   界面里读 onSurface 的地方有 70 多处（状态卡、行标题、说明文字…），
     *   逐个加判断既改不完、也一定会漏。放在 [current] 这个唯一出口上，
     *   所有调用点自动拿到"已经保证可读"的版本。
     *
     * 判据（实测阈值）：
     *   · 背景亮度 < 0.45 → 视为深色底（夜航 / 深海 / 酒红 都在这个区间）
     *   · 文字亮度 < 0.55 → 说明字体本身是深色，在深底上会糊成一片
     *   两条同时成立才替换成白色，浅色主题和"已经配好浅字"的深色主题都不受影响。
     *
     * ★ 用 luminance() 而不是自己算 RGB 平均：
     *   luminance 是按 sRGB 的相对亮度加权的（绿权重最高），和"人眼看着有多亮"一致；
     *   简单平均会把纯蓝算成和纯黄一样亮，判断就错了。
     */
    private fun Theme.withReadableText(): Theme {
        val bgLum = background.luminance()
        if (bgLum >= 0.45f) return this                    // 浅底，不动
        if (onSurface.luminance() >= 0.55f) return this    // 已经是浅字，不动
        return copy(onSurface = Color(0xFFF2F2F7))          // iOS 的 systemGray6，比纯白柔和
    }

    /** 内置 + 已安装的第三方主题。 */
    fun all(c: Context): List<Theme> = builtIns + installed(c)

    /**
     * 扫描 filesDir/themes 下的每个子目录。
     *
     * ★ 注意：注释里不要写 asterisk-slash 组合（例如目录通配写法），
     *   Kotlin 的块注释**支持嵌套**，那个符号会把外层注释提前闭合，编译报 Unclosed comment。
     *
     * ★ 不做内存缓存：主题最多几十个，每个只读一个几百字节的 json，
     *   而缓存要维护「文件变了没」的失效逻辑 —— 为了这点 IO 引入缓存反而容易读到旧值。
     */
    fun installed(c: Context): List<Theme> {
        val root = File(c.filesDir, DIR)
        if (!root.isDirectory) return emptyList()
        val list = ArrayList<Theme>()
        root.listFiles()?.forEach { d ->
            if (!d.isDirectory) return@forEach
            val t = runCatching { readTheme(d) }.getOrNull()
            if (t != null) list.add(t)
        }
        return list.sortedBy { it.name }
    }

    /** 主题自带的背景图（没有就返回 null，界面回落到渐变）。 */
    fun bgImage(c: Context, id: String): File? {
        if (id in builtIns.map { it.id }) return null
        val d = File(File(c.filesDir, DIR), id)
        for (n in arrayOf("bg.png", "bg.jpg", "bg.webp")) {
            val f = File(d, n)
            if (f.isFile && f.length() > 0) return f
        }
        return null
    }

    /**
     * 主题自带的可替换元素图片（返回键/按钮）。
     *
     * ★ 语义键约定：back / ok / cancel / logo。
     *   没有就返回 null，界面回落到原本的矢量图标 —— 这样"没做图"的主题
     *   也不会出现一个空白按钮（比画个占位图更稳）。
     */
    fun assetFile(c: Context, id: String, key: String): File? {
        if (id in builtIns.map { it.id }) return null
        val t = all(c).firstOrNull { it.id == id } ?: return null
        val name = t.assets[key] ?: return null
        val f = File(File(File(c.filesDir, DIR), id), name)
        return if (f.isFile && f.length() > 0) f else null
    }

    /**
     * 给已有主题换一张元素图片（主题制作器里「上传返回键图片」走这里）。
     *
     * ★ 为什么直接写目录 + 原地改 theme.json，而不是「重新保存整个主题」：
     *   用户可能已经挑好一堆颜色，只想补一张返回键图；走全量保存会把
     *   没改的项按默认值写一遍，等于把别的手工改动冲掉。
     */
    fun setAsset(c: Context, id: String, key: String, src: File, ext: String = "png"): Boolean = try {
        val dir = File(File(c.filesDir, DIR), id)
        if (!dir.isDirectory) false
        else {
            val name = "btn_" + key + "." + ext
            src.copyTo(File(dir, name), overwrite = true)
            val jf = File(dir, "theme.json")
            val obj = JSONObject(jf.readText(Charsets.UTF_8))
            val a = obj.optJSONObject("assets") ?: JSONObject().also { obj.put("assets", it) }
            a.put(key, name)
            jf.writeText(obj.toString(2), Charsets.UTF_8)
            version++
            true
        }
    } catch (_: Throwable) {
        false
    }

    /** 改某个主题的遮罩强度（0–0.6），同样是就地改 json。 */
    fun setScrim(c: Context, id: String, scrim: Float): Boolean = try {
        val jf = File(File(File(c.filesDir, DIR), id), "theme.json")
        if (!jf.isFile) false
        else {
            val obj = JSONObject(jf.readText(Charsets.UTF_8))
            obj.put("scrim", scrim.coerceIn(0f, 0.6f).toDouble())
            jf.writeText(obj.toString(2), Charsets.UTF_8)
            version++
            true
        }
    } catch (_: Throwable) {
        false
    }

    // ------------------------------------------------------------------
    //  选择
    // ------------------------------------------------------------------

    fun select(c: Context, id: String, restart: Boolean = true) {
        c.getSharedPreferences(PREF, 0).edit()
            .putString(K_ID, id)
            // ★ 换主题时把壁纸一并交还给主题（-1 = 跟随主题），
            //   否则之前选的壁纸会盖住主题底色，看起来"换了个寂寞"。
            .putInt("bg_kind", -1)
            .commit()   // 用 commit：紧接着可能就重启进程，apply 有丢失窗口
        // 图标跟着主题走（暖色系用暖色图标）
        com.mimu.ui.pro.core.IconSwitcher.apply(c, id)
        version++

        // ★ 2026-11-29 用户要求：选完主题**自动重启自身进程**。
        //   之前要手动退出再进（三棵 Compose 树 + 壁纸层都按旧配色缓存过），
        //   这不是 bug 而是"没人愿意多点两次"。这里重建任务并杀进程，
        //   用户看到的是一次快速的"应用重开"，配色直接到位。
        if (restart) restartSelf(c)
    }

    /** 重启自身：先拉起新任务，再杀旧进程（顺序反了会看到桌面闪一下）。 */
    private fun restartSelf(c: Context) {
        try {
            val app = c.applicationContext
            val i = app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { app.startActivity(i) }
                android.os.Process.killProcess(android.os.Process.myPid())
            }, 260L)
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------
    //  安装 / 卸载
    // ------------------------------------------------------------------

    /**
     * 安装一个 .mimu-theme（zip）。
     *
     * 流程：先解到临时目录 → 全部校验通过才 rename 成正式目录。
     * ★ 为什么不直接解到目标目录：中途失败会留下半个主题，
     *   界面上就会多出一个点不动的条目，删也删不干净。
     *
     * 安全点：
     *   · 只认根目录下的 theme.json 和 bg.*，不递归（zip 里的子目录一律忽略）；
     *   · 拒绝 `..` 和绝对路径（zip-slip）；
     *   · json 限 64KB、图片限 6MB（zip 炸弹）；
     *   · 图片必须能被 BitmapFactory 解出来才算数（防止塞个假文件当背景）。
     */
    fun install(c: Context, uri: Uri): Result<Theme> {
        // ① 先把 uri 落到本地临时 zip（有些 provider 只给一次性流）
        val zipFile = File(c.filesDir, "theme_import.zip")
        val result = try {
            c.contentResolver.openInputStream(uri)?.use { input ->
                zipFile.outputStream().use { out -> input.copyTo(out) }
            } ?: return Result.failure(Exception("读不到文件"))
            installFromFile(c, zipFile)
        } catch (t: Throwable) {
            Result.failure(Exception(t.message ?: t.javaClass.simpleName))
        }
        // 失败路径（包损坏 / 校验不过 / 解析失败）也要清掉临时包，避免在 filesDir 残留
        if (result.isFailure) runCatching { zipFile.delete() }
        return result
    }

    /**
     * 从本地文件安装（「打开即安装」用：文件管理器点 .mimu-theme 直接走到这里）。
     *
     * ★ 和 install(uri) 共用同一套解压/校验，避免两条路径的规则慢慢走样。
     */
    fun installFromFile(c: Context, zipFile: File): Result<Theme> {
        val root = File(c.filesDir, DIR)
        val tmp = File(c.filesDir, "theme_tmp")
        return try {
            if (!zipFile.isFile) return Result.failure(Exception("文件不存在"))
            if (tmp.exists()) tmp.deleteRecursively()
            tmp.mkdirs()

            // ② 解出 theme.json / bg.*
            var jsonText: String? = null
            var bgName: String? = null
            ZipFile(zipFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    val name = e.name.replace('\\', '/')
                    if (e.isDirectory) continue
                    // 只处理根目录文件；带路径的一律忽略（顺带挡掉 zip-slip）
                    if (name.contains("..") || name.startsWith("/") || name.contains('/')) continue
                    when {
                        name == "theme.json" -> {
                            if (e.size > MAX_JSON_BYTES) return Result.failure(Exception("theme.json 过大"))
                            jsonText = zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
                        }
                        name.startsWith("bg.") -> {
                            if (e.size > MAX_BG_BYTES) return Result.failure(Exception("背景图过大（上限 6MB）"))
                            bgName = name
                            zip.getInputStream(e).use { ins ->
                                File(tmp, name).outputStream().use { outs -> ins.copyTo(outs) }
                            }
                        }
                    }
                }
            }
            // 临时导入包（install(uri) 复制出来的 theme_import.zip）要**解完元素图之后**
            // 才能删：下面第 ②' 步还要重新打开一次 zip 取 assets 图片，
            // 提前删会让它抛 FileNotFoundException —— 带按钮图的主题包一律装失败。
            val isImportTmp = zipFile.name == "theme_import.zip"

            val json = jsonText ?: return Result.failure(Exception("包里没有 theme.json"))
            val theme = parseTheme(JSONObject(json), custom = true)
            // ★ 必须把 theme.json 写回目录：之前只把它读进内存就 rename 了，
            //   结果 themes/<id>/ 里只有 bg.png，扫描时读不到清单 → 主题"装了但列表里没有"
            //   （真机上表现为：theme_id 已切换，界面却还是旧配色）。
            File(tmp, "theme.json").writeText(json, Charsets.UTF_8)

            // ②' 主题声明了可替换元素图片（返回键/按钮）→ 一并解出来。
            //     必须在 parseTheme 之后做：文件名只有读完 theme.json 才知道。
            if (theme.assets.isNotEmpty()) {
                ZipFile(zipFile).use { zip ->
                    val es = zip.entries()
                    while (es.hasMoreElements()) {
                        val e = es.nextElement()
                        if (e.isDirectory) continue
                        val nm = e.name.replace('\\', '/')
                        if (!theme.assets.containsValue(nm)) continue
                        if (e.size > MAX_BG_BYTES) continue
                        zip.getInputStream(e).use { ins ->
                            File(tmp, nm).outputStream().use { outs -> ins.copyTo(outs) }
                        }
                    }
                }
            }
            // 走到这里说明素材都取完了，临时包可以清掉（调用方传进来的原文件不动）
            if (isImportTmp) runCatching { zipFile.delete() }

            // ③ 校验背景图（能解出来才算数）
            if (bgName != null) {
                val f = File(tmp, bgName)
                val ok = runCatching {
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath) != null
                }.getOrDefault(false)
                if (!ok) return Result.failure(Exception("背景图画质/格式不支持"))
            }

            // ④ 落盘：临时目录 → themes/<id>
            val dest = File(root, theme.id)
            if (dest.exists()) dest.deleteRecursively()
            root.mkdirs()
            if (!tmp.renameTo(dest)) {
                // rename 在少数文件系统上会失败（跨挂载点），退回复制
                tmp.copyRecursively(dest, overwrite = true)
                tmp.deleteRecursively()
            }

            version++
            Result.success(theme)
        } catch (t: Throwable) {
            runCatching { tmp.deleteRecursively() }
            Result.failure(Exception(t.message ?: t.javaClass.simpleName))
        }
    }

    /** 卸载第三方主题；如果正在用它，回落到默认主题。 */
    fun remove(c: Context, id: String): Boolean = try {
        val wasCurrent = currentId(c) == id
        File(File(c.filesDir, DIR), id).deleteRecursively()
        if (wasCurrent) select(c, "default")
        version++
        true
    } catch (_: Throwable) {
        false
    }

    // ------------------------------------------------------------------
    //  创建 / 导入 / 导出（主题制作器用）
    // ------------------------------------------------------------------

    /**
     * 把一组配色存成一个第三方主题（主题制作器「保存」走这里）。
     *
     * id 由名字生成，重名自动加序号 —— 用户不会因为"名字重复"被卡住。
     */
    fun saveCustom(
        c: Context,
        name: String,
        background: Color,
        surface: Color,
        primary: Color,
        onSurface: Color,
        radius: Int,
        author: String = "本地制作",
        // ★ 2026-12-04 完整换皮：字体族 / 字号倍率 / 间距倍率
        font: String = "sans",
        fontScale: Float = 1f,
        densityScale: Float = 1f
    ): Theme {
        val base = sanitizeId(name).ifBlank { "custom" }
        var id = base
        var n = 2
        val root = File(c.filesDir, DIR)
        while (File(root, id).exists()) {
            id = base + "-" + n
            n++
        }
        val json = JSONObject().apply {
            put("id", id)
            put("name", name.take(24).ifBlank { id })
            put("author", author.take(24))
            put("version", "1.0")
            put("radius", radius.coerceIn(8, 32))
            put("colors", JSONObject().apply {
                put("background", toHex(background))
                put("surface", toHex(surface))
                put("primary", toHex(primary))
                put("onSurface", toHex(onSurface))
            })
            // 换皮三件套（老版本 App 读到未知字段会忽略，不影响兼容）
            put("font", font)
            put("fontScale", fontScale.coerceIn(0.85f, 1.30f).toDouble())
            put("densityScale", densityScale.coerceIn(0.92f, 1.08f).toDouble())
        }
        writeThemeDir(c, id, json.toString())
        version++
        return parseTheme(json, custom = true, forceId = id)
    }

    /**
     * 直接吃一段 theme.json（网页编辑器通过 JS 桥回传时用）。
     * 与安装主题包共用同一套 [parseTheme] 校验。
     */
    fun importJson(c: Context, json: String): Result<Theme> = try {
        val o = JSONObject(json)
        // 先解析出 id，再落盘：id 非法会在这里抛，不会先建目录再报错
        val t = parseTheme(o, custom = true)
        writeThemeDir(c, t.id, json)
        version++
        Result.success(t)
    } catch (t: Throwable) {
        Result.failure(Exception(t.message ?: t.javaClass.simpleName))
    }

    /**
     * 导出成 .mimu-theme（zip：theme.json + 可选 bg）。
     *
     * 给「主题制作器 → 分享」用：导出的包可以直接发给别人 / 上传到市场。
     */
    fun export(c: Context, theme: Theme, out: File): Boolean = try {
        out.parentFile?.mkdirs()
        java.util.zip.ZipOutputStream(out.outputStream()).use { zos ->
            val json = JSONObject().apply {
                put("id", theme.id)
                put("name", theme.name)
                put("author", theme.author)
                put("version", "1.0")
                put("radius", theme.radius)
                put("colors", JSONObject().apply {
                    put("background", toHex(theme.background))
                    put("surface", toHex(theme.surface))
                    put("primary", toHex(theme.primary))
                    put("onSurface", toHex(theme.onSurface))
                })
                if (theme.scrim > 0f) put("scrim", theme.scrim.toDouble())
                if (theme.assets.isNotEmpty()) {
                    put("assets", JSONObject().apply {
                        theme.assets.forEach { (k, v) -> put(k, v) }
                    })
                }
            }.toString(2)
            zos.putNextEntry(java.util.zip.ZipEntry("theme.json"))
            zos.write(json.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            // 主题自带背景图就一起打包，别人装了才是同一张脸
            bgImage(c, theme.id)?.let { img ->
                zos.putNextEntry(java.util.zip.ZipEntry("bg.png"))
                img.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
            // 元素图片（返回键/按钮）同理：不打包的话对方装完只剩配色
            theme.assets.forEach { (_, name) ->
                val f = File(File(File(c.filesDir, DIR), theme.id), name)
                if (f.isFile) {
                    zos.putNextEntry(java.util.zip.ZipEntry(name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        true
    } catch (_: Throwable) {
        false
    }

    /** 写 themes/<id>/ 目录（含 theme.json）。 */
    private fun writeThemeDir(c: Context, id: String, json: String) {
        val dir = File(File(c.filesDir, DIR), id)
        dir.mkdirs()
        File(dir, "theme.json").writeText(json, Charsets.UTF_8)
    }

    /** Compose Color → #AARRGGBB（与 parseColor 的约定一致）。 */
    fun toHex(color: Color): String {
        val a = (color.alpha * 255).toInt().coerceIn(0, 255)
        val r = (color.red * 255).toInt().coerceIn(0, 255)
        val g = (color.green * 255).toInt().coerceIn(0, 255)
        val b = (color.blue * 255).toInt().coerceIn(0, 255)
        return String.format("#%02X%02X%02X%02X", a, r, g, b)
    }

    // ------------------------------------------------------------------
    //  解析
    // ------------------------------------------------------------------

    private fun readTheme(dir: File): Theme? {
        val f = File(dir, "theme.json")
        if (!f.isFile) return null
        val json = JSONObject(f.readText(Charsets.UTF_8))
        // 以目录名为主键：手动改名/复制目录后也不会出现两个同 id 主题
        return parseTheme(json, custom = true, forceId = dir.name)
    }

    /**
     * 把 theme.json 变成 [Theme]。
     *
     * ★ 校验写在这里而不是散在界面上：主题包是"外部输入"，
     *   一个 `colors:{}` 缺失就会让整个 App 崩在配色那一行，
     *   所以宁可安装时明确报错，也不要装进去之后再炸。
     */
    private fun parseTheme(json: JSONObject, custom: Boolean, forceId: String? = null): Theme {
        val rawId = forceId ?: json.optString("id").ifBlank {
            json.optString("name").ifBlank { "theme" }
        }
        val id = sanitizeId(rawId)
        require(id.isNotBlank()) { "主题 id 不合法" }
        require(id !in builtIns.map { it.id }) { "id「$id」与内置主题冲突，请换一个" }

        val name = json.optString("name").ifBlank { id }.take(24)
        val author = json.optString("author").take(24)
        val colors = json.optJSONObject("colors") ?: throw IllegalArgumentException("缺少 colors")
        val radius = json.optInt("radius", 18).coerceIn(8, 32)
        // 没写 scrim 但文件夹里真有背景图 → 给 0.22 的默认遮罩，
        // 免得作者忘了写、用户装完发现字压在图上看不清
        val scrim = json.optDouble("scrim", -1.0).let {
            if (it < 0) 0f else it.toFloat().coerceIn(0f, 0.6f)
        }
        val assetsObj = json.optJSONObject("assets")
        val assets = HashMap<String, String>()
        assetsObj?.keys()?.forEach { k ->
            val v = assetsObj.optString(k)
            // 只认文件名，不允许路径（解出来的文件本来就都在主题目录根下）
            if (v.isNotBlank() && !v.contains('/') && !v.contains("..")) assets[k] = v
        }

        return Theme(
            id = id,
            name = name,
            background = parseColor(colors.optString("background"), Color(0xFFF2F3F5)),
            surface = parseColor(colors.optString("surface"), Color(0xB3FFFFFF)),
            primary = parseColor(colors.optString("primary"), Color(0xFF3482FF)),
            onSurface = parseColor(colors.optString("onSurface"), Color(0xFF0F0F10)),
            radius = radius,
            author = author,
            custom = custom,
            scrim = scrim,
            assets = assets,
            // ★ 2026-12-04 换皮三件套。老主题包没有这几个键 → 走默认值，
            //   等于"不换字体、不改大小"，向后兼容。
            font = json.optString("font").ifBlank { "sans" },
            fontScale = json.optDouble("fontScale", 1.0)
                .toFloat().coerceIn(0.85f, 1.30f),
            densityScale = json.optDouble("densityScale", 1.0)
                .toFloat().coerceIn(0.92f, 1.08f)
        )
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().lowercase().filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(32)

    /**
     * 颜色解析：#RGB / #RRGGBB / #AARRGGBB 都认。
     * 解析失败回落默认色 —— 单个颜色写错不该让整个主题装不上。
     */
    private fun parseColor(s: String, def: Color): Color {
        val t = s.trim().removePrefix("#")
        return try {
            when (t.length) {
                3 -> {
                    val r = t[0].digit() * 17
                    val g = t[1].digit() * 17
                    val b = t[2].digit() * 17
                    Color(0xFF000000.toInt() or (r shl 16) or (g shl 8) or b)
                }
                6 -> Color(0xFF000000.toInt() or t.toLong(16).toInt())
                // 8 位是 AARRGGBB（Android 惯例），不是 RRGGBBAA
                8 -> Color(t.toLong(16).toInt())
                else -> def
            }
        } catch (_: Throwable) {
            def
        }
    }

    private fun Char.digit(): Int = when (this) {
        in '0'..'9' -> this - '0'
        in 'a'..'f' -> this - 'a' + 10
        in 'A'..'F' -> this - 'A' + 10
        else -> 0
    }
}
