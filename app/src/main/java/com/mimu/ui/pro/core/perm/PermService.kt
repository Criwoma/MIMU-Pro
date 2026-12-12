package com.mimu.ui.pro.core.perm

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * PermService —— 接管系统权限询问窗。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  和以前那套的做法有什么不同
 * ══════════════════════════════════════════════════════════════════════
 *   以前是往 `com.android.packageinstaller` 进程里注入，把原窗口藏起来再画一层。
 *   那条路要框架、要作用域，系统一改内部类名就失效。
 *
 *   现在一行注入都不写：靠系统公开的无障碍能力。
 *   权限询问页出现时，在上面盖一层自己的全屏界面；用户点了按钮，
 *   再用无障碍把点击**转发给原窗口的按钮**。
 *   授权状态、回调、收尾全部由系统自己完成，我们只负责"长什么样"和"点哪里"。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  安全底线（三条，改代码时不要破）
 * ══════════════════════════════════════════════════════════════════════
 *   ① 覆盖层只在**确实读到权限窗内容**之后才显示。
 *      读不到就什么都不做 —— 用户看到的是系统原窗，功能不因此不可用。
 *   ② 点击转发失败时立刻撤掉覆盖层。
 *      否则用户会被自己的界面挡住，却怎么也点不出去 —— 那比没有这个功能糟得多。
 *   ③ 覆盖层不能吞掉"返回"。
 *      系统权限窗按返回键等于拒绝，这里把返回原样放行（见 onKeyDown 的处理）。
 */
class PermService : AccessibilityService() {

    companion object {
        private const val TAG = "PermGuard"
        private const val PKG_INSTALLER = "com.android.packageinstaller"
        private const val CLS_GRANT = "permission.ui.GrantPermissionsActivity"

        /** 系统权限页的控件 id。8.1 上是这两个；换 ROM 后若改名字，见 findButton 的兜底。 */
        private const val ID_ALLOW = "$PKG_INSTALLER:id/permission_allow_button"
        private const val ID_DENY = "$PKG_INSTALLER:id/permission_deny_button"
        private const val ID_MESSAGE = "$PKG_INSTALLER:id/permission_message"

        /** 按钮文案。按文本取说明时要排除这几条，否则"允许"会被当成说明。 */
        private val BUTTON_WORDS = setOf(
            "允许", "拒绝", "ALLOW", "DENY", "Allow", "Deny",
            "允许一次", "仅在使用中允许"
        )
    }

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var overlay: View? = null

    /** 当前页面对应的两个原始按钮；点击时用它转发。 */
    private var nodeAllow: AccessibilityNodeInfo? = null
    private var nodeDeny: AccessibilityNodeInfo? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as? WindowManager
        // 打开"可读取窗口内容 + 可拿到全部交互窗口"：
        // 前者读权限说明，后者在 rootInActiveWindow 为 null 时从窗口列表里找。
        serviceInfo = serviceInfo.apply {
            flags = flags or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        }
        Log.i(TAG, "service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return

        if (pkg != PKG_INSTALLER || !cls.contains(CLS_GRANT)) {
            // ★ 焦点离开权限页时必须撤掉覆盖层。
            //   权限页可以因为"返回键 / 电源键 / 别的窗口弹上来"而消失，
            //   这条路走不到 tap()，不在这里收尾，覆盖层就会一直盖在别的界面上。
            if (overlay != null) main.postDelayed({ confirmGone() }, 200)
            return
        }
        Log.i(TAG, "grant page: $cls")

        // 窗口刚创建时视图树还没填充，立刻读只会读到空节点。
        // 120ms 是这块屏上实测"内容已经就绪"的最短延迟；再短会拿到没有按钮的树。
        main.postDelayed({ runCatching { showIfReady() } }, 120)
    }

    private fun showIfReady() {
        if (overlay != null) return
        val root = findGrantRoot()
        if (root == null) {
            Log.i(TAG, "skip: no grant root yet")
            return
        }
        val allow = findButton(root, ID_ALLOW, listOf("允许", "ALLOW", "Allow"))
        val deny = findButton(root, ID_DENY, listOf("拒绝", "DENY", "Deny"))
        if (allow == null || deny == null) {
            // 读不到按钮就什么都不做 —— 用户看到的是系统原窗，功能不因此不可用。
            Log.i(TAG, "skip: buttons not found (allow=${allow != null} deny=${deny != null})")
            return
        }

        // 说明文字：优先按 id 找（AOSP 布局有 id），找不到就按"最长的那条文本"取。
        // ★ 为什么必须留这条兜底：这台 ROM 的权限页**一个 resource-id 都没有**
        //   （真机导出节点树确认：id 全空，按钮就是普通 TextView），
        //   只按 id 找的话，用户永远只看到一句通用文案，不知道自己在授权什么。
        val message = findText(root, ID_MESSAGE)
            ?: describeByLongestText(root)
            ?: "这个应用需要你确认一项权限。允许之后它才能使用对应功能。"

        nodeAllow = allow
        nodeDeny = deny
        attachOverlay(PermOverlay.create(this, message, ::allowOnce, ::denyOnce, ::dismiss))
        Log.i(TAG, "overlay shown: ${message.take(16)}…")
    }

