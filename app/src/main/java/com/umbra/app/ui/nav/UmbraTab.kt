package com.umbra.app.ui.nav

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.graphics.vector.ImageVector
import com.umbra.app.R
import com.umbra.app.ui.Screen

/**
 * The bottom bar's destinations. Each one is a nested navigation graph ([graph]) whose start
 * destination is the tab's root screen ([root]); everything opened from a tab is pushed on top of
 * that tab's own stack, and switching tabs saves and restores those stacks.
 */
enum class UmbraTab(
    val graph: Screen,
    val root: Screen,
    @param:StringRes val label: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    /** Needs a signer: hidden for anonymous read-only sessions. */
    val needsSigner: Boolean
) {
    Home(Screen.HomeTab, Screen.Feed, R.string.tab_home, Icons.Outlined.Home, Icons.Filled.Home, needsSigner = false),
    // Read-only sessions keep it: searching needs no signer.
    Search(Screen.SearchTab, Screen.Search, R.string.tab_search, Icons.Outlined.Search, Icons.Filled.Search, needsSigner = false),
    Notifications(
        Screen.NotificationsTab, Screen.Notifications, R.string.notifications_title,
        Icons.Outlined.Notifications, Icons.Filled.Notifications, needsSigner = true
    ),
    Bookmarks(
        Screen.BookmarksTab, Screen.Bookmarks, R.string.bookmarks_title,
        Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks, needsSigner = true
    ),
    Profile(Screen.ProfileTab, Screen.OwnProfile, R.string.menu_profile, Icons.Outlined.Person, Icons.Filled.Person, needsSigner = true);

    companion object {
        /** The tabs a session shows: all of them with a signer, Home and Search without one. */
        fun visibleFor(canSign: Boolean): List<UmbraTab> = entries.filter { canSign || !it.needsSigner }

        fun forRoute(route: String?): UmbraTab? = entries.firstOrNull { it.graph.route == route || it.root.route == route }
    }
}
