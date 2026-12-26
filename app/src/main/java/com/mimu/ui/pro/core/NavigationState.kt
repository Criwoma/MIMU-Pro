package com.mimu.ui.pro.core

/** App page history. Tab changes start a new history; Back always pops one page. */
data class NavigationState(
    val route: String = "",
    val tab: Int = 0,
    val backStack: List<String> = emptyList(),
    val forward: Boolean = true
) {
    fun open(target: String): NavigationState = when {
        target == route -> this
        target.isEmpty() -> root()
        else -> copy(route = target, backStack = backStack + route, forward = true)
    }

    fun back(): NavigationState = copy(
        route = backStack.lastOrNull().orEmpty(),
        backStack = backStack.dropLast(1),
        forward = false
    )

    fun root(): NavigationState = copy(route = "", backStack = emptyList(), forward = false)

    fun selectTab(index: Int): NavigationState = copy(
        tab = index.coerceAtLeast(0), route = "", backStack = emptyList(), forward = true
    )
}
