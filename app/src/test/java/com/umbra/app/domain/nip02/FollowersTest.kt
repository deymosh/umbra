package com.umbra.app.domain.nip02

import com.umbra.app.domain.nip01.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class FollowersTest {

    private val target = "a".repeat(64)
    private val alice = "b".repeat(64)
    private val bob = "c".repeat(64)
    private val carol = "d".repeat(64)

    private fun contactList(author: String, createdAt: Long, follows: List<String>, id: String = "$author-$createdAt") = Event(
        id = id,
        pubkey = author,
        createdAt = createdAt,
        kind = Event.KIND_CONTACT_LIST,
        tags = follows.map { listOf("p", it) },
        content = "",
        sig = "e".repeat(128)
    )

    @Test
    fun `given lists tagging the target when listed then each author once newest list first`() {
        val lists = listOf(
            contactList(alice, 100, listOf(target)),
            contactList(bob, 300, listOf(carol, target)),
            contactList(alice, 200, listOf(target, carol))
        )

        assertEquals(listOf(bob, alice), followersOf(target, lists))
    }

    @Test
    fun `given an author whose newest list dropped the target when listed then they are not a follower`() {
        val lists = listOf(
            contactList(alice, 100, listOf(target)),
            contactList(alice, 200, listOf(carol)),
            contactList(bob, 50, listOf(target.uppercase()))
        )

        assertEquals(listOf(bob), followersOf(target, lists))
    }

    @Test
    fun `given the target's own list and other kinds when listed then neither counts`() {
        val lists = listOf(
            contactList(target, 100, listOf(target)),
            contactList(alice, 100, listOf(target)).copy(kind = Event.KIND_TEXT_NOTE)
        )

        assertEquals(emptyList<String>(), followersOf(target, lists))
    }

    @Test
    fun `given a page anchor when the filter is built then it asks for kind 3 tagging the target before it`() {
        val filter = followersFilter(target.uppercase(), until = 99)

        assertEquals(setOf(Event.KIND_CONTACT_LIST), filter.kinds)
        assertEquals(mapOf("p" to setOf(target)), filter.tagFilters)
        assertEquals(99L, filter.until)
        assertEquals(FOLLOWERS_PAGE_SIZE, filter.limit)
    }
}
