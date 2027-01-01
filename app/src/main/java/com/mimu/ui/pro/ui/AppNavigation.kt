package com.mimu.ui.pro.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.mimu.ui.pro.core.NavigationState

internal const val MARKET_SUBMIT_ROUTE = "market-submit"
internal const val MARKET_MINE_ROUTE = "market-mine"
internal const val ROUTE_SYSTEMUI_ENHANCE = "systemui-enhance"

/** Shared, saveable navigation for all three app styles. */
internal class AppNavigation(initial: NavigationState) {
    var state by mutableStateOf(initial)
        private set
    val route get() = state.route
    val tab get() = state.tab
    val forward get() = state.forward
    fun open(target: String) { state = state.open(target) }
    fun back() { state = state.back() }
    fun root() { state = state.root() }
    fun selectTab(index: Int) { state = state.selectTab(index) }

    companion object {
        val Saver = listSaver<AppNavigation, Any>(
            save = { listOf(it.tab, it.route) + it.state.backStack },
            restore = {
                AppNavigation(NavigationState(
                    tab = it[0] as Int,
                    route = it[1] as String,
                    backStack = it.drop(2).map { entry -> entry as String }
                ))
            }
        )
    }
}

/** 解析 tab:sys / tab:look / tab:settings（也接受 tab:0 这类数字下标）。 */
internal fun tabIndexForRoute(target: String): Int? {
    if (!target.startsWith("tab:")) return null
    val key = target.removePrefix("tab:")
    key.toIntOrNull()?.let { if (it in Catalog.groups.indices) return it }
    return Catalog.groups.indexOfFirst { it.key == key }.takeIf { it >= 0 }
}

/** 解析 cat:sys / cat:look / cat:settings 对应的底栏分组下标。 */
internal fun catGroupIndexForRoute(target: String): Int? {
    if (!target.startsWith(Catalog.CAT_PREFIX)) return null
    val key = target.removePrefix(Catalog.CAT_PREFIX)
    return Catalog.groups.indexOfFirst { it.key == key }.takeIf { it >= 0 }
}

/**
 * 三套界面共用的「路由请求落地」逻辑（ADB调试 / 开发者选项跳转 / 公告页全部入口）。
 * 各界面差异只在 tab/cat 的处理上，因此分开封装。
 */
internal fun applyMimuxRoute(navigation: AppNavigation, target: String) {
    when {
        target == "home" || target.isEmpty() -> navigation.root()
        else -> {
            val tabIdx = tabIndexForRoute(target) ?: catGroupIndexForRoute(target)
            if (tabIdx != null) navigation.selectTab(tabIdx) else navigation.open(target)
        }
    }
}

internal fun applyWearRoute(navigation: AppNavigation, target: String) {
    when {
        target == "home" || target.isEmpty() -> navigation.root()
        target.startsWith("tab:") -> {
            val idx = tabIndexForRoute(target)
            val key = Catalog.groups.getOrNull(idx ?: -1)?.key
            if (key != null) navigation.open(Catalog.catRoute(key))
        }
        else -> navigation.open(target)
    }
}

internal fun applyAiRoute(navigation: AppNavigation, target: String) {
    when {
        target == "home" || target.isEmpty() -> navigation.root()
        target.startsWith("tab:") || target.startsWith(Catalog.CAT_PREFIX) -> {
            val idx = tabIndexForRoute(target) ?: catGroupIndexForRoute(target)
            if (idx != null) navigation.selectTab(idx)
        }
        else -> navigation.open(target)
    }
}

@Composable
internal fun rememberAppNavigation(initialRoute: String): AppNavigation =
    rememberSaveable(saver = AppNavigation.Saver) {
        AppNavigation(NavigationState(route = if (initialRoute == "home") "" else initialRoute))
    }
