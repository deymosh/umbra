package com.umbra.app.ui.feed

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.SnapshotHost
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal object FeedSwitcherFixtures {
    private val filters = listOf(
        FeedChoice("feed_following", "Following", selected = true, scoped = true),
        FeedChoice("feed_default", "Global", selected = false)
    )

    val following = FeedSwitcherState(
        title = FeedTitle.Named("Following"),
        filters = filters,
        followSets = listOf(
            FeedChoice("30000:${"b".repeat(64)}:devs", "Nostr developers", selected = false),
            FeedChoice("30000:${"b".repeat(64)}:friends", "Friends and family from the old forum days", selected = false)
        ),
        hashtags = listOf(FeedChoice("bitcoin", "bitcoin", selected = false), FeedChoice("photography", "photography", selected = false)),
        relays = listOf(
            FeedChoice("wss://nos.lol", "nos.lol", selected = false),
            FeedChoice("wss://relay.averyveryverylongrelaydomainname.example", "relay.averyveryverylongrelaydomainname.example", selected = false)
        )
    )

    val hashtag = following.copy(
        title = FeedTitle.Hashtag("photography"),
        filters = filters.map { it.copy(selected = false) },
        hashtags = following.hashtags.map { it.copy(selected = it.id == "photography") }
    )

    val longList = following.copy(title = FeedTitle.Named("Friends and family from the old forum days"))

    /** One filter, nothing to switch to: the title shows without the chevron. */
    val readOnly = FeedSwitcherState(
        title = FeedTitle.Named("Global"),
        filters = listOf(FeedChoice("feed_default", "Global", selected = true))
    )
}

/** Home's feed-source title and switcher, at the narrowest common phone width. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = NARROW_PHONE)
class FeedSourceSnapshotTest {
    @Test
    fun topBarTitles() {
        snapshot("FeedSource_topBarTitles") {
            SnapshotHost {
                Column(Modifier.fillMaxWidth()) {
                    listOf(
                        FeedSwitcherFixtures.following,
                        FeedSwitcherFixtures.hashtag,
                        FeedSwitcherFixtures.longList,
                        FeedSwitcherFixtures.following.copy(title = FeedTitle.Filters(2)),
                        FeedSwitcherFixtures.readOnly
                    ).forEach { state ->
                        FeedTopBar(SnapshotFixtures.bob, SnapshotFixtures.BOB, 14, true, true, false, state, {}, {})
                    }
                }
            }
        }
    }

    @Test
    fun switcherSheet() {
        snapshot("FeedSource_switcherSheet") {
            SnapshotHost {
                FeedSourceSheetContent(
                    state = FeedSwitcherFixtures.hashtag,
                    onSelectFilter = {},
                    onSelectFollowSet = {},
                    onSelectHashtag = {},
                    onEditFeeds = {},
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
                )
            }
        }
    }
}
