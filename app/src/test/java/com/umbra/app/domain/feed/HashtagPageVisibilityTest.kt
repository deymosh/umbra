package com.umbra.app.domain.feed

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.MuteItem
import com.umbra.app.domain.nip51.MuteList
import org.junit.Assert.assertEquals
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
        assertEquals(HashtagNoteVisibility.SHOWN, hashtagNoteVisibility(note("xitchat"), "xitchat", filter, null))
        // Exclusions match by prefix, so excluding "bit" also excluded #bitcoin until visited.
        assertEquals(HashtagNoteVisibility.SHOWN, hashtagNoteVisibility(note("bitcoin"), "bitcoin", filter, null))
    }

    @Test
    fun `given another exclusion matches when visiting a tag then the note stays hidden`() {
        assertEquals(HashtagNoteVisibility.HIDDEN, hashtagNoteVisibility(note("nostr", "xitchat"), "nostr", filter, null))
        assertEquals(HashtagNoteVisibility.HIDDEN, hashtagNoteVisibility(note("nostr", content = "bot: hi"), "nostr", filter, null))
    }

    @Test
    fun `given an nsfw note when the feed hides nsfw then it is veiled, otherwise shown`() {
        assertEquals(HashtagNoteVisibility.VEILED, hashtagNoteVisibility(note("art", "nsfw"), "art", filter, null))
        assertEquals(HashtagNoteVisibility.VEILED, hashtagNoteVisibility(note("nsfw"), "nsfw", filter, null))
        assertEquals(
            HashtagNoteVisibility.SHOWN,
            hashtagNoteVisibility(note("art", "nsfw"), "art", filter.copy(hideNsfw = false), null)
        )
    }

    @Test
    fun `given a muted author or hashtag when visiting a tag then the note is hidden`() {
        assertEquals(
            HashtagNoteVisibility.HIDDEN,
            hashtagNoteVisibility(note("nostr"), "nostr", filter.copy(mutedPubkeys = setOf(author.uppercase())), null)
        )
        val mutes = MuteList(
            ownerPubkey = "b".repeat(64),
            mutedPubkeys = emptySet(),
            updatedAt = 1L,
            items = listOf(MuteItem(MuteItem.Kind.HASHTAG, "nostr", isPrivate = false))
        )
        assertEquals(HashtagNoteVisibility.HIDDEN, hashtagNoteVisibility(note("nostr"), "nostr", filter, mutes))
    }

    @Test
    fun `given a relay page with no visited tag when an excluded hashtag is present then the note is still hidden`() {
        assertEquals(HashtagNoteVisibility.HIDDEN, hashtagNoteVisibility(note("xitchat"), null, filter, null))
        // Exclusions match by prefix, so "bit" still hides #bitcoin when no tag was visited.
        assertEquals(HashtagNoteVisibility.HIDDEN, hashtagNoteVisibility(note("bitcoin"), null, filter, null))
    }

    @Test
    fun `given a relay page with no visited tag when the feed hides nsfw then an nsfw note is veiled`() {
        assertEquals(HashtagNoteVisibility.VEILED, hashtagNoteVisibility(note("art", "nsfw"), null, filter, null))
    }

    @Test
    fun `given a relay page with no visited tag when the author or hashtag is muted then the note is hidden`() {
        assertEquals(
            HashtagNoteVisibility.HIDDEN,
            hashtagNoteVisibility(note("nostr"), null, filter.copy(mutedPubkeys = setOf(author)), null)
        )
        val mutes = MuteList(
            ownerPubkey = "b".repeat(64),
            mutedPubkeys = emptySet(),
            updatedAt = 1L,
            items = listOf(MuteItem(MuteItem.Kind.HASHTAG, "nostr", isPrivate = false))
        )
        assertEquals(HashtagNoteVisibility.HIDDEN, hashtagNoteVisibility(note("nostr"), null, filter, mutes))
    }
}
