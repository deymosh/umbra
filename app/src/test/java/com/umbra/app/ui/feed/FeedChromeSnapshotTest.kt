package com.umbra.app.ui.feed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import com.umbra.app.ui.components.ErrorBanner
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.SnapshotHost
import com.umbra.app.ui.snapshot.PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import android.app.Application
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The feed's chrome (top bar, banner, notes) assembled the way FeedScreen lays it out; the
 * bottom bar and drawer around it are NavShellSnapshotTest's. Lives in the feed package because
 * FeedTopBar is internal to it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class FeedChromeSnapshotTest {
    @Test
    fun coldStart() {
        snapshot("FeedChrome_coldStart") {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    FeedTopBar(
                        currentProfile = SnapshotFixtures.bob,
                        currentPubkey = SnapshotFixtures.BOB,
                        relayCount = 0,
                        isConnected = false,
                        isTorConnected = false,
                        isTorStarting = true,
                        feedSwitcher = FeedSwitcherFixtures.following,
                        onSwitchFeed = {},
                        onAvatarClick = {}
                    )
                    com.umbra.app.ui.components.EmptyState(
                        title = androidx.compose.ui.res.stringResource(com.umbra.app.R.string.no_events_yet),
                        message = androidx.compose.ui.res.stringResource(com.umbra.app.R.string.connecting_relays),
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    @Test
    fun feedScreen() {
        snapshot("FeedChrome_feedScreen") {
            SnapshotHost {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        FeedTopBar(
                            currentProfile = SnapshotFixtures.bob,
                            currentPubkey = SnapshotFixtures.BOB,
                            relayCount = 14,
                            isConnected = true,
                            isTorConnected = true,
                            isTorStarting = false,
                            feedSwitcher = FeedSwitcherFixtures.following,
                            onSwitchFeed = {},
                            onAvatarClick = {}
                        )
                        ErrorBanner(message = "relay.damus.io stopped responding. Tap for details.", onDismiss = {}, onClick = {})
                        SnapshotFixtures.feed.forEach { (event, profile) ->
                            EventCard(
                                event = event,
                                userProfile = profile,
                                replyToProfile = if (event == SnapshotFixtures.reply) SnapshotFixtures.alice else null,
                                userRepository = SnapshotFixtures.userRepository,
                                torDataSourceFactory = SnapshotFixtures.tors,
                                replyCount = 12,
                                reactionCount = if (event == SnapshotFixtures.textNote) 1_348 else 7,
                                repostCount = 21,
                                isLiked = event == SnapshotFixtures.textNote,
                                isReposted = event == SnapshotFixtures.shortNote,
                                currentUserPubkey = SnapshotFixtures.BOB,
                                animateAvatars = false
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun topBarStates() {
        snapshot("FeedChrome_topBarStates") {
            SnapshotHost {
                Column(Modifier.fillMaxWidth()) {
                    FeedTopBar(SnapshotFixtures.bob, SnapshotFixtures.BOB, 14, true, true, false, FeedSwitcherFixtures.following, {}, {})
                    FeedTopBar(SnapshotFixtures.bob, SnapshotFixtures.BOB, 14, false, false, true, FeedSwitcherFixtures.following, {}, {})
                    FeedTopBar(null, null, 0, false, false, false, FeedSwitcherFixtures.readOnly, {}, {})
                }
            }
        }
    }
}
