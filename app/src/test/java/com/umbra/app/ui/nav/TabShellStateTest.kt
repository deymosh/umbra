package com.umbra.app.ui.nav

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import com.umbra.app.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tab switching against a real NavHost laid out like the app's: the shell graph, one nested graph
 * per tab, and a detail destination declared once outside the tabs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TabShellStateTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var nav: NavHostController
    private lateinit var shell: TabShellState
    private val reselected = mutableListOf<UmbraTab>()

    @Before
    fun setUp() {
        compose.setContent {
            nav = rememberNavController()
            shell = rememberTabShellState(nav)
            val entry by nav.currentBackStackEntryAsState()
            LaunchedEffect(entry?.destination) { entry?.destination?.let(shell::onDestinationChanged) }
            LaunchedEffect(shell) { shell.reselections.collect { reselected += it } }
            NavHost(nav, startDestination = Screen.Main.route) {
                navigation(startDestination = Screen.HomeTab.route, route = Screen.Main.route) {
                    UmbraTab.entries.forEach { tab ->
                        navigation(startDestination = tab.root.route, route = tab.graph.route) {
                            composable(tab.root.route) { Text(tab.name) }
                        }
                    }
                    composable(DETAIL) { Text("detail") }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun act(block: () -> Unit) {
        compose.runOnIdle(block)
        compose.waitForIdle()
    }

    private fun openDetail(id: String) = act { nav.navigate("detail/$id") }

    private val route get() = nav.currentDestination?.route
    private val detailId get() = nav.currentBackStackEntry?.arguments?.getString("id")

    @Test
    fun `switching tabs keeps each tab's own stack`() {
        openDetail("a")
        act { shell.selectTab(UmbraTab.Notifications) }
        assertEquals(Screen.Notifications.route, route)
        assertEquals(UmbraTab.Notifications, shell.selectedTab)

        openDetail("b")
        act { shell.selectTab(UmbraTab.Home) }
        assertEquals(DETAIL, route)
        assertEquals("a", detailId)
        assertEquals(UmbraTab.Home, shell.selectedTab)

        act { shell.selectTab(UmbraTab.Notifications) }
        assertEquals("b", detailId)
    }

    @Test
    fun `tapping the selected tab pops to its root, then asks it to scroll up`() {
        act { shell.selectTab(UmbraTab.Bookmarks) }
        openDetail("a")
        openDetail("b")

        act { shell.selectTab(UmbraTab.Bookmarks) }
        assertEquals(Screen.Bookmarks.route, route)
        assertEquals(emptyList<UmbraTab>(), reselected)

        act { shell.selectTab(UmbraTab.Bookmarks) }
        assertEquals(listOf(UmbraTab.Bookmarks), reselected)
    }

    @Test
    fun `only the entry a tab switch lands on is marked as one`() {
        act { shell.selectTab(UmbraTab.Notifications) }
        val landed = nav.currentBackStackEntry?.id
        assertEquals(landed, shell.tabSwitchEntryId)

        openDetail("a")
        assertNotEquals(nav.currentBackStackEntry?.id, shell.tabSwitchEntryId)
    }

    @Test
    fun `back from another tab's root lands on Home`() {
        act { shell.selectTab(UmbraTab.Profile) }
        act { nav.popBackStack() }
        assertEquals(Screen.Feed.route, route)
        assertEquals(UmbraTab.Home, shell.selectedTab)
    }

    @Test
    fun `a detail pushed from a tab keeps that tab selected`() {
        act { shell.selectTab(UmbraTab.Notifications) }
        openDetail("a")
        assertEquals(UmbraTab.Notifications, shell.selectedTab)
        act { nav.popBackStack() }
        assertEquals(Screen.Notifications.route, route)
    }

    @Test
    fun `clearing saved tabs starts each tab fresh`() {
        act { shell.selectTab(UmbraTab.Notifications) }
        openDetail("a")
        act { shell.selectTab(UmbraTab.Home) }
        act { shell.clearSavedTabs() }

        act { shell.selectTab(UmbraTab.Notifications) }
        assertEquals(Screen.Notifications.route, route)
    }

    private companion object {
        const val DETAIL = "detail/{id}"
    }
}
