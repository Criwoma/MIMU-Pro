package com.mimu.ui.pro.ui

import android.app.Activity
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * WebViewActivity —— 内置浏览器兜底（Beta2.6）。
 *
 * 只有一种情况会用到它：系统里**没有**任何能处理 http(s) 的应用。
 * 有浏览器时一律走系统浏览器（体验更好、也更安全）。
 */
class WebViewActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
        val wv = WebView(this).apply {
            webViewClient = WebViewClient()
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            loadUrl(url)
        }
        setContentView(wv)
    }

    companion object {
        const val EXTRA_URL = "url"
    }
}
