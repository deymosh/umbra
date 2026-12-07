package com.umbra.app.domain.feed

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.MuteItem
import com.umbra.app.domain.nip51.MuteList
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HashtagPageVisibilityTest {

    private val author = "a".repeat(64)

    private fun note(vararg hashtags: String, content: String = "hello") = Event(
        id = "1".repeat(64),
        pubkey = author,
        createdAt = 1L,
        kind = Event.KIND_TEXT_NOTE,
        tags = hashtags.map { listOf("t", it) },
        content = content,
        sig = "c".repeat(128)
    )

    private val filter = FeedFilter(
        id = "f",
        name = "f",
        hideNsfw = true,
        excludedHashtags = setOf("xitchat", "bit"),
        excludedContentPrefixes = setOf("BOT:")
    )

    @Test
    fun `given the home feed excludes the visited tag when visiting it then its notes show`() {
        assertTrue(explicitPageShows(note("xitchat"), "xitchat", filter, null))
        // Exclusions match by prefix, so excluding "bit" also excluded #bitcoin until visited.
        assertTrue(explicitPageShows(note("bitcoin"), "bitcoin", filter, null))
    }

    @Test
    fun `given another exclusion matches when visiting a tag then the note stays hidden`() {
        assertFalse(explicitPageShows(note("nostr", "xitchat"), "nostr", filter, null))
        assertFalse(explicitPageShows(note("nostr", content = "bot: hi"), "nostr", filter, null))
    }

    @Test
    fun `given an nsfw note when the feed hides nsfw then it still shows, for the card to veil`() {
        assertTrue(explicitPageShows(note("art", "nsfw"), "art", filter, null))
        assertTrue(explicitPageShows(note("nsfw"), null, filter, null))
    }

    @Test
    fun `given a muted author or hashtag when visiting a tag then the note is hidden`() {
        assertFalse(explicitPageShows(note("nostr"), "nostr", filter.copy(mutedPubkeys = setOf(author.uppercase())), null))
        val mutes = MuteList(
            ownerPubkey = "b".repeat(64),
            mutedPubkeys = emptySet(),
            updatedAt = 1L,
            items = listOf(MuteItem(MuteItem.Kind.HASHTAG, "nostr", isPrivate = false))
        )
        assertFalse(explicitPageShows(note("nostr"), "nostr", filter, mutes))
    }

    @Test
    fun `given a relay page with no visited tag when an excluded hashtag is present then the note is still hidden`() {
        assertFalse(explicitPageShows(note("xitchat"), null, filter, null))
        // Exclusions match by prefix, so "bit" still hides #bitcoin when no tag was visited.
        assertFalse(explicitPageShows(note("bitcoin"), null, filter, null))
    }

    @Test
    fun `given a relay page with no visited tag when the author or hashtag is muted then the note is hidden`() {
        assertFalse(explicitPageShows(note("nostr"), null, filter.copy(mutedPubkeys = setOf(author)), null))
        val mutes = MuteList(
            ownerPubkey = "b".repeat(64),
            mutedPubkeys = emptySet(),
            updatedAt = 1L,
            items = listOf(MuteItem(MuteItem.Kind.HASHTAG, "nostr", isPrivate = false))
        )
        assertFalse(explicitPageShows(note("nostr"), null, filter, mutes))
    }
}
