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

@Composable
internal fun rememberAppNavigation(initialRoute: String): AppNavigation =
    rememberSaveable(saver = AppNavigation.Saver) {
        AppNavigation(NavigationState(route = initialRoute))
    }
