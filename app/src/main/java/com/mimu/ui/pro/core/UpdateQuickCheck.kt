package com.mimu.ui.pro.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import com.mimu.ui.pro.BuildConfig

/**
 * UpdateQuickCheck —— 关于页点击版本号触发的手动更新检查（2027-01-01）。
 *
 * 流程：
 *   点击版本号 → 弹出「正在检查更新中…」→ 请求云端全部发行版：
 *     · 命中重要更新：立即激活强制更新页并关闭提示；
 *     · 有普通新版本：通过 UpdateMismatch.offer 弹出对应风格的更新弹窗；
 *     · 已是最新：提示「当前你已是最新版本」。
 * 设置里的「应用更新」入口已移除，应用更新检查统一由这里触发。
 */
object UpdateQuickCheck {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class Latest(val message: String = "当前你已是最新版本") : State
        data class Error(val message: String) : State
    }

    val state = mutableStateOf<State>(State.Idle)

    @Volatile private var fetching = false

    fun start(c: Context) {
        if (fetching) return
        fetching = true
        state.value = State.Checking
        val app = c.applicationContext
        val prefs = app.getSharedPreferences("mimu_settings", Context.MODE_PRIVATE)
        val repo = prefs.getString(UpdateChecker.KEY_REPO, "").orEmpty().ifBlank { "Criwoma/MIMU-Pro" }
        Thread({
            try {
                val res = UpdateChecker.checkAll(
                    repo,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                    AutoUpdate.installedAtMs(app)
                )
                Handler(Looper.getMainLooper()).post {
                    fetching = false
                    res.onSuccess { r ->
                        when {
                            r.urgent != null -> {
                                CriticalUpdate.activate(app, r.urgent)
                                state.value = State.Idle
                            }
                            r.candidate != null -> {
                                UpdateMismatch.offer(r.candidate)
                                state.value = State.Idle
                            }
                            else -> state.value = State.Latest()
                        }
                    }.onFailure { t ->
                        Log.w("MIMUPro/QuickUpdate", "检查更新失败：${t.message}")
                        state.value = State.Error(t.message ?: "检查失败")
                    }
                }
            } catch (t: Throwable) {
                Handler(Looper.getMainLooper()).post {
                    fetching = false
                    state.value = State.Error(t.message ?: "检查失败")
                }
            }
        }, "quick-update-check").start()
    }

    fun dismiss() {
        if (state.value !is State.Checking) state.value = State.Idle
    }
}
