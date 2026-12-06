package com.umbra.app.ui.hashtag

import android.app.Application
import androidx.compose.foundation.layout.Column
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class HashtagSnapshotTest {

    @Test
    fun followButton() = snapshot("Hashtag_follow") {
        Column {
            HashtagTopBar(tag = "nostr", isFollowed = false, isMuted = false, canEdit = true, onNavigateBack = {}, onToggleFollow = {}, onToggleMute = {})
            HashtagTopBar(tag = "photography", isFollowed = true, isMuted = false, canEdit = true, onNavigateBack = {}, onToggleFollow = {}, onToggleMute = {})
            HashtagTopBar(
                tag = "averyveryverylonghashtagthatkeepsgoingpastthewidth",
                isFollowed = false,
                isMuted = false,
                canEdit = true,
                onNavigateBack = {},
                onToggleFollow = {},
                onToggleMute = {}
            )
            HashtagTopBar(tag = "airdrop", isFollowed = false, isMuted = true, canEdit = true, onNavigateBack = {}, onToggleFollow = {}, onToggleMute = {})
            HashtagTopBar(tag = "readonly", isFollowed = false, isMuted = false, canEdit = false, onNavigateBack = {}, onToggleFollow = {}, onToggleMute = {})
        }
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun page() = snapshot("Hashtag_page") {
        Content(
            HashtagState(
                tag = "eclipse",
                notes = listOf(
                    HashtagNote(SnapshotFixtures.shortNote),
                    HashtagNote(SnapshotFixtures.textNote, veiled = true)
                ),
                profiles = mapOf(
                    SnapshotFixtures.shortNote.pubkey to SnapshotFixtures.bob,
                    SnapshotFixtures.textNote.pubkey to SnapshotFixtures.alice
                ),
                isLoading = false,
                isFollowed = true,
                canEdit = true
            )
        )
    }

    @Test
    fun muted() = snapshot("Hashtag_muted") {
        Content(HashtagState(tag = "airdrop", isLoading = false, isMuted = true, canEdit = true))
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun followedHashtags() = snapshot("Hashtag_followed_list") {
        FollowedHashtagsContent(
            state = FollowedHashtagsState(
                tags = listOf(
                    FollowedHashtag("astrophotography", listed = true),
                    FollowedHashtag("eclipse", listed = true),
                    FollowedHashtag("ramen", listed = false),
                    FollowedHashtag("averyveryverylonghashtagthatkeepsgoingpastthewidth", listed = true)
                ),
                isLoading = false,
                canEdit = true
            ),
            onNavigateBack = {}, onOpenHashtag = {}, onFollow = {}, onUnfollow = {}
        )
    }

    @Test
    fun followedHashtagsEmpty() = snapshot("Hashtag_followed_empty") {
        FollowedHashtagsContent(
            state = FollowedHashtagsState(isLoading = false, canEdit = true),
            onNavigateBack = {}, onOpenHashtag = {}, onFollow = {}, onUnfollow = {}
        )
    }

    @Composable
    private fun Content(state: HashtagState) = HashtagContent(
        state = state,
        userRepository = SnapshotFixtures.userRepository,
        dataSourceFactory = SnapshotFixtures.tors,
        currentUserPubkey = null,
        onNavigateBack = {}, onToggleFollow = {}, onToggleMute = {}, onLoadOlder = {},
        onOpenThread = {}, onOpenProfile = {}, onLike = { _, _, _ -> false }, onRepost = {},
        onQuote = {}, onShare = {}, onReply = {}, getEventJson = { "" },
        animateAvatars = false
    )
}
