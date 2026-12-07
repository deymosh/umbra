package com.umbra.app.ui.profile

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import com.umbra.app.ui.common.ImmutableMapSnapshot
import com.umbra.app.ui.feed.EventCard
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.snapshot
import com.umbra.app.domain.profile.UserProfile
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The profile header, pinned tab bar and first rows, assembled as ProfileScreen lays them out. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class ProfileSnapshotTest {

    private fun countFor(tab: ProfileTab) = when (tab) {
        ProfileTab.NOTES -> 342
        ProfileTab.FOLLOWS -> 128
        ProfileTab.FOLLOWERS -> 1_204
        else -> 12
    }

    private fun render(name: String, isOwn: Boolean, following: Boolean, profile: UserProfile = SnapshotFixtures.alice) = snapshot(name) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                ProfileHero(
                    profile = profile,
                    pubkey = SnapshotFixtures.ALICE,
                    canSign = true,
                    isOwnProfile = isOwn,
                    isFollowing = following,
                    isFollowActionInFlight = false,
                    followersCount = 1_204,
                    followingCount = 128,
                    onFollowingClick = {},
                    onFollowersClick = {},
                    onToggleFollow = {},
                    onEditProfile = {},
                    npub = "npub1a2b3c4d5e6f70718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f9",
                    onCopyHex = {},
                    onCopyNpub = {},
                    onWebsiteClick = {},
                    onBioUrlClick = {},
                    userRepository = SnapshotFixtures.userRepository
                )
                ProfileTabBar(
                    tabs = profileTabs(isOwnProfile = isOwn, hasMedia = true),
                    selectedIndex = 0,
                    countFor = ::countFor,
                    onSelect = {}
                )
                // The Notes tab opens with the author's pinned note.
                EventCard(
                    event = SnapshotFixtures.textNote,
                    userProfile = SnapshotFixtures.alice,
                    userRepository = SnapshotFixtures.userRepository,
                    torDataSourceFactory = SnapshotFixtures.tors,
                    replyCount = 4,
                    reactionCount = 58,
                    repostCount = 9,
                    showPinnedBanner = true,
                    animateAvatars = false
                )
            }
            ProfileTopOverlay(title = "Alice Moreau", collapseFraction = 0f, onBack = {}, onMenu = {})
        }
    }

    @Test
    fun otherPerson() = render("Profile_other", isOwn = false, following = false)

    @Test
    fun ownProfile() = render("Profile_own", isOwn = true, following = false)

    @Test
    fun emojiNameHeader() = render("Profile_emoji_name", isOwn = false, following = false, profile = SnapshotFixtures.aliceEmoji)

    @Test
    @Config(qualifiers = NARROW_PHONE)
    // A short bio: the fixture's long one sits on the 360dp collapse threshold, where "Show more"
    // comes and goes between runs; this shot is about the hero buttons and the tab row.
    fun otherPersonNarrow() = render(
        "Profile_other_narrow",
        isOwn = false,
        following = true,
        profile = SnapshotFixtures.alice.copy(about = "Cryptographer. Night-sky photographer.")
    )

    /** The Media tab: a picture set, a video with and without a still, a veiled post. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun mediaGrid() = snapshot("Profile_media_narrow") {
        val items = listOf(
            ProfileMediaItem("m1", 9, "https://i.example/1.jpg", isVideo = false, hasMore = true, isSensitive = false),
            ProfileMediaItem("m2", 8, "https://v.example/2.jpg", isVideo = true, hasMore = false, isSensitive = false),
            ProfileMediaItem("m3", 7, "https://i.example/3.jpg", isVideo = false, hasMore = false, isSensitive = true),
            ProfileMediaItem("m4", 6, null, isVideo = true, hasMore = false, isSensitive = false),
            ProfileMediaItem("m5", 5, "https://i.example/5.jpg", isVideo = false, hasMore = false, isSensitive = false)
        )
        Column(Modifier.fillMaxSize()) {
            val tabs = profileTabs(isOwnProfile = false, hasMedia = true)
            ProfileTabBar(tabs = tabs, selectedIndex = tabs.indexOf(ProfileTab.MEDIA), countFor = ::countFor, onSelect = {})
            LazyColumn {
                items.chunked(MEDIA_GRID_COLUMNS).forEach { row ->
                    item {
                        ProfileMediaRow(items = row, authorPubkey = SnapshotFixtures.ALICE, userRepository = SnapshotFixtures.userRepository, onOpen = {})
                    }
                }
            }
        }
    }

    /** The Followers tab: known profiles, one still unnamed, and the next page loading. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun followers() = snapshot("Profile_followers_narrow") {
        val stranger = "9f".repeat(32)
        Column(Modifier.fillMaxSize()) {
            val tabs = profileTabs(isOwnProfile = false, hasMedia = true)
            ProfileTabBar(tabs = tabs, selectedIndex = tabs.indexOf(ProfileTab.FOLLOWERS), countFor = ::countFor, onSelect = {})
            LazyColumn {
                profileFollowersSection(
                    followers = listOf(SnapshotFixtures.BOB, SnapshotFixtures.CAROL, stranger),
                    profiles = ImmutableMapSnapshot(
                        mapOf(SnapshotFixtures.BOB to SnapshotFixtures.bob, SnapshotFixtures.CAROL to SnapshotFixtures.carol)
                    ),
                    isLoading = false,
                    userRepository = SnapshotFixtures.userRepository,
                    onOpen = {}
                )
            }
        }
    }
}
