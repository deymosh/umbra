package com.umbra.app.domain.feed

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip36.ContentWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SensitiveContentTest {

    private fun note(vararg tags: List<String>) = Event(
        id = "1".repeat(64),
        pubkey = "a".repeat(64),
        createdAt = 1L,
        kind = Event.KIND_TEXT_NOTE,
        tags = tags.toList(),
        content = "hello",
        sig = "c".repeat(128)
    )

    @Test
    fun `given an nsfw hashtag when nsfw is veiled then the note shows behind the nsfw warning`() {
        assertEquals(NSFW_CONTENT_WARNING, sensitiveContentWarning(note(listOf("t", "NSFW")), veilNsfw = true))
    }

    @Test
    fun `given an nsfw hashtag when the user shows nsfw then the note is not veiled`() {
        assertNull(sensitiveContentWarning(note(listOf("t", "nsfw")), veilNsfw = false))
    }

    @Test
    fun `given a NIP-36 warning when nsfw is shown then the author's own warning still veils it`() {
        val warned = note(listOf("content-warning", "spoilers"), listOf("t", "nsfw"))
        assertEquals(ContentWarning("spoilers"), sensitiveContentWarning(warned, veilNsfw = false))
        assertEquals(ContentWarning("spoilers"), sensitiveContentWarning(warned, veilNsfw = true))
    }

    @Test
    fun `given no warning and no nsfw hashtag then the note is not veiled`() {
        assertNull(sensitiveContentWarning(note(listOf("t", "art")), veilNsfw = true))
    }
}
