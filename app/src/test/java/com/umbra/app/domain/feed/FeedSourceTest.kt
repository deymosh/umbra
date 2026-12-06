package com.umbra.app.domain.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedSourceTest {

    private val address = "30000:${"b".repeat(64)}:friends"

    @Test
    fun `given each source when encoded and decoded then it round-trips`() {
        listOf(FeedSource.Filters, FeedSource.FollowSet(address), FeedSource.Hashtag("bitcoin")).forEach { source ->
            assertEquals(source, FeedSource.decode(source.encode()))
        }
        assertNull(FeedSource.Filters.encode())
    }

    @Test
    fun `given unreadable stored values when decoded then the active filters are shown`() {
        listOf("", "set:", "tag:  ", "unknown:x").forEach { stored ->
            assertEquals(FeedSource.Filters, FeedSource.decode(stored))
        }
        assertEquals(FeedSource.Hashtag("bitcoin"), FeedSource.decode("tag: Bitcoin "))
    }

    @Test
    fun `given the filters source when building the home filter then it is the merged active filters`() {
        val filter = DefaultFeedFilters.FOLLOWING.copy(isActive = true)

        assertEquals(mergeActiveFeedFilters(listOf(filter)), homeFeedFilter(listOf(filter), FeedSource.Filters))
    }

    @Test
    fun `given a follow set source when building the home filter then only that set scopes it and hiding rules stay`() {
        val filter = DefaultFeedFilters.FOLLOWING.copy(isActive = true, mutedPubkeys = setOf("c".repeat(64)))

        val home = homeFeedFilter(listOf(filter), FeedSource.FollowSet(address))

        assertFalse(home.scopeToFollows)
        assertEquals(setOf(address), home.followSets)
        assertEquals(filter.mutedPubkeys, home.mutedPubkeys)
        assertEquals(filter.excludedHashtags, home.excludedHashtags)
    }

    @Test
    fun `given a hashtag source when building the home filter then it requires the tag from anyone`() {
        val filter = DefaultFeedFilters.FOLLOWING.copy(isActive = true, followSets = setOf(address))

        val home = homeFeedFilter(listOf(filter), FeedSource.Hashtag("photography"))

        assertFalse(home.isScoped)
        assertEquals(setOf("photography"), home.requiredHashtags)
        assertTrue(home.hideNsfw)
    }

    @Test
    fun `given the same active filters merged twice when compared then they are equal`() {
        val filters = listOf(DefaultFeedFilters.FOLLOWING.copy(isActive = true), DefaultFeedFilters.DEFAULT.copy(isActive = true))

        val first = mergeActiveFeedFilters(filters)
        Thread.sleep(2) // a merge stamped with the clock would differ by now
        assertEquals(first, mergeActiveFeedFilters(filters))
    }

    @Test
    fun `given the seeded defaults when listed then following is new in version 2 and both are user filters`() {
        assertEquals(DefaultFeedFilters.VERSION, DefaultFeedFilters.SEEDS.maxOf { it.second })
        assertTrue(DefaultFeedFilters.FOLLOWING.scopeToFollows)
        assertFalse(DefaultFeedFilters.DEFAULT.isScoped)
        assertEquals(DefaultFeedFilters.DEFAULT, DefaultFeedFilters.initiallyActive(anonymous = true))
        assertEquals(DefaultFeedFilters.FOLLOWING, DefaultFeedFilters.initiallyActive(anonymous = false))
    }
}
