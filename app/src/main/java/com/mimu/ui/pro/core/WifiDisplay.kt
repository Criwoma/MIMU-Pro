package com.mimu.ui.pro.core

import android.content.Context
import android.hardware.display.DisplayManager

/**
 * WifiDisplay —— 读取系统的 Miracast（Wi-Fi Display）状态。
 *
 * ★ 为什么只读、不发起连接：
 *   Miracast 的传输链路由系统的 WFD 服务承担（native 在
 *   frameworks/av/media/libstagefright/wifi-display，Java 侧是 DisplayManager
 *   内部的 WifiDisplayAdapter），这两层全是 @hide。
 *   发起连接用的 connectWifiDisplay()/createWifiDisplay() 需要
 *   CONFIGURE_WIFI_DISPLAY 权限，这是 system|signature 级别，
 *   普通 App 拿不到 —— root 也不行，那是签名权限，不是 uid 权限。
 *
 *   所以这里只做「读」：
 *     · getWifiDisplayStatus() 读状态、读系统已经扫到的设备列表
 *     · 连接动作交给系统设置页（ACTION_CAST_SETTINGS），使用者点一下就连上
 *   这不是偷懒，是 Android 权限模型决定的唯一可行路径 ——
 *   市面上的第三方投屏 App（Flux_Mirror 等）走的也是同一条路。
 *
 * ★ 反射为什么安全：
 *   getWifiDisplayStatus 是 @hide 但 public，非隐藏 API 名单里没有它，
 *   各版本签名稳定（返回 WifiDisplayStatus，含 getAvailableDisplays/
 *   getActiveDisplay/getActiveDisplayState/getScanState）。全包在 try 里，
 *   任何一环失败就返回 null，界面按「不支持」处理。
 */
object WifiDisplay {

    /** 系统扫到的一台接收端。 */
    data class Device(
        val name: String,
        val address: String,
        val available: Boolean
    )

    /** 整体状态。 */
    data class State(
        val enabled: Boolean,        // 无线显示开关是否可用
        val scanning: Boolean,       // 是否正在扫描
        val activeName: String?,     // 已连接的设备名，null 表示未连接
        val connecting: Boolean,     // 正在连接
        val devices: List<Device>
    )

    private const val STATE_UNKNOWN = 0
    private const val STATE_CONNECTING = 1
    private const val STATE_CONNECTED = 2

    /** 读一次系统 WFD 状态；不支持或反射失败返回 null。 */
    fun read(c: Context): State? {
        return try {
            val dm = c.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return null

            val status = dm.javaClass
                .getMethod("getWifiDisplayStatus")
                .invoke(dm) ?: return null

            val cls = status.javaClass

            val activeState = (cls.getMethod("getActiveDisplayState").invoke(status) as? Int)
                ?: STATE_UNKNOWN
            val scanState = (cls.getMethod("getScanState").invoke(status) as? Int) ?: 0

            // 已连接 / 正在连接的设备
            var activeName: String? = null
            try {
                val active = cls.getMethod("getActiveDisplay").invoke(status)
                if (active != null) {
                    activeName = active.javaClass.getMethod("getDeviceName").invoke(active) as? String
                }
            } catch (_: Throwable) {
            }

            // 系统已经扫到的接收端
            val devices = mutableListOf<Device>()
            try {
                val arr = cls.getMethod("getAvailableDisplays").invoke(status) as? Array<*>
                arr?.forEach { d ->
                    if (d == null) return@forEach
                    try {
                        val dc = d.javaClass
                        val name = (dc.getMethod("getDeviceName").invoke(d) as? String).orEmpty()
                        val addr = (dc.getMethod("getDeviceAddress").invoke(d) as? String).orEmpty()
                        val avail = (dc.getMethod("isAvailable").invoke(d) as? Boolean) ?: true
                        if (name.isNotEmpty()) {
                            devices.add(Device(name, addr, avail))
                        }
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
            }

            // scanState: 1 = SCANNING（无 available 设备时也会处于这个状态）
            State(
                enabled = true,
                scanning = scanState == 1,
                activeName = activeName,
                connecting = activeState == STATE_CONNECTING,
                devices = devices.distinctBy { it.address }
            )
        } catch (_: Throwable) {
            // 设备被厂商彻底移除 WFD 实现时，getWifiDisplayStatus 直接 NoSuchMethod
            null
        }
    }

    /** 已连接（含正在连接）判断。 */
    fun isConnected(state: State?): Boolean =
        state != null && (state.activeName != null || state.connecting)

    // ══════════════════════════════════════════════════════════════════
    //  应用内接管（2026-12-04）
    // ══════════════════════════════════════════════════════════════════
    //  需求：「投屏直接在应用内操作，不要再跳系统设置」。
    //
    //  ★ 为什么需要 root：
    //    发起连接要 DisplayManager.connectWifiDisplay()，它是 @hide，
    //    而且调用方必须持有 CONFIGURE_WIFI_DISPLAY —— 这是 signature 级权限，
    //    普通应用申请了也拿不到（安装时被忽略）。
    //    所以流程是：先用 root `pm grant` 把自己提权（幂等，重复执行无害），
    //    再反射调用。8.1 上没有 hidden API 限制，反射可以直接命中。
    //
    //  ★ 失败就退回系统页：
    //    厂商改写、WFD 服务缺失、权限被拒都可能导致这一步失败。
    //    这里一律返回 false，由界面决定要不要退到系统投屏页 ——
    //    不能因为"一次性接管"做不成，就让整个投屏功能不可用。

    /** 连接一台接收端。成功返回 true。 */
    fun connect(c: Context, address: String): Boolean = runCatching {
        Root.execAndWait(
            "pm grant ${c.packageName} android.permission.CONFIGURE_WIFI_DISPLAY 2>/dev/null"
        )
        val dm = c.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.javaClass.getMethod("connectWifiDisplay", String::class.java)
            .invoke(dm, address)
        true
    }.getOrDefault(false)

    /** 断开当前连接。 */
    fun disconnect(c: Context): Boolean = runCatching {
        val dm = c.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.javaClass.getMethod("disconnectWifiDisplay").invoke(dm)
        true
    }.getOrDefault(false)

    /** 让系统重新扫描接收端（应用内点「刷新」时用）。 */
    fun rescan(c: Context, enable: Boolean = true): Boolean = runCatching {
        val dm = c.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.javaClass.getMethod("requestWifiDisplayScan", Boolean::class.java)
            .invoke(dm, enable)
        true
    }.getOrDefault(false)
}
