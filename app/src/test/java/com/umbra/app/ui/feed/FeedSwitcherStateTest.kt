package com.umbra.app.ui.feed

import com.umbra.app.domain.feed.DefaultFeedFilters
import com.umbra.app.domain.feed.FeedSource
import com.umbra.app.domain.nip01.AddressCoordinate
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.ListSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedSwitcherStateTest {

    private val owner = "b".repeat(64)
    private val following = DefaultFeedFilters.FOLLOWING.copy(isActive = true)
    private val global = DefaultFeedFilters.DEFAULT
    private val friends = ListSet(
        coordinate = AddressCoordinate(Event.KIND_FOLLOW_SET, owner, "friends"),
        title = "Friends",
        description = null,
        event = Event(id = "e".repeat(64), pubkey = owner, createdAt = 1, kind = Event.KIND_FOLLOW_SET, tags = emptyList(), content = "", sig = "s")
    )

    @Test
    fun `given one active filter when built then it names the feed and is the one selected`() {
        val state = feedSwitcherState(listOf(following, global), FeedSource.Filters, listOf(friends), setOf("Bitcoin"), canHaveFollows = true)

        assertEquals(FeedTitle.Named("Following"), state.title)
        assertEquals(listOf(true, false), state.filters.map { it.selected })
        assertEquals(listOf("bitcoin"), state.hashtags.map { it.id })
        assertTrue(state.canSwitch)
    }

    @Test
    fun `given a follow set source when built then the set is selected and names the feed`() {
        val address = friends.coordinate.toString()

        val state = feedSwitcherState(listOf(following, global), FeedSource.FollowSet(address), listOf(friends), emptySet(), canHaveFollows = true)

        assertEquals(FeedTitle.Named("Friends"), state.title)
        assertTrue(state.followSets.single().selected)
        assertFalse(state.filters.any { it.selected })
    }

    @Test
    fun `given a follow set that no longer exists when built then the title says so`() {
        val state = feedSwitcherState(listOf(following), FeedSource.FollowSet("30000:$owner:gone"), emptyList(), emptySet(), canHaveFollows = true)

        assertEquals(FeedTitle.MissingList, state.title)
    }

    @Test
    fun `given several active filters when built then the title counts them and none is ticked`() {
        val state = feedSwitcherState(listOf(following, global.copy(isActive = true)), FeedSource.Filters, emptyList(), emptySet(), canHaveFollows = true)

        assertEquals(FeedTitle.Filters(2), state.title)
        assertFalse(state.filters.any { it.selected })
    }

    @Test
    fun `given a read-only session when built then follow-based choices are not offered`() {
        val state = feedSwitcherState(
            listOf(following.copy(isActive = false), global.copy(isActive = true)),
            FeedSource.Filters,
            listOf(friends),
            setOf("bitcoin"),
            canHaveFollows = false
        )

        assertEquals(listOf("feed_default"), state.filters.map { it.id })
        assertTrue(state.followSets.isEmpty() && state.hashtags.isEmpty())
        assertFalse(state.canSwitch)
    }

    @Test
    fun `given favourite relays when built then each is an unselected relay choice labelled by host`() {
        val state = feedSwitcherState(
            listOf(following),
            FeedSource.Filters,
            emptyList(),
            emptySet(),
            canHaveFollows = true,
            favoriteRelays = listOf("wss://nos.lol", "wss://x.com:4848")
        )

        assertEquals(
            listOf(
                FeedChoice("wss://nos.lol", "nos.lol", selected = false),
                FeedChoice("wss://x.com:4848", "x.com", selected = false)
            ),
            state.relays
        )
        // One filter plus one favourite relay is still something to switch to.
        assertTrue(state.canSwitch)
    }

    @Test
    fun `given a single filter and no favourite relays when built then there is nothing to switch to`() {
        val state = feedSwitcherState(listOf(following), FeedSource.Filters, emptyList(), emptySet(), canHaveFollows = true)

        assertTrue(state.relays.isEmpty())
        assertFalse(state.canSwitch)
    }
}
