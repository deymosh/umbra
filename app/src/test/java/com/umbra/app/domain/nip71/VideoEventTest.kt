package com.umbra.app.domain.nip71

import com.umbra.app.domain.nip01.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VideoEventTest {

    private fun event(kind: Int, tags: List<List<String>>) = Event(
        id = "1".repeat(64),
        pubkey = "a".repeat(64),
        createdAt = 1,
        kind = kind,
        tags = tags,
        content = "A walk by the sea",
        sig = "b".repeat(128)
    )

    @Test
    fun `given a video post when parsed then variants in order without audio and the first preview`() {
        val video = extractVideoEvent(
            event(
                Event.KIND_VIDEO_EVENT,
                listOf(
                    listOf("title", "Sea"),
                    listOf("imeta", "url https://v.example/1080.mp4", "m video/mp4", "dim 1920x1080"),
                    listOf("imeta", "url https://v.example/en.m4a", "m audio/mp4"),
                    listOf("imeta", "url https://v.example/720.mp4", "m video/mp4", "image https://v.example/720.jpg"),
                    listOf("content-warning", "")
                )
            )
        )

        assertNotNull(video)
        video!!
        assertEquals("Sea", video.title)
        assertEquals(listOf("https://v.example/1080.mp4", "https://v.example/720.mp4"), video.variants.map { it.url })
        assertEquals("https://v.example/720.jpg", video.previewImage)
        assertEquals("A walk by the sea", video.description)
        assertNotNull(video.contentWarning)
    }

    @Test
    fun `given a short video when parsed then it is a video post too`() {
        assertNotNull(extractVideoEvent(event(Event.KIND_SHORT_FORM_PORTRAIT_VIDEO_EVENT, emptyList())))
    }

    @Test
    fun `given a note when parsed then it is not a video post`() {
        assertNull(extractVideoEvent(event(Event.KIND_TEXT_NOTE, emptyList())))
    }
}
