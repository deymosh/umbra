package com.umbra.app.ui.relay

import android.app.Application
import androidx.compose.runtime.Composable
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A relay page: one relay's notes, read from that relay only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class RelayFeedSnapshotTest {

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun visit() = snapshot("RelayFeed_visit") {
        Content(
            RelayFeedState(
                relayUrl = "wss://relay.averyveryverylongrelaydomainname.example",
                name = "relay.averyveryverylongrelaydomainname.example",
                isInRelayList = false,
                connection = RelayFeedConnection.CONNECTED,
                notes = listOf(
                    SnapshotFixtures.shortNote,
                    SnapshotFixtures.nsfwNote
                ),
                profiles = mapOf(
                    SnapshotFixtures.shortNote.pubkey to SnapshotFixtures.bob,
                    SnapshotFixtures.nsfwNote.pubkey to SnapshotFixtures.alice
                ),
                isLoading = false
            ),
            isFavorite = false
        )
    }

    @Test
    fun ownRelay() = snapshot("RelayFeed_own") {
        Content(
            RelayFeedState(
                relayUrl = "wss://nos.lol",
                name = "nos.lol",
                connection = RelayFeedConnection.CONNECTED,
                notes = listOf(SnapshotFixtures.shortNote),
                profiles = mapOf(SnapshotFixtures.shortNote.pubkey to SnapshotFixtures.bob),
                // Not isLoadingMore: its spinner animates forever, so the snapshot never goes idle.
                isLoading = false
            ),
            isFavorite = true
        )
    }

    @Test
    fun connecting() = snapshot("RelayFeed_connecting") {
        Content(RelayFeedState(relayUrl = "wss://nostr.example", name = "nostr.example", isInRelayList = false), isFavorite = false)
    }

    @Test
    fun unreachable() = snapshot("RelayFeed_unreachable") {
        Content(
            RelayFeedState(
                relayUrl = "wss://nostr.example",
                name = "nostr.example",
                isInRelayList = false,
                connection = RelayFeedConnection.UNREACHABLE,
                isLoading = false
            ),
            isFavorite = false
        )
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun blocked() = snapshot("RelayFeed_blocked") {
        Content(
            RelayFeedState(
                relayUrl = "wss://relay.averyveryverylongrelaydomainname.example",
                name = "relay.averyveryverylongrelaydomainname.example",
                isInRelayList = false,
                isBlocked = true,
                isLoading = false
            ),
            isFavorite = false
        )
    }

    @Composable
    private fun Content(state: RelayFeedState, isFavorite: Boolean) = RelayFeedContent(
        state = state,
        isFavorite = isFavorite,
        canEditFavorite = !state.isBlocked,
        canEditBlock = true,
        userRepository = SnapshotFixtures.userRepository,
        dataSourceFactory = SnapshotFixtures.tors,
        currentUserPubkey = null,
        onNavigateBack = {}, onToggleFavorite = {}, onLoadOlder = {},
        onOpenThread = {}, onOpenProfile = {}, onLike = { _, _, _ -> false }, onRepost = {},
        onQuote = {}, onShare = {}, onReply = {}, getEventJson = { "" },
        animateAvatars = false
    )
}
