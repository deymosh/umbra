package com.umbra.app.ui.profile

import com.umbra.app.domain.nip01.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileMediaItemsTest {

    private val author = "a".repeat(64)
    private val someoneElse = "b".repeat(64)

    private fun event(
        id: String,
        kind: Int,
        createdAt: Long,
        content: String = "",
        tags: List<List<String>> = emptyList(),
        pubkey: String = author
    ) = Event(id = id, pubkey = pubkey, createdAt = createdAt, kind = kind, tags = tags, content = content, sig = "c".repeat(128))

    @Test
    fun `given pictures videos and notes with media when listed then one cell each newest first`() {
        val picture = event(
            "picture", Event.KIND_PICTURE, 500,
            tags = listOf(listOf("imeta", "url https://i.example/1.jpg"), listOf("imeta", "url https://i.example/2.jpg"))
        )
        val video = event(
            "video", Event.KIND_SHORT_FORM_PORTRAIT_VIDEO_EVENT, 400,
            tags = listOf(listOf("imeta", "url https://v.example/a.mp4", "m video/mp4", "image https://v.example/a.jpg"))
        )
        val noteImage = event("note-image", Event.KIND_TEXT_NOTE, 300, content = "Look https://i.example/cat.png")
        val noteVideo = event("note-video", Event.KIND_TEXT_NOTE, 200, content = "Clip https://v.example/b.mp4")
        val plainNote = event("plain", Event.KIND_TEXT_NOTE, 100, content = "No media here")

        val items = profileMediaItems(author, listOf(video, picture), listOf(noteVideo, plainNote, noteImage))

        assertEquals(listOf("picture", "video", "note-image", "note-video"), items.map { it.eventId })
        assertEquals(
            listOf("https://i.example/1.jpg", "https://v.example/a.jpg", "https://i.example/cat.png", null),
            items.map { it.thumbnailUrl }
        )
        assertEquals(listOf(false, true, false, true), items.map { it.isVideo })
        assertEquals(listOf(true, false, false, false), items.map { it.hasMore })
    }

    @Test
    fun `given a repost of someone else's media when listed then it stays out of the grid`() {
        val reposted = event("theirs", Event.KIND_TEXT_NOTE, 100, content = "https://i.example/x.jpg", pubkey = someoneElse)

        assertEquals(emptyList<ProfileMediaItem>(), profileMediaItems(author, emptyList(), listOf(reposted)))
    }

    @Test
    fun `given a typed imeta link and a content warning when listed then it counts and is veiled`() {
        val note = event(
            "cw", Event.KIND_TEXT_NOTE, 100,
            content = "https://blossom.example/abc123",
            tags = listOf(listOf("imeta", "url https://blossom.example/abc123", "m image/webp"), listOf("content-warning", "spoiler"))
        )

        val item = profileMediaItems(author, emptyList(), listOf(note)).single()

        assertEquals("https://blossom.example/abc123", item.thumbnailUrl)
        assertEquals(true, item.isSensitive)
    }
}
