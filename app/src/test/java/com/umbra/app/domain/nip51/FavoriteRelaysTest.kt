package com.umbra.app.domain.nip51

import com.umbra.app.domain.nip01.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteRelaysTest {

    private val author = "a".repeat(64)

    private fun favorites(vararg tags: List<String>): Event = Event(
        id = "b".repeat(64),
        pubkey = author,
        createdAt = 10,
        kind = Event.KIND_FAVORITE_RELAYS,
        tags = tags.toList(),
        content = "",
        sig = "s".repeat(128)
    )

    @Test
    fun `given no list when reading favourites then none are returned`() {
        assertTrue(favoriteRelaysOf(null).isEmpty())
    }

    @Test
    fun `given an event of another kind when reading favourites then none are returned`() {
        val wrongKind = Event(
            id = "c".repeat(64),
            pubkey = author,
            createdAt = 1,
            kind = Event.KIND_FOLLOW_SET,
            tags = listOf(listOf("relay", "wss://nos.lol")),
            content = "",
            sig = "s".repeat(128)
        )

        assertTrue(favoriteRelaysOf(wrongKind).isEmpty())
    }

    @Test
    fun `given relay tags when reading favourites then urls are normalized, deduplicated, filtered and kept in order`() {
        val list = favorites(
            listOf("relay", "wss://Relay.Example.com/"),
            listOf("relay", "wss://two.relay"),
            listOf("relay", "wss://relay.example.com"), // duplicate after normalization
            listOf("relay", "ws://192.168.1.5"),
            listOf("relay", "ws://localhost"),
            listOf("relay", "https://x.com"),
            listOf("a", "30002:$author:relays"), // relay sets are not read
            listOf("relay") // too short to carry a url
        )

        assertEquals(listOf("wss://relay.example.com", "wss://two.relay"), favoriteRelaysOf(list))
    }

    @Test
    fun `given a relay when favouriting it then the edit adds the normalized url`() {
        val edit = favoriteRelayEdit(favorites(), "WSS://Relay.Example.com/", favorite = true)

        assertEquals("relay", edit.tagName)
        assertEquals(setOf("wss://relay.example.com"), edit.add)
        assertTrue(edit.remove.isEmpty())
    }

    @Test
    fun `given a relay on the list in several spellings when unfavouriting then the edit removes every spelling`() {
        val list = favorites(
            listOf("relay", "wss://Relay.Example.com/"),
            listOf("relay", "wss://relay.example.com"),
            listOf("relay", "wss://other.relay")
        )

        val edit = favoriteRelayEdit(list, "wss://relay.example.com", favorite = false)

        assertEquals("relay", edit.tagName)
        assertEquals(setOf("wss://Relay.Example.com/", "wss://relay.example.com"), edit.remove)
        assertTrue(edit.add.isEmpty())
    }

    @Test
    fun `given a relay on the list in several spellings when unfavouriting and applying then both spellings are dropped`() {
        val list = favorites(
            listOf("relay", "wss://Relay.Example.com/"),
            listOf("relay", "wss://relay.example.com"),
            listOf("relay", "wss://other.relay")
        )

        val tags = applyListEdit(list, favoriteRelayEdit(list, "wss://relay.example.com", favorite = false))

        assertEquals(listOf(listOf("relay", "wss://other.relay")), tags)
    }

    @Test
    fun `given a relay not yet on the list when favouriting and applying then exactly one normalized tag is added`() {
        val list = favorites(listOf("relay", "wss://other.relay"))

        val tags = applyListEdit(list, favoriteRelayEdit(list, "WSS://Relay.Example.com/", favorite = true))

        assertEquals(
            listOf(listOf("relay", "wss://other.relay"), listOf("relay", "wss://relay.example.com")),
            tags
        )
    }
}
