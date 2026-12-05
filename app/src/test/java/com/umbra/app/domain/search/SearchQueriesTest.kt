package com.umbra.app.domain.search

import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.nip21.NostrUriEntity
import com.umbra.app.domain.profile.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchQueriesTest {

    private val pubkey = "a".repeat(64)
    private val eventId = "b".repeat(64)

    @Test
    fun `given a pasted npub or nostr note uri when parsed then it is a direct target`() {
        assertEquals(NostrUriEntity.Profile(pubkey), directSearchTarget("  ${Bech32Encoder.encodeNpub(pubkey)} "))
        assertEquals(NostrUriEntity.Note(eventId), directSearchTarget("nostr:${Bech32Encoder.encodeNote(eventId)}"))
    }

    @Test
    fun `given plain text or a hex id when parsed then it is searched, not opened`() {
        assertNull(directSearchTarget("alice"))
        assertNull(directSearchTarget(pubkey))
        assertNull(directSearchTarget("npub1notvalid"))
    }

    @Test
    fun `given a query when read as a hashtag then the hash is dropped and case folded`() {
        assertEquals("nostr", hashtagForQuery("#Nostr"))
        assertEquals("tor_relays", hashtagForQuery(" tor_relays "))
        assertNull(hashtagForQuery("two words"))
        assertNull(hashtagForQuery("#"))
    }

    @Test
    fun `given followed and note tags when suggesting hashtags then the query comes first, then followed, then most used`() {
        val suggestions = hashtagSuggestions(
            query = "#nos",
            followed = setOf("Nostrdev", "bitcoin"),
            noteTags = listOf("nostr", "photography", "nostr", "nosql", "nostrdev")
        )

        assertEquals(
            listOf(
                HashtagSuggestion("nos", followed = false),
                HashtagSuggestion("nostrdev", followed = true),
                HashtagSuggestion("nostr", followed = false),
                HashtagSuggestion("nosql", followed = false)
            ),
            suggestions
        )
    }

    @Test
    fun `given a blank query when suggesting hashtags then there are none`() {
        assertEquals(emptyList<HashtagSuggestion>(), hashtagSuggestions(" ", setOf("nostr"), listOf("nostr")))
    }

    @Test
    fun `given profile matches when ranked then exact names lead and prefixes beat substrings`() {
        val substring = UserProfile(pubkey = "1".repeat(64), name = "the_alice_fan")
        val nip05 = UserProfile(pubkey = "2".repeat(64), name = "zed", nip05 = "alice@example.com")
        val prefix = UserProfile(pubkey = "3".repeat(64), displayName = "Alice Moreau")
        val exact = UserProfile(pubkey = "4".repeat(64), name = "Alice")

        val ranked = rankProfileMatches("alice", listOf(substring, nip05, prefix, exact))

        assertEquals(listOf(exact, prefix, nip05, substring), ranked)
    }

    @Test
    fun `given recent searches when adding then newest first, case-insensitive duplicates dropped, capped`() {
        val full = (1..RecentSearches.MAX).map { "q$it" }

        assertEquals(listOf("Nostr", "tor"), RecentSearches.add(listOf("tor", "nostr"), " Nostr "))
        assertEquals(RecentSearches.MAX, RecentSearches.add(full, "new").size)
        assertEquals("new", RecentSearches.add(full, "new").first())
        assertEquals(listOf("tor"), RecentSearches.add(listOf("tor"), "  "))
        assertEquals(listOf("tor"), RecentSearches.remove(listOf("tor", "nostr"), "nostr"))
    }
}
