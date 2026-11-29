package com.mimu.admin

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.Executors

/**
 * MIMU 上传台（管理端，2026-11-29 重做）。
 *
 * 一件事：把「应用简介 + ID + 文件」传到自己仓库，并在列表里管理（可删除）。
 *
 * 上一版太糙，这次按主应用的视觉来：
 *   · 浅灰底 + 白色圆角卡片 + 12dp 间距
 *   · 表单四行：ID / 名称 / 简介 / 版本，选文件后立刻回到本页并显示文件名
 *   · 列表直接读仓库目录，每条带「删除」
 *   · 所有请求走后台线程，失败原因原样显示（不再只说"正在上传"）
 */
class MainActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var status: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var fId: EditText
    private lateinit var fName: EditText
    private lateinit var fDesc: EditText
    private lateinit var fVer: EditText
    private var picked: File? = null

    private val accent = 0xFF3482FF.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFF2F3F5.toInt())
            setPadding(dp(10), dp(12), dp(10), dp(10))
        }

        page.addView(title("上传台"))
        page.addView(sub("发布应用 / 主题 / 插件到自己的仓库"))

        // ── 表单卡片 ──
        val form = card()
        // ★ 2026-11-29：小屏上"标签 + 输入框"两行太费高度，改成标签进 hint
        fId = field(form, "ID", "ID · 如 theme.dark", top = 0)
        fName = field(form, "名称", "名称 · 显示给别人的名字")
        fDesc = field(form, "简介", "简介 · 一句话说明")
        fVer = field(form, "版本", "版本 · 如 1.0.0")

        val pickBtn = Button(this).apply {
            text = "选择文件"
            background = pill(0xFFE7EAF0.toInt(), 14)
            setTextColor(0xFF0F0F10.toInt())
            stateListAnimator = null
            setOnClickListener {
                val i = Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
                startActivityForResult(Intent.createChooser(i, "选择文件"), 1001)
            }
        }
        form.addView(pickBtn, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(8) })

        val upBtn = Button(this).apply {
            text = "上传"
            background = pill(accent, 14)
            setTextColor(Color.WHITE)
            stateListAnimator = null
            setOnClickListener { doUpload() }
        }
        form.addView(upBtn, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })

        status = TextView(this).apply {
            text = "等待选择文件"
            textSize = 12f
            setTextColor(0xFF475569.toInt())
            setPadding(0, dp(10), 0, 0)
        }
        form.addView(status)
        page.addView(form, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // ── 列表卡片 ──
        val listCard = card()
        listCard.addView(title2("已上传"))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listCard.addView(listBox)
        val refresh = Button(this).apply {
            text = "刷新列表"
            background = pill(0xFFE7EAF0.toInt(), 14)
            setTextColor(0xFF0F0F10.toInt())
            stateListAnimator = null
            setOnClickListener { loadList() }
        }
        listCard.addView(refresh, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        page.addView(listCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val credits = TextView(this).apply {
            text = "致谢：AndroidX AppCompat（Apache-2.0）· GitHub REST API\n" +
                    "本工具仅内部使用，全部使用 AI 开发，无法保证代码质量。"
            textSize = 10.5f
            setTextColor(0xFF94A3B8.toInt())
            setPadding(4, dp(14), 4, 0)
        }
        page.addView(credits)

        setContentView(ScrollView(this).apply { addView(page) })
        loadList()
    }

    // ── 组件小工具 ──
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** 圆角底色（Button 默认是直角，跟主应用差得远）。 */
    private fun pill(color: Int, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
    }

    private fun title(t: String) = TextView(this).apply {
        text = t; textSize = 16f; setTextColor(0xFF0F0F10.toInt())
    }

    private fun title2(t: String) = TextView(this).apply {
        text = t; textSize = 15f; setTextColor(0xFF0F0F10.toInt())
        setPadding(0, 0, 0, dp(8))
    }

    private fun sub(t: String) = TextView(this).apply {
        text = t; textSize = 10.5f; setTextColor(0xFF8A8A8E.toInt())
        setPadding(0, dp(2), 0, dp(4))
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(Color.WHITE)
            setStroke(1, 0x14000000)
        }
        setPadding(dp(10), dp(10), dp(10), dp(10))
    }

    private fun field(parent: LinearLayout, label: String, hint: String, top: Int = 6): EditText {
        val e = EditText(this).apply {
            this.hint = hint
            textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT
            background = pill(0xFFF3F5F8.toInt(), 12)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        parent.addView(e, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
        return e
    }

    // ── 选择文件：选完立刻回到这里 ──
    @Deprecated("旧回调足够")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1001 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "upload.bin"
        val tmp = File(cacheDir, name)
        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            }
        }.onSuccess {
            picked = tmp
            status.text = "已选择：$name · ${tmp.length() / 1024} KB"
            if (fId.text.isBlank()) fId.setText(name.substringBeforeLast('.'))
        }.onFailure {
            status.text = "读取失败：${it.message}"
        }
    }

    private fun doUpload() {
        val f = picked ?: run {
            Toast.makeText(this, "先选择文件", Toast.LENGTH_SHORT).show(); return
        }
        val id = fId.text.toString().trim()
        val name = fName.text.toString().trim().ifBlank { id }
        val desc = fDesc.text.toString().trim()
        val ver = fVer.text.toString().trim().ifBlank { "1.0.0" }
        if (id.isBlank()) { Toast.makeText(this, "请填 ID", Toast.LENGTH_SHORT).show(); return }

        status.text = "正在上传…（${f.length() / 1024} KB）"
        io.execute {
            val r = runCatching {
                val path = "uploads/$id/${f.name}"
                val body = JSONObject()
                    .put("message", "upload: $id $ver")
                    .put("content", Base64.getEncoder().encodeToString(f.readBytes()))
                // 已存在同名文件就带上 sha，覆盖而不是失败
                existingSha(path)?.let { body.put("sha", it) }
                val resp = request("PUT", path, body.toString())
                // 顺带写一份元信息
                val meta = JSONObject()
                    .put("id", id).put("name", name).put("summary", desc).put("version", ver)
                    .put("file", path)
                runCatching { request("PUT", "uploads/$id/meta.json", JSONObject()
                    .put("message", "meta: $id").put("content",
                        Base64.getEncoder().encodeToString(meta.toString().toByteArray())).toString()) }
                resp
            }
            ui.post {
                r.onSuccess {
                    status.text = "上传成功：$it"
                    loadList()
                }.onFailure {
                    status.text = "上传失败：${it.message}"
                }
            }
        }
    }

    private fun existingSha(path: String): String? = runCatching {
        val o = JSONObject(request("GET", path, null, allow404 = true) ?: return null)
        o.optString("sha").takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun loadList() {
        listBox.removeAllViews()
        listBox.addView(sub("读取中…"))
        io.execute {
            val r = runCatching { request("GET", "uploads", null, allow404 = true) }
            ui.post {
                listBox.removeAllViews()
                r.onSuccess { body ->
                    val arr = runCatching { JSONArray(body ?: "[]") }.getOrNull()
                    if (arr == null || arr.length() == 0) {
                        listBox.addView(sub("还没有上传记录"))
                        return@onSuccess
                    }
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (o.optString("type") != "dir") continue
                        val dir = o.optString("name")
                        listBox.addView(row(dir))
                    }
                }.onFailure {
                    listBox.addView(sub("读取失败：${it.message}"))
                }
            }
        }
    }

    /** 列表里的一行：名字 + 删除。 */
    private fun row(dir: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, dp(8))

        addView(TextView(this@MainActivity).apply {
            text = dir
            textSize = 13f
            setTextColor(0xFF0F0F10.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))

        addView(Button(this@MainActivity).apply {
            text = "删除"
            textSize = 11f
            setTextColor(0xFFDC2626.toInt())
            setBackgroundColor(0x00000000)
            setOnClickListener { deleteDir(dir) }
        }, LinearLayout.LayoutParams(dp(64), dp(34)))
    }

    private fun deleteDir(dir: String) {
        status.text = "正在删除 $dir …"
        io.execute {
            val r = runCatching {
                // 先列出目录内文件，逐个删（Contents API 不给递归删除）
                val listing = JSONObject(request("GET", "uploads/$dir", null, allow404 = true) ?: "{}")
                val items = listing.optJSONArray("tree") ?: JSONArray()
                for (i in 0 until items.length()) {
                    val it = items.getJSONObject(i)
                    if (it.optString("type") != "file") continue
                    val sha = it.optString("sha")
                    val p = it.optString("path")
                    val body = JSONObject().put("message", "delete: $p").put("sha", sha)
                    request("DELETE", p, body.toString())
                }
                dir
            }
            ui.post {
                r.onSuccess { status.text = "已删除：$it"; loadList() }
                    .onFailure { status.text = "删除失败：${it.message}" }
            }
        }
    }

    /**
     * 统一请求：返回响应体；失败抛异常（带 HTTP 码与原响应前 160 字）。
     * allow404 时 404 返回 null，用于"还没有这条"的正常情况。
     */
    private fun request(
        method: String,
        path: String,
        body: String?,
        allow404: Boolean = false
    ): String? {
        val conn = URL("https://api.github.com/repos/" + Api.REPO + "/contents/" + path)
            .openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.setRequestProperty("Authorization", "token " + Secret.token())
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "MIMU-Admin")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = conn.responseCode
        if (code == 404 && allow404) return null
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) error("HTTP $code ${text.take(160)}")
        return text
    }
}

/** 目标仓库。 */
object Api {
    const val REPO = "Criwoma/MIMU-Pro-Upload"
}
