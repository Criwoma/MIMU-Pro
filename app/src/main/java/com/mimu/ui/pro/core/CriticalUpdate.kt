package com.mimu.ui.pro.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import com.mimu.ui.pro.BuildConfig

/**
 * CriticalUpdate —— 强制更新（2026-12-04）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  规则（默认开启，且不提供关闭入口）
 * ══════════════════════════════════════════════════════════════════════
 *  1. 远端最新发行版的正文里出现「此版本为重要更新」这句 → 该版本是强制版本；
 *  2. 只要它比本机版本新，用户不装新版就无法继续使用（全屏遮罩，无关闭）；
 *  3. 存在多个重要版本时，以**版本号最大**的那个为准 —— 这条不需要额外逻辑，
 *     因为 [UpdateChecker.latest] 本来就是拉全量再按版本比较取最大，
 *     不会因为接口返回顺序而选到旧的；
 *  4. 判断"是否需要"时每次都重新比版本（不是一次缓存布尔值）：
 *     用户装完新版后 `BuildConfig.VERSION_NAME` 变了，遮罩自动消失。
 *
 * ★ 为什么不给开关：这是使用者的明确要求 —— 重要更新属于必须落地的修复，
 *   给了开关就等于给了"跳过"的口子。界面里也不做任何"稍后"按钮。
 */
object CriticalUpdate {

    private const val TAG = "MIMUPro/Critical"
    private const val DEFAULT_REPO = "Criwoma/MIMU-Pro"
    private const val PREF = "mimu_settings"
    private const val K_REPO = "update_repo"

    /**
     * 已确认的强制版本；null 表示没有（或还没查过）。
     * ★ 2027-01-01：改为 Compose State，检测到重要更新后主界面立即重组显示强制更新页，
     *   不用等下一次冷启动（这正是之前「检测到重要更新却不能更新」的根因）。
     */
    val pendingState = mutableStateOf<UpdateChecker.Release?>(null)
    val pending: UpdateChecker.Release? get() = pendingState.value

    /** 是否已经完成过一次检查（Compose State：检查结束后主界面可立即收起旧缓存锁）。 */
    val checkedState = mutableStateOf(false)
    val checked: Boolean get() = checkedState.value

    /** 应用内检查发现重要更新时立即激活（关于页版本号点击检查走这里）。 */
    fun activate(c: Context, release: UpdateChecker.Release) {
        val app = c.applicationContext
        pendingState.value = release
        checkedState.value = true
        saveCache(app, release)
        Log.i(
            TAG,
            "激活重要更新锁：${release.tag} versionCode=${release.versionCode ?: 0} apk=${release.apkUrl}"
        )
    }

    /** 用户可以在更新页改仓库；没改就用默认。 */
    fun repo(c: Context): String =
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(K_REPO, null)
            ?.ifBlank { null }
            ?: DEFAULT_REPO

    // ── 缓存（2026-12-04）──────────────────────────────────────────
    //  ★ 为什么必须落盘：
    //    启动时就要决定"渲染主界面还是渲染强制更新锁"，而那时代码还没跑完网络请求。
    //    所以把上一次查到的强制版本存下来，下次启动**同步**读它 —— 有就先锁住，
    //    后台再确认一次（网络失败也不会误放行）。
    private const val K_CRIT_TAG = "crit_tag"
    private const val K_CRIT_CODE = "crit_code"
    private const val K_CRIT_NAME = "crit_name"
    private const val K_CRIT_URL = "crit_url"
    private const val K_CRIT_APK = "crit_apk"
    private const val K_CRIT_SIZE = "crit_size"
    private const val K_CRIT_PAGE = "crit_page"
    private const val K_CRIT_NOTES = "crit_notes"

    /** 上次真正发起网络检查的时间戳（节流用）。 */
    private const val K_LAST_CHECK = "crit_last_check"

    /** 检查间隔：一小时。GitHub 未认证限额 60 次/小时，留足余量。 */
    private const val CHECK_INTERVAL_MS = 60L * 60L * 1000L

    /** 同步读缓存；版本已经追平就返回 null 并顺手清掉。 */
    fun cached(c: Context): UpdateChecker.Release? {
        val p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val tag = p.getString(K_CRIT_TAG, null)?.takeIf { it.isNotBlank() } ?: return null
        val code = p.getInt(K_CRIT_CODE, 0).takeIf { it > 0 }
        if (!UpdateJudge.isUpdateAvailable(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, tag, code)) {
            // 已经装上新版：缓存作废，别让旧锁继续挡着
            p.edit()
                .remove(K_CRIT_TAG).remove(K_CRIT_CODE).remove(K_CRIT_NAME).remove(K_CRIT_URL)
                .remove(K_CRIT_APK).remove(K_CRIT_SIZE).remove(K_CRIT_PAGE)
                .remove(K_CRIT_NOTES)
                .apply()
            return null
        }
        return UpdateChecker.Release(
            tag = tag,
            name = p.getString(K_CRIT_NAME, tag).orEmpty(),
            pageUrl = p.getString(K_CRIT_PAGE, "").orEmpty(),
            notes = p.getString(K_CRIT_NOTES, "").orEmpty(),
            apkUrl = p.getString(K_CRIT_URL, "").orEmpty(),
            apkName = p.getString(K_CRIT_APK, "").orEmpty(),
            apkSize = p.getLong(K_CRIT_SIZE, 0L),
            versionCode = code,
            critical = true
        )
    }

