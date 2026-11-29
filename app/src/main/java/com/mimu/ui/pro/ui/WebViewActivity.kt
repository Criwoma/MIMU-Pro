package com.mimu.ui.pro.ui

import android.app.Activity
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.mimu.ui.pro.center.ThemeCenter

/**
 * WebViewActivity —— 内置浏览器兜底（Beta2.6）。
 *
 * 只有一种情况会用到它：系统里**没有**任何能处理 http(s) 的应用。
 * 有浏览器时一律走系统浏览器（体验更好、也更安全）。
 *
 * ★ 2026-11-29：给「主题编辑器」加了一条 JS 桥。
 *   网页里点「保存到 App」→ `mimu.saveTheme(json)` → 这里校验并落盘 + 启用。
 *   不做"网页下载 → 再回 App 导入"那两步：手表上没有顺手的文件管理，
 *   一步到位才叫所见即所得。桥只暴露这一个方法，不把任何系统能力交给网页。
 */
class WebViewActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
        val wv = WebView(this).apply {
            webViewClient = WebViewClient()
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // targetSdk 30+ 默认禁止 file://；主题编辑器走 android_asset，必须显式打开
            @Suppress("DEPRECATION")
            settings.allowFileAccess = true
            @Suppress("DEPRECATION")
            settings.allowContentAccess = true
            // 手表屏 368px 宽：不开 wide viewport 时网页会按 ~980px 排版，右侧全被裁掉
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            addJavascriptInterface(Bridge(), "mimu")
            loadUrl(url)
        }
        setContentView(wv)
    }

    /** 只暴露 saveTheme 一个方法：网页拿不到文件系统、命令、Activity 引用。 */
    inner class Bridge {
        @JavascriptInterface
        fun saveTheme(json: String): String {
            val r = ThemeCenter.importJson(applicationContext, json)
            return r.fold(
                onSuccess = { t ->
                    ThemeCenter.select(applicationContext, t.id)
                    runOnUiThread {
                        Toast.makeText(
                            this@WebViewActivity,
                            "已保存并启用「${t.name}」",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    "已保存并启用「${t.name}」"
                },
                onFailure = { e -> "保存失败：${e.message}" }
            )
        }
    }

    companion object {
        const val EXTRA_URL = "url"
    }
}
