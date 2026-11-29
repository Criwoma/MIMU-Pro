package com.mimu.ui.pro.core

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * 护眼模式 —— 全屏琥珀色遮罩。
 *
 * ★ 为什么自己做遮罩，而不是调系统的夜间模式：
 *   AOSP 8.1 确实有 Night Light（Settings.Secure.night_display_activated），
 *   但它要经 ColorDisplayManager → HAL 去调屏幕色彩矩阵。厂商把这层 HAL 砍掉后，
 *   settings 里写 1 也能写进去、读回来也是 1，可屏幕一点不变 ——
 *   典型的「开关有、效果没有」。
 *
 *   所以这里直接叠一层琥珀色悬浮窗，不依赖任何 HAL：
 *   全屏、不可触摸、不抢焦点，颜色和浓度都能直接调。
 *
 * ★ 为什么放在前台 Service 里：
 *   遮罩窗口挂在进程上，App 一退后台被回收，遮罩就没了。
 *   用 startForeground 把进程钉住，切到任何应用都还有遮罩。
 *   通知用最低优先级，不打扰。
 */
object EyeCare {

    const val PREF_ON = "eyecare_on"
    const val PREF_ALPHA = "eyecare_alpha"   // 0..100

    /** 琥珀色：#FFB43C，越低越偏红、越高越偏黄。 */
    private const val BASE_R = 255
    private const val BASE_G = 180
    private const val BASE_B = 60

    fun isOn(c: Context): Boolean =
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .getBoolean(PREF_ON, false)

    fun alphaPercent(c: Context): Int =
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .getInt(PREF_ALPHA, 18)

    fun set(c: Context, on: Boolean, alphaPercent: Int = alphaPercent(c)) {
        c.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_ON, on)
            .putInt(PREF_ALPHA, alphaPercent)
            .apply()

        val i = Intent(c, EyeCareService::class.java)
        if (on) {
            // 有 root 时直接授予悬浮窗权限，省掉使用者去设置里翻的步骤
            if (!Settings.canDrawOverlays(c)) {
                Root.exec(
                    "appops set ${c.packageName} SYSTEM_ALERT_WINDOW allow",
                    dedupKey = "eyecare_appops"
                )
            }
            i.action = EyeCareService.ACTION_SHOW
            i.putExtra(EyeCareService.EXTRA_ALPHA, alphaPercent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.startForegroundService(i)
            } else {
                c.startService(i)
            }
        } else {
            i.action = EyeCareService.ACTION_HIDE
            c.startService(i)
        }
    }

    /** 遮罩颜色（带 alpha）。 */
    fun overlayColor(alphaPercent: Int): Int {
        val a = (alphaPercent.coerceIn(0, 100) * 255 / 100)
        return Color.argb(a, BASE_R, BASE_G, BASE_B)
    }
}

/**
 * 承载遮罩窗口的前台 Service。
 * 只做两件事：加窗口 / 撤窗口，以及维持前台通知。
 */
class EyeCareService : Service() {

    companion object {
        const val ACTION_SHOW = "com.mimu.ui.pro.EYECARE_SHOW"
        const val ACTION_HIDE = "com.mimu.ui.pro.EYECARE_HIDE"
        const val EXTRA_ALPHA = "alpha"
        private const val CH_ID = "eyecare"
        private const val NOTI_ID = 0x4D55
    }

    private var overlay: View? = null
    private var wm: WindowManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                removeOverlay()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SHOW -> {
                startAsForeground()
                val alpha = intent.getIntExtra(EXTRA_ALPHA, 18)
                showOverlay(alpha)
            }
            else -> {
                // 系统重启服务时没有 action，按偏好决定
                if (EyeCare.isOn(this)) {
                    startAsForeground()
                    showOverlay(EyeCare.alphaPercent(this))
                } else {
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (nm.getNotificationChannel(CH_ID) == null) {
                val ch = android.app.NotificationChannel(
                    CH_ID, "护眼模式", android.app.NotificationManager.IMPORTANCE_MIN
                )
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
            val n = android.app.Notification.Builder(this, CH_ID)
                .setContentTitle("护眼模式已开启")
                .setContentText("屏幕叠加琥珀色滤光")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()
            startForeground(NOTI_ID, n)
        }
    }

    private fun showOverlay(alphaPercent: Int) {
        if (overlay != null) {
            // 已经在显示，只更新颜色
            overlay?.setBackgroundColor(EyeCare.overlayColor(alphaPercent))
            return
        }
        val ctx = applicationContext
        val v = View(ctx).apply {
            setBackgroundColor(EyeCare.overlayColor(alphaPercent))
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // 盖在状态栏和导航栏之上，但要避开输入法（否则打字区域会变暗）
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm?.addView(v, params)
            overlay = v
        } catch (t: Throwable) {
            android.util.Log.w("MIMUPro/EyeCare", "addView failed: ${t.message}")
            stopSelf()
        }
    }

    private fun removeOverlay() {
        try {
            overlay?.let { wm?.removeView(it) }
        } catch (_: Throwable) {
        }
        overlay = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }
}
