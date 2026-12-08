package com.umbra.app.domain.nip37

import com.umbra.app.domain.nip01.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftWrapsTest {

    private val me = "a".repeat(64)
    private val target = "b".repeat(64)

    @Test
    fun `given a reply draft when it is written and read back then text, target and sensitivity survive`() {
        val body = DraftBody(content = "agreed", replyToEventId = target, sensitive = true)

        val read = parseDraftEvent(draftEventJson(body, me, createdAt = 10))

        assertEquals(body, read)
    }

    @Test
    fun `given a comment draft when it is written then its parent is a plain e tag and it reads back as a comment`() {
        val body = DraftBody(content = "nice shot", kind = Event.KIND_COMMENT, replyToEventId = target)

        val json = draftEventJson(body, me, createdAt = 10)

        assertTrue(json.contains("[\"e\",\"$target\"]"))
        assertEquals(body, parseDraftEvent(json))
    }

    @Test
    fun `given another client's kind-1 draft with root and reply markers when read then the reply marker is the target`() {
        val root = "c".repeat(64)
        val json = """{"kind":1,"content":"hi","tags":[["e","$root","","root"],["e","$target","","reply"],["p","$me"]]}"""

        assertEquals(target, parseDraftEvent(json)?.replyToEventId)
    }

    @Test
    fun `given a draft of a kind the composer cannot edit, blank or broken when read then it is ignored`() {
        assertNull(parseDraftEvent("""{"kind":30023,"content":"long read","tags":[]}"""))
        assertNull(parseDraftEvent("""{"kind":1,"content":"  ","tags":[]}"""))
        assertNull(parseDraftEvent("not json"))
    }

    private fun local(
        content: String = "local",
        syncedAt: Long? = 100,
        dirty: Boolean = false,
        deleted: Boolean = false
    ) = Draft(id = "d1", content = content, updatedAt = 1_000, syncedAt = syncedAt, dirty = dirty, deleted = deleted)

    private fun merge(local: Draft?, createdAt: Long, body: DraftBody?) =
        mergeRemoteDraft(local, "d1", createdAt, body, newId = { "fork" })

    @Test
    fun `given a wrap no newer than the one already seen when merged then nothing changes`() {
        assertEquals(DraftMerge.Ignore, merge(local(), createdAt = 100, body = DraftBody("old")))
    }

    @Test
    fun `given an unknown draft when its wrap arrives then it is added as synced, and an unknown deletion is ignored`() {
        val put = merge(null, createdAt = 200, body = DraftBody("from phone")) as DraftMerge.Put

        assertEquals("from phone", put.draft.content)
        assertEquals(200L, put.draft.syncedAt)
        assertEquals(false, put.draft.dirty)
        assertEquals(DraftMerge.Ignore, merge(null, createdAt = 200, body = null))
    }

    @Test
    fun `given a draft without local edits when a newer wrap arrives then it is replaced or removed`() {
        assertEquals("newer", (merge(local(), 200, DraftBody("newer")) as DraftMerge.Put).draft.content)
        assertEquals(DraftMerge.Remove, merge(local(), 200, null))
    }

    @Test
    fun `given local edits when a newer wrap with other text arrives then both texts are kept`() {
        val result = merge(local(content = "typed here", dirty = true), 200, DraftBody("typed there")) as DraftMerge.PutAndFork

        assertEquals("d1", result.remote.id)
        assertEquals("typed there", result.remote.content)
        assertEquals("fork", result.fork.id)
        assertEquals("typed here", result.fork.content)
        assertEquals(true, result.fork.dirty)
        assertNull(result.fork.syncedAt)
    }

    @Test
    fun `given local edits when a newer wrap with the same text arrives then the draft is just marked synced`() {
        val put = merge(local(content = "same", dirty = true), 200, DraftBody("same")) as DraftMerge.Put

        assertEquals(false, put.draft.dirty)
        assertEquals(200L, put.draft.syncedAt)
    }

    @Test
    fun `given local edits when a newer deletion arrives then the local text is kept to be published again`() {
        val put = merge(local(dirty = true), 200, null) as DraftMerge.Put

        assertEquals("local", put.draft.content)
        assertEquals(true, put.draft.dirty)
        assertEquals(200L, put.draft.syncedAt)
    }

    @Test
    fun `given a local deletion when newer text arrives from another device then the text wins`() {
        val put = merge(local(dirty = true, deleted = true), 200, DraftBody("still writing")) as DraftMerge.Put

        assertEquals("still writing", put.draft.content)
        assertEquals(false, put.draft.deleted)
        assertEquals(DraftMerge.Remove, merge(local(dirty = true, deleted = true), 200, null))
    }
}
