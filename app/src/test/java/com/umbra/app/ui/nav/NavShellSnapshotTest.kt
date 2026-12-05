package com.umbra.app.ui.nav

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import com.umbra.app.ui.components.EmptyState
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bottom-bar shell at the narrowest common phone width (360dp). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = NARROW_PHONE)
class NavShellSnapshotTest {
    private val signedIn = ShellState(
        signerPubkey = SnapshotFixtures.BOB,
        profile = SnapshotFixtures.bob,
        hasUnreadNotifications = true
    )

    @Test
    fun bottomBar() {
        snapshot("Shell_bottomBar") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                UmbraBottomBar(UmbraTab.entries, UmbraTab.Home, hasUnreadNotifications = true, onSelect = {})
                UmbraBottomBar(UmbraTab.entries, UmbraTab.Search, hasUnreadNotifications = true, onSelect = {})
                UmbraBottomBar(UmbraTab.entries, UmbraTab.Notifications, hasUnreadNotifications = false, onSelect = {})
                UmbraBottomBar(UmbraTab.entries, UmbraTab.Profile, hasUnreadNotifications = false, onSelect = {})
                // Read-only session: no signer, so only the tabs that don't need one.
                UmbraBottomBar(UmbraTab.visibleFor(canSign = false), UmbraTab.Search, hasUnreadNotifications = false, onSelect = {})
            }
        }
    }

    @Test
    fun homeTab() {
        snapshot("Shell_home") {
            UmbraShell(
                shell = rememberTabShellState(rememberNavController()),
                shellState = signedIn,
                userRepository = SnapshotFixtures.userRepository,
                showBottomBar = true,
                showComposeFab = true,
                drawerEnabled = true,
                onCompose = {},
                onDrawerProfile = {},
                onDrawerPeopleLists = {},
                onDrawerReadLater = {},
                onDrawerRelays = {},
                onDrawerFilters = {},
                onDrawerSettings = {},
                onDrawerLogout = {}
            ) {
                // Static content: note cards carry relative timestamps that change with the clock.
                EmptyState(
                    title = "No notes yet",
                    message = "Connecting to your relays over Tor. Notes appear as they arrive.",
                    modifier = Modifier.fillMaxSize().statusBarsPadding()
                )
            }
        }
    }

    @Test
    fun drawer() {
        snapshot("Shell_drawer") {
            UmbraDrawerContent(
                currentProfile = SnapshotFixtures.alice,
                currentPubkey = SnapshotFixtures.ALICE,
                onProfile = {}, onRelays = {}, onFilters = {}, onSettings = {}, onLogout = {},
                userRepository = SnapshotFixtures.userRepository,
                onReadLater = {},
                onPeopleLists = {}
            )
        }
    }

    @Test
    fun drawerAnonymous() {
        snapshot("Shell_drawerAnonymous") {
            UmbraDrawerContent(
                currentProfile = null,
                currentPubkey = null,
                onProfile = {}, onRelays = {}, onFilters = {}, onSettings = {}, onLogout = {},
                onReadLater = {}
            )
        }
    }
}
