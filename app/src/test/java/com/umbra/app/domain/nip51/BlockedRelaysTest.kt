package com.umbra.app.domain.nip51

import com.umbra.app.domain.nip01.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedRelaysTest {

    private val author = "a".repeat(64)

    private fun blockedList(vararg tags: List<String>, kind: Int = Event.KIND_BLOCKED_RELAYS): Event = Event(
        id = "b".repeat(64),
        pubkey = author,
        createdAt = 10,
        kind = kind,
        tags = tags.toList(),
        content = "",
        sig = "s".repeat(128)
    )

    @Test
    fun `given no list or another kind when reading public blocks then none are returned`() {
        assertTrue(publicBlockedRelaysOf(null).isEmpty())
        assertTrue(publicBlockedRelaysOf(blockedList(listOf("relay", "wss://bad.relay"), kind = Event.KIND_FAVORITE_RELAYS)).isEmpty())
    }

    @Test
    fun `given relay tags when reading blocks then urls are normalized and deduplicated, undialable ones kept`() {
        val list = blockedList(
            listOf("relay", "wss://Bad.Relay/"),
            listOf("relay", "wss://bad.relay"),
            listOf("relay", "ws://192.168.1.5"),
            listOf("relay", "wss://abcdefghijklmnop.onion"),
            listOf("relay", " "),
            listOf("relay"),
            listOf("r", "wss://not.a.block")
        )

        assertEquals(
            setOf("wss://bad.relay", "ws://192.168.1.5", "ws://abcdefghijklmnop.onion"),
            publicBlockedRelaysOf(list)
        )
    }

    @Test
    fun `given decrypted private items when reading blocks then their relay tags count`() {
        val privateTags = listOf(listOf("relay", "wss://Secret.Relay"), listOf("p", "c".repeat(64)))

        assertEquals(setOf("wss://secret.relay"), blockedRelaysIn(privateTags))
    }

    @Test
    fun `given a relay when blocking it then the edit adds the normalized url`() {
        val edit = blockedRelayEdit(null, null, "WSS://Bad.Relay/", blocked = true)

        assertEquals(BLOCKED_RELAY_TAG, edit.tagName)
        assertEquals(setOf("wss://bad.relay"), edit.add)
        assertTrue(edit.remove.isEmpty())
    }

    @Test
    fun `given a relay blocked in several spellings, public and private, when unblocking then every spelling is removed`() {
        val list = blockedList(listOf("relay", "wss://Bad.Relay/"), listOf("relay", "wss://other.relay"))
        val privateTags = listOf(listOf("relay", "WSS://BAD.RELAY"), listOf("relay", "wss://secret.relay"))

        val edit = blockedRelayEdit(list, privateTags, "wss://bad.relay", blocked = false)

        assertEquals(setOf("wss://Bad.Relay/", "WSS://BAD.RELAY", "wss://bad.relay"), edit.remove)
        assertTrue(edit.add.isEmpty())
        assertEquals(listOf(listOf("relay", "wss://other.relay")), applyListEdit(list, edit))
        assertEquals(listOf(listOf("relay", "wss://secret.relay")), applyListEdit(privateTags, edit))
    }
}