    private fun saveCache(c: Context, r: UpdateChecker.Release?) {
        val e = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
        if (r == null) {
            e.remove(K_CRIT_TAG).remove(K_CRIT_CODE).remove(K_CRIT_NAME).remove(K_CRIT_URL)
                .remove(K_CRIT_APK).remove(K_CRIT_SIZE).remove(K_CRIT_PAGE)
                .remove(K_CRIT_NOTES)
        } else {
            e.putString(K_CRIT_TAG, r.tag)
                .putInt(K_CRIT_CODE, r.versionCode ?: 0)
                .putString(K_CRIT_NAME, r.name)
                .putString(K_CRIT_URL, r.apkUrl)
                .putString(K_CRIT_APK, r.apkName)
                .putLong(K_CRIT_SIZE, r.apkSize)
                .putString(K_CRIT_PAGE, r.pageUrl)
                .putString(K_CRIT_NOTES, r.notes)
        }
        e.apply()
    }

    /**
     * 后台检查一次。不阻塞 UI，失败静默（网络问题不该把应用锁死）。
     *
     * ★ 2026-12-05：加节流。
     *   这个方法挂在每次 onCreate 上，而 GitHub 未认证的 API 限额是 60 次/小时 ——
     *   频繁开关应用（调试、误触、被杀后重启）很容易把额度打光，
     *   之后所有请求都返回 403，看起来就像"检查更新坏了"。
     *   所以同一个小时内只真正发一次请求，其余直接复用上次结论。
     */
    fun checkAsync(c: Context, onResult: (UpdateChecker.Release?) -> Unit = {}) {
        val app = c.applicationContext
        // 重要更新检查不再依赖 Wi‑Fi：应用更新手动触发方式改了，但重要更新检测必须始终可用。
        val prefs = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(K_LAST_CHECK, 0L)
        // 已有内存结论（本次进程内查过）也直接复用
        if (checked && now - last < CHECK_INTERVAL_MS) {
            onResult(pending)
            return
        }
        if (last > 0 && now - last < CHECK_INTERVAL_MS) {
            // 一小时内查过了：直接用磁盘里的结论，不再打接口
            val cachedHit = cached(app)
            pendingState.value = cachedHit
            checkedState.value = true
            onResult(pending)
            return
        }
        prefs.edit().putLong(K_LAST_CHECK, now).apply()

        Thread {
            val result = runCatching {
                UpdateChecker.checkAll(
                    repo(app),
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                    AutoUpdate.installedAtMs(app)
                ).getOrNull()
            }.getOrNull()

            // 2027-01-01：紧急更新不再只看「最新版是否带重要更新标记」。
            // checkAll 会把云端所有紧急版本列出来，逐个对比版本名、内部版本号、发布日期，
            // 选出比本机新的那个；日志里会输出「激活紧急更新」记录。
            val urgent = result?.urgent
            Log.i(
                TAG,
                "重要更新检查完成：urgent=${urgent?.tag ?: "无"} apk=${urgent?.apkUrl ?: "-"} " +
                    "code=${urgent?.versionCode ?: 0}"
            )
            Handler(Looper.getMainLooper()).post {
                pendingState.value = urgent
                checkedState.value = true
                // 落盘：下次冷启动要能同步判断出"该不该锁"
                saveCache(app, urgent)
                onResult(urgent)
            }
        }.start()
    }

    /**
     * 当前是否必须更新。
     *
     * 每次都重新比版本：装完新版、进程重启之后这里会立刻返回 false，
     * 不需要额外清缓存。
     *
     * 先看内存里的检查结果，没有就退回磁盘缓存 —— 冷启动时网络还没回来，
     * 靠缓存也能把界面先锁住（宁可多锁一次，也不能放过一个必须装的修复）。
     */
    fun blocked(c: Context): Boolean {
        pending?.let {
            return UpdateJudge.isUpdateAvailable(
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
                it.tag,
                it.versionCode
            )
        }
        return cached(c) != null
    }

    /** 供测试/调试：手动清空（正式流程不使用）。 */
    fun reset() {
        pendingState.value = null
        checkedState.value = false
    }
}
