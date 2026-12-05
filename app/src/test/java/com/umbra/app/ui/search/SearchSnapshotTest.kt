package com.umbra.app.ui.search

import android.app.Application
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.nip21.NostrUriEntity
import com.umbra.app.domain.search.HashtagSuggestion
import com.umbra.app.ui.common.toImmutableSnapshot
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.SnapshotFixtures
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Search tab's states at the narrowest common phone width (360dp). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = NARROW_PHONE)
class SearchSnapshotTest {

    private fun render(name: String, state: SearchState) = snapshot(name) {
        SearchContent(
            state = state,
            userRepository = SnapshotFixtures.userRepository,
            torDataSourceFactory = SnapshotFixtures.tors,
            onQueryChange = {},
            currentUserPubkey = SnapshotFixtures.BOB,
            animateAvatars = false
        )
    }

    @Test
    fun empty() = render("Search_empty", SearchState())

    @Test
    fun recent() = render(
        "Search_recent",
        SearchState(recent = listOf("totality", "#eclipse", "alice@umbra.social", "relays over onion services and how to run one"))
    )

    @Test
    fun people() = render(
        "Search_people",
        SearchState(
            query = "ali",
            section = SearchSection.People,
            people = listOf(SnapshotFixtures.alice, SnapshotFixtures.carol, SnapshotFixtures.bob)
        )
    )

    @Test
    fun notes() = render(
        "Search_notes",
        SearchState(
            query = "totality",
            section = SearchSection.Notes,
            notes = listOf(SnapshotFixtures.textNote),
            noteAuthors = mapOf(SnapshotFixtures.ALICE to SnapshotFixtures.alice).toImmutableSnapshot()
        )
    )

    @Test
    fun hashtags() = render(
        "Search_hashtags",
        SearchState(
            query = "#ecl",
            section = SearchSection.Hashtags,
            hashtags = listOf(
                HashtagSuggestion("ecl", followed = false),
                HashtagSuggestion("eclipse", followed = true),
                HashtagSuggestion("eclipsechasing", followed = false)
            )
        )
    )

    @Test
    fun noResults() = render(
        "Search_noResults",
        SearchState(query = "zzyzx", section = SearchSection.Notes)
    )

    @Test
    fun directProfile() {
        val npub = Bech32Encoder.encodeNpub(SnapshotFixtures.ALICE)
        render("Search_directProfile", SearchState(query = npub, directTarget = NostrUriEntity.Profile(SnapshotFixtures.ALICE)))
    }
}
