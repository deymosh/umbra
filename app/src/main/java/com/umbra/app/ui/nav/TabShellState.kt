package com.umbra.app.ui.nav

import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import com.umbra.app.ui.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * The bottom-bar shell's navigation state: which tab is selected, the shared drawer, and tab
 * switching with one saved back stack per tab.
 *
 * Detail screens (thread, profile, hashtag, settings…) are declared once, outside the tab graphs,
 * and pushed onto whichever tab is selected, so the current destination alone can't say which
 * tab it belongs to. [selectedTab] is therefore tracked here: set on every tab switch and
 * whenever the current destination sits inside a tab graph (a tab root, or a back press landing
 * on one).
 */
@Stable
class TabShellState internal constructor(
    private val navController: NavController,
    val drawerState: DrawerState,
    private val scope: CoroutineScope,
    selectedTabState: MutableState<UmbraTab>
) {
    var selectedTab: UmbraTab by selectedTabState
        private set

    private val _reselections = MutableSharedFlow<UmbraTab>(extraBufferCapacity = 1)

    /**
     * The back-stack entry the latest tab switch landed on, so the NavHost can fade that change
     * instead of sliding it like a push. Entry ids are unique, so it can't match a later push.
     */
    var tabSwitchEntryId: String? = null
        private set

    /** A tap on the selected tab while its root is showing: the root scrolls back to the top. */
    val reselections: Flow<UmbraTab> = _reselections.asSharedFlow()

    /**
     * Switches to [tab], restoring the stack it had when the user left it. Tapping the selected
     * tab pops back to its root, or, already there, asks the root to scroll to the top.
     */
    fun selectTab(tab: UmbraTab) {
        if (tab == selectedTab) {
            if (navController.currentDestination?.route == tab.root.route) {
                _reselections.tryEmit(tab)
            } else if (!navController.popBackStack(tab.root.route, inclusive = false)) {
                navigateToTab(tab)
            }
            return
        }
        selectedTab = tab
        navigateToTab(tab)
    }

    private fun navigateToTab(tab: UmbraTab) {
        navController.navigate(tab.graph.route) {
            // Home's root is the shell's start destination: popping to it (not past it) leaves Home
            // at the bottom of every stack, so back from another tab's root returns Home.
            popUpTo(Screen.Feed.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        tabSwitchEntryId = navController.currentBackStackEntry?.id
    }

    /** Keeps [selectedTab] in step with back presses and restored stacks. */
    fun onDestinationChanged(destination: NavDestination) {
        destination.hierarchy.firstNotNullOfOrNull { UmbraTab.forRoute(it.route) }?.let { selectedTab = it }
    }

    /** Drops every tab's saved stack (sign-out) so the next session starts clean on Home. */
    fun clearSavedTabs() {
        UmbraTab.entries.forEach { navController.clearBackStack(it.graph.route) }
        selectedTab = UmbraTab.Home
    }

    fun openDrawer() {
        scope.launch { drawerState.open() }
    }

    fun closeDrawer() {
        scope.launch { drawerState.close() }
    }
}

@Composable
fun rememberTabShellState(navController: NavController): TabShellState {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Saveable: after process death the restored back stack still knows each tab's stack, and the
    // bar must light the tab the user was on, not Home.
    val selectedTab = rememberSaveable { mutableStateOf(UmbraTab.Home) }
    return remember(navController, drawerState, scope) {
        TabShellState(navController, drawerState, scope, selectedTab)
    }
}
