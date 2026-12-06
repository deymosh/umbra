package com.umbra.app.domain.nip56

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.util.JsonUtils
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {

    private val author = "B".repeat(64)
    private val note = "C".repeat(64)

    @Test
    fun `given a note report when building tags then the e tag carries the type and the author is a bare p`() {
        val tags = reportTags(ReportTarget.Note(note, author), ReportType.SPAM)

        assertEquals(listOf(listOf("e", note.lowercase(), "spam"), listOf("p", author.lowercase())), tags)
    }

    @Test
    fun `given a profile report when building tags then the p tag carries the type`() {
        val tags = reportTags(ReportTarget.Profile(author), ReportType.IMPERSONATION)

        assertEquals(listOf(listOf("p", author.lowercase(), "impersonation")), tags)
    }

    @Test
    fun `given impersonation when reporting a note then it isn't offered and can't be built`() {
        val target = ReportTarget.Note(note, author)

        assertFalse(ReportType.IMPERSONATION in target.types)
        assertTrue(ReportType.IMPERSONATION in ReportTarget.Profile(author).types)
        assertThrows(IllegalArgumentException::class.java) { reportTags(target, ReportType.IMPERSONATION) }
    }

    @Test
    fun `given a comment when building the report event then it is kind 1984 with the trimmed comment as content`() {
        val json = JsonUtils.NostrJson.parseToJsonElement(
            NostrEventBuilder.report(ReportTarget.Note(note, author), ReportType.ILLEGAL, "  scam link  ")
        ).jsonObject

        assertEquals(Event.KIND_REPORT, json.getValue("kind").jsonPrimitive.int)
        assertEquals("scam link", json.getValue("content").jsonPrimitive.content)
        assertEquals("illegal", json.getValue("tags").jsonArray[0].jsonArray[2].jsonPrimitive.content)
    }
}
