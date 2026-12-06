package com.umbra.app.domain.nip01

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyTargetAuthorTest {

    private val root = "1".repeat(64)
    private val parent = "2".repeat(64)
    private val rootAuthor = "a".repeat(64)
    private val parentAuthor = "b".repeat(64)

    private fun note(tags: List<List<String>>) = Event(
        id = "f".repeat(64),
        pubkey = "c".repeat(64),
        createdAt = 1L,
        kind = Event.KIND_TEXT_NOTE,
        tags = tags,
        content = "reply",
        sig = "s"
    )

    @Test
    fun `given a parent e tag with an author hint when resolving then the hint wins over p tags`() {
        val event = note(
            listOf(
                listOf("e", root, "", "root", rootAuthor),
                listOf("e", parent, "", "reply", parentAuthor.uppercase()),
                listOf("p", rootAuthor)
            )
        )

        assertEquals(parentAuthor, event.replyTargetAuthor())
    }

    @Test
    fun `given no author hint and a single p tag when resolving then that p tag is the replied-to author`() {
        val event = note(listOf(listOf("e", parent, "", "reply"), listOf("p", parentAuthor), listOf("p", "not-a-pubkey")))

        assertEquals(parentAuthor, event.replyTargetAuthor())
    }

    @Test
    fun `given no author hint and several p tags when resolving then it does not guess`() {
        val event = note(
            listOf(
                listOf("e", root, "", "root"),
                listOf("e", parent, "", "reply"),
                listOf("p", rootAuthor),
                listOf("p", parentAuthor)
            )
        )

        assertNull(event.replyTargetAuthor())
    }

    @Test
    fun `given a top-level note when resolving then there is no reply target`() {
        assertNull(note(listOf(listOf("p", rootAuthor))).replyTargetAuthor())
        assertNull(note(listOf(listOf("e", root, "", "mention"), listOf("p", rootAuthor))).replyTargetAuthor())
    }
}