    /** 找权限页的根节点：优先活动窗口，其次遍历全部交互窗口。 */
    private fun findGrantRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { r ->
            if (r.packageName?.toString() == PKG_INSTALLER) return r
        }
        runCatching {
            windows?.forEach { w ->
                val r = w.root ?: return@forEach
                if (r.packageName?.toString() == PKG_INSTALLER) return r
            }
        }
        return null
    }

    /** 按 id 找按钮；id 对不上时按文本兜底（不同 ROM 的按钮文案不一样）。 */
    private fun findButton(
        root: AccessibilityNodeInfo,
        id: String,
        texts: List<String>
    ): AccessibilityNodeInfo? {
        runCatching {
            root.findAccessibilityNodeInfosByViewId(id)
                ?.firstOrNull { it.isClickable || it.isEnabled }
                ?.let { return it }
        }
        for (t in texts) {
            runCatching {
                root.findAccessibilityNodeInfosByText(t)
                    ?.firstOrNull { it.isClickable }
                    ?.let { return it }
            }
        }
        return null
    }

    private fun findText(root: AccessibilityNodeInfo, id: String): String? = runCatching {
        root.findAccessibilityNodeInfosByViewId(id)
            ?.firstOrNull()
            ?.text?.toString()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * 按「最长的一段文本」取权限说明。
     *
     * ★ 为什么用长度判断而不是固定控件：这台 ROM 的权限页**没有 resource-id**
     *   （真机导出节点树确认，id 全空），但页面上只有三条文字 ——
     *   一句说明、两个按钮。说明必然是其中最长的，且不会等于按钮文案。
     *   这样取不依赖任何布局细节，换 ROM 改了类名也照样成立。
     */
    private fun describeByLongestText(root: AccessibilityNodeInfo): String? {
        val out = mutableListOf<String>()
        collectTexts(root, out, 0)
        return out.filter { it.length >= 6 && it !in BUTTON_WORDS }
            .maxByOrNull { it.length }
    }

    private fun collectTexts(n: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (n == null || depth > 12) return
        n.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until n.childCount) {
            collectTexts(runCatching { n.getChild(i) }.getOrNull(), out, depth + 1)
        }
    }

    /**
     * 权限页消失后再确认一次，确实不在了才撤掉覆盖层。
     *
     * ★ 为什么要"再确认"：窗口状态变化的事件很吵（输入法、通知横幅都会触发），
     *   一遇到非权限页就立刻撤掉的话，权限页自己刷新一次界面也会把覆盖层吃掉。
     */
    private fun confirmGone() {
        if (overlay == null) return
        if (findGrantRoot() != null) return
        // 再等一拍复查：窗口切换的瞬间本来就有一小段读不到任何窗口，
        // 只查一次的话，权限页自己重绘一次也会把覆盖层误撤。
        main.postDelayed({
            if (overlay != null && findGrantRoot() == null) {
                Log.i(TAG, "grant page gone, dismiss")
                dismiss()
            }
        }, 220)
    }

    private fun attachOverlay(v: View) {
        val w = wm ?: return
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // ★ 必须带 FLAG_NOT_FOCUSABLE：触摸事件不需要焦点，但**按键焦点会**。
            //   不设这个标志时，这一层会抢走返回键 —— 而系统权限窗里"返回"等于拒绝，
            //   抢走就等于让用户按了没反应。加了这个标志，返回键照旧交给系统处理。
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.FILL }
        runCatching {
            w.addView(v, lp)
            overlay = v
        }.onFailure {
            Log.w(TAG, "addView failed: ${it.message}")
            dismiss()
        }
    }

    private fun allowOnce() = tap(nodeAllow)

    private fun denyOnce() = tap(nodeDeny)

    /**
     * 转发一次点击。
     *
     * ★ 顺序很关键：先撤掉自己这一层，再点原按钮。
     *   反过来的话，原窗口被盖着，某些 ROM 会把"被遮挡时的点击"当成无效事件丢掉。
     */
    private fun tap(node: AccessibilityNodeInfo?) {
        dismiss()
        if (node == null) return
        runCatching {
            if (!node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                // 按钮节点本身不可点（外面还包了一层可点容器）时，往上找一层再试。
                var p = node.parent
                var depth = 0
                while (p != null && depth < 4) {
                    if (p.isClickable &&
                        p.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    ) return
                    p = p.parent
                    depth++
                }
                Log.w(TAG, "click forwarded but returned false")
            }
        }.onFailure { Log.w(TAG, "click failed: ${it.message}") }
    }

    /** 撤掉覆盖层。幂等，任何异常路径都能安全调用。 */
    private fun dismiss() {
        val v = overlay ?: return
        overlay = null
        nodeAllow = null
        nodeDeny = null
        runCatching { wm?.removeView(v) }
        runCatching { v.clearAnimation() }
    }

    override fun onInterrupt() {
        dismiss()
    }

    override fun onDestroy() {
        dismiss()
        super.onDestroy()
    }
}
