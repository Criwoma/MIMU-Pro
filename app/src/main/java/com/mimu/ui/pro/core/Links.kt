package com.mimu.ui.pro.core

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** 打开链接：优先系统浏览器；一个都没有时退回内置 WebView。 */
object Links {

    fun open(c: Context, url: String) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            c.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            c.startActivity(
                Intent(c, com.mimu.ui.pro.ui.WebViewActivity::class.java)
                    .putExtra(com.mimu.ui.pro.ui.WebViewActivity.EXTRA_URL, url)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {
        }
    }
}
