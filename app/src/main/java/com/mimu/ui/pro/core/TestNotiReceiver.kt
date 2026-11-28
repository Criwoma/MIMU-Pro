package com.mimu.ui.pro.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * TestNotiReceiver —— 灵动通知堆叠的现场验证工具。
 *
 * 从 MIMU Pro 的「灵动通知」页或 adb 发真实通知：
 *   am broadcast -a com.mimu.ui.pro.TEST_NOTI \
 *     --es t "标题" --es c "内容" -n com.mimu.ui.pro/.core.TestNotiReceiver
 * 清掉所有测试通知：
 *   am broadcast -a com.mimu.ui.pro.TEST_NOTI_CLEAR -n com.mimu.ui.pro/.core.TestNotiReceiver
 *
 * 用固定 id 池（而不是随机 id）：连发时才会出现多条可堆叠的通知，
 * 而清除时能一次全撤掉，不会误伤其它应用的通知。
 */
class TestNotiReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION = "com.mimu.ui.pro.TEST_NOTI"
        const val ACTION_CLEAR = "com.mimu.ui.pro.TEST_NOTI_CLEAR"
        private const val CH_ID = "test_noti"
        private const val ID_BASE = 35000
        private const val ID_COUNT = 12
        private var next = 0
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            if (intent.action == ACTION_CLEAR) {
                for (i in 0 until ID_COUNT) nm.cancel(ID_BASE + i)
                return
            }
            if (intent.action != ACTION) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                nm.getNotificationChannel(CH_ID) == null
            ) {
                nm.createNotificationChannel(
                    NotificationChannel(CH_ID, "测试通知", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CH_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }
            val n = builder
                .setContentTitle(intent.getStringExtra("t") ?: "测试通知")
                .setContentText(
                    intent.getStringExtra("c")
                        ?: "灵动通知触发测试 " + SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                )
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .build()
            val id = ID_BASE + (next++ % ID_COUNT)
            nm.notify(id, n)
        } catch (_: Throwable) {
        }
    }
}
