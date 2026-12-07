package com.umbra.app.domain.nip51

import com.umbra.app.domain.nip01.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class PinListTest {

    private fun pinList(tags: List<List<String>>, kind: Int = Event.KIND_PINNED_EVENTS) = Event(
        id = "1".repeat(64),
        pubkey = "a".repeat(64),
        createdAt = 1,
        kind = kind,
        tags = tags,
        content = "",
        sig = "b".repeat(128)
    )

    @Test
    fun `given a pin list when read then valid distinct e tags in tag order`() {
        val first = "c".repeat(64)
        val second = "d".repeat(64)
        val event = pinList(
            listOf(
                listOf("e", first.uppercase()),
                listOf("e", "not-an-id"),
                listOf("p", "e".repeat(64)),
                listOf("e", second),
                listOf("e", first)
            )
        )

        assertEquals(listOf(first, second), pinnedEventIdsOf(event))
    }

    @Test
    fun `given another kind when read then no pins`() {
        assertEquals(emptyList<String>(), pinnedEventIdsOf(pinList(listOf(listOf("e", "c".repeat(64))), kind = Event.KIND_MUTED_USERS)))
    }

    @Test
    fun `given more pins than shown when picked then the last pinned come first`() {
        assertEquals(listOf("e", "d", "c"), newestPins(listOf("a", "b", "c", "d", "e")))
        assertEquals(listOf("b", "a"), newestPins(linkedSetOf("a", "b")))
    }
}
