package com.umbra.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.navigation.NavController
import com.umbra.app.ui.Screen

/** Pages reachable from the Settings list. */
enum class SettingsPage {
    Relays,
    BlossomServers,
    NetworkUsage,
    FeedFilters,
    Appearance,
    DeveloperOptions,
    AppResourceUsage,
    DbInspector
}

/**
 * Screen-level navigation by intent. Screens call these instead of holding a `NavController`
 * and building routes, so how destinations are arranged (one stack today, per-tab stacks in a
 * bottom-bar shell) is decided in one place and screens don't change with it.
 */
@Stable
interface AppNavigator {
    /** Pops the current screen; false when there was nothing to pop. */
    fun back(): Boolean

    /** Pops the current screen, or goes to the home feed when it was the last one. */
    fun backOrHome()

    fun openThread(eventId: String)
    fun openProfile(pubkey: String)
    fun openHashtag(tag: String)
    fun compose()
    fun reply(eventId: String)
    fun quote(eventId: String)
    fun openNotifications()
    fun openBookmarks()
    fun openFollowSets()
    fun openReadLater()
    fun openEditProfile()
    fun openRelays()
    fun openRelayDetails(relayId: String)
    fun openRelayManagement(relayId: String)
    fun openActiveSubscriptions()
    fun openFeedFilters()
    fun openFeedFilterEdit()
    fun openMuteList()
    fun openEmojiPacks()
    fun openSettings()
    fun openSettingsPage(page: SettingsPage)

    /** Signed in: on to the Tor gate, with login dropped from the back stack. */
    fun onSignedIn()

    /** Signed out: back to login with the whole back stack cleared. */
    fun onSignedOut()
}

@Composable
fun rememberAppNavigator(navController: NavController): AppNavigator =
    remember(navController) { NavControllerAppNavigator(navController) }

private class NavControllerAppNavigator(private val nav: NavController) : AppNavigator {
    override fun back(): Boolean = nav.popBackStack()

    override fun backOrHome() {
        if (!nav.popBackStack()) nav.navigate(Screen.Feed.route) { launchSingleTop = true }
    }

    override fun openThread(eventId: String) = nav.navigate(Screen.Thread.forEvent(eventId))
    override fun openProfile(pubkey: String) = nav.navigate(Screen.Profile.forPubkey(pubkey))
    override fun openHashtag(tag: String) = nav.navigate(Screen.Hashtag.forTag(tag))
    override fun compose() = nav.navigate(Screen.Composer.new())
    override fun reply(eventId: String) = nav.navigate(Screen.Composer.reply(eventId))
    override fun quote(eventId: String) = nav.navigate(Screen.Composer.quote(eventId))
    override fun openNotifications() = nav.navigate(Screen.Notifications.route)
    override fun openBookmarks() = nav.navigate(Screen.Bookmarks.route)
    override fun openFollowSets() = nav.navigate(Screen.FollowSets.route)
    override fun openReadLater() = nav.navigate(Screen.ReadLater.route)
    override fun openEditProfile() = nav.navigate(Screen.EditProfile.route)
    override fun openRelays() = nav.navigate(Screen.RelayConfig.route)
    override fun openRelayDetails(relayId: String) = nav.navigate(Screen.RelayDetails.forRelay(relayId))
    override fun openRelayManagement(relayId: String) = nav.navigate(Screen.RelayManagement.forRelay(relayId))
    override fun openActiveSubscriptions() = nav.navigate(Screen.ActiveSubscriptions.route)
    override fun openFeedFilters() = nav.navigate(Screen.FeedConfig.route)
    override fun openFeedFilterEdit() = nav.navigate(Screen.FeedFilterEdit.route)
    override fun openMuteList() = nav.navigate(Screen.MuteList.route)
    override fun openEmojiPacks() = nav.navigate(Screen.EmojiPacks.route)
    override fun openSettings() = nav.navigate(Screen.Settings.route) { launchSingleTop = true }

    override fun openSettingsPage(page: SettingsPage) = nav.navigate(
        when (page) {
            SettingsPage.Relays -> Screen.RelayConfig.route
            SettingsPage.BlossomServers -> Screen.BlossomServers.route
            SettingsPage.NetworkUsage -> Screen.NetworkUsage.route
            SettingsPage.FeedFilters -> Screen.FeedConfig.route
            SettingsPage.Appearance -> Screen.Appearance.route
            SettingsPage.DeveloperOptions -> Screen.DeveloperOptions.route
            SettingsPage.AppResourceUsage -> Screen.AppResourceUsage.route
            SettingsPage.DbInspector -> Screen.DbInspector.route
        }
    )

    override fun onSignedIn() = nav.navigate(Screen.TorGate.route) {
        popUpTo(Screen.Login.route) { inclusive = true }
    }

    override fun onSignedOut() = nav.navigate(Screen.Login.route) {
        popUpTo(0) { inclusive = true }
        launchSingleTop = true
    }
}
