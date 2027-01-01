package com.mimu.ui.pro.core

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.mimu.ui.pro.BuildConfig
import java.lang.ref.WeakReference

/**
 * AutoUpdate —— 应用启动时自动检查更新（2027-01-01）。
 *
 * 规则：
 *   1. 应用每次启动（进程内一次）自动检查云端发行版；
 *   2. 只有「已连接且已验证可用的 Wi-Fi」才发起检查；
 *      没有可用 Wi-Fi 时用系统 AlertDialog 提示「网络不可用，无法获取更新」，
 *      并注册网络回调，等 Wi-Fi 连接且 validated 后再检查一次；
 *   3. 云端已经是最新：不做任何操作；
 *   4. 云端有更新的版本（包括紧急更新）：通过 UpdateMismatch.offer 立即弹出弹窗；
 *   5. 检查使用 UpdateChecker.checkAll：同时对比版本名、内部版本号、所有紧急版本与发布日期。
 */
object AutoUpdate {

    private const val TAG = "MIMUPro/AutoUpdate"
    private const val PREF = "mimu_settings"

    @Volatile private var started = false
    @Volatile private var checking = false
    @Volatile private var waitingWifi = false

    private var activityRef: WeakReference<Activity>? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var dialog: AlertDialog? = null
    private val main = Handler(Looper.getMainLooper())

    /** 应用安装/更新时间（毫秒）：同版本重新发布的紧急更新靠它对比发布日期。 */
    fun installedAtMs(c: Context): Long = try {
        val pm = c.packageManager
        val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(c.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(c.packageName, 0)
        }
        info.lastUpdateTime
    } catch (_: Throwable) {
        0L
    }

    private fun prefs(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun repo(c: Context): String =
        prefs(c).getString(UpdateChecker.KEY_REPO, "").orEmpty().ifBlank { "Criwoma/MIMU-Pro" }

    /** 在 MainActivity.onCreate 调用；同一进程只启动一次。 */
    fun start(activity: Activity) {
        if (started) return
        started = true
        activityRef = WeakReference(activity)
        main.post { checkOrWait(activity) }
    }

    /** 在 MainActivity.onDestroy 调用：释放网络回调与弹窗引用。 */
    fun stop(activity: Activity) {
        if (activityRef?.get() === activity) {
            unregisterWifiWait(activity.applicationContext)
            dialog?.let { runCatching { if (it.isShowing) it.dismiss() } }
            dialog = null
            activityRef = null
            started = false
        }
    }

    /** 是否已经连接且系统验证可用的 Wi-Fi。 */
    fun hasUsableWifi(c: Context): Boolean {
        return try {
            val cm = c.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Throwable) {
            false
        }
    }

    private fun checkOrWait(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (!hasUsableWifi(activity)) {
            showNoNetworkDialog(activity)
            waitForWifi(activity)
            return
        }
        unregisterWifiWait(activity.applicationContext)
        runCheck(activity)
    }

    private fun showNoNetworkDialog(activity: Activity) {
        main.post {
            if (activity.isFinishing || activity.isDestroyed) return@post
            if (dialog?.isShowing == true) return@post
            dialog = try {
                AlertDialog.Builder(activity)
                    .setTitle("网络不可用")
                    .setMessage("网络不可用，无法获取更新")
                    .setPositiveButton("知道了") { d, _ -> d.dismiss() }
                    .setCancelable(true)
                    .show()
            } catch (t: Throwable) {
                Log.w(TAG, "显示网络不可用弹窗失败: ${t.message}")
                null
            }
        }
    }

    private fun waitForWifi(activity: Activity) {
        if (waitingWifi) return
        val app = activity.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // 有的系统先 onAvailable 再 onCapabilitiesChanged；统一在 capability 回调或这里重查
                maybeCheckWhenWifiUsable(activity)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    maybeCheckWhenWifiUsable(activity)
                }
            }
        }
        networkCallback = cb
        waitingWifi = true
        try {
            cm.registerNetworkCallback(request, cb)
            Log.i(TAG, "当前没有可用 Wi-Fi，已等待系统 Wi-Fi 连接并验证可用")
        } catch (t: Throwable) {
            waitingWifi = false
            networkCallback = null
            Log.w(TAG, "注册 Wi-Fi 等待回调失败: ${t.message}")
        }
    }

    private fun maybeCheckWhenWifiUsable(activity: Activity) {
        main.post {
            if (!waitingWifi) return@post
            if (activity.isFinishing || activity.isDestroyed) return@post
            if (!hasUsableWifi(activity)) return@post
            waitingWifi = false
            unregisterWifiWait(activity.applicationContext)
            Log.i(TAG, "Wi-Fi 已连接并可用，开始补查一次更新")
            runCheck(activity)
        }
    }

    private fun unregisterWifiWait(c: Context) {
        val cb = networkCallback ?: return
        networkCallback = null
        waitingWifi = false
        try {
            val cm = c.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Throwable) {
        }
    }

    private fun runCheck(activity: Activity) {
        if (checking) return
        checking = true
        val app = activity.applicationContext
        Thread({
            try {
                val result = UpdateChecker.checkAll(
                    repo(app),
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                    installedAtMs(app)
                )
                result.onSuccess { r ->
                    Log.i(
                        TAG,
                        "启动自动检查完成：latest=${r.latest?.tag ?: "无"} urgent=${r.urgent?.tag ?: "无"} " +
                            "candidate=${r.candidate?.tag ?: "无（已是最新）"}"
                    )
                    val candidate = r.candidate ?: r.urgent
                    if (candidate != null) {
                        // 有新版本立即弹出（三套风格各自的官方控件由 UpdateMismatchHost 渲染）
                        main.post {
                            val act = activityRef?.get()
                            if (act != null && !act.isFinishing && !act.isDestroyed) {
                                UpdateMismatch.offer(candidate)
                            }
                        }
                    }
                    // 已是最新：不做任何操作
                }.onFailure { t ->
                    Log.w(TAG, "启动自动检查失败: ${t.message}")
                }
            } finally {
                checking = false
            }
        }, "auto-update-check").start()
    }
}
