package com.umbra.app.data.repository

import com.umbra.app.domain.nip37.DraftBody
import com.umbra.app.testutil.fakes.FakeDraftDao
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftRepositoryImplTest {

    private val me = "A".repeat(64)
    private val other = "b".repeat(64)
    private val dao = FakeDraftDao()
    private var now = 1_000L
    private val repository = DraftRepositoryImpl(dao, clock = { now })

    @Test
    fun `given drafts of two accounts when one is observed then only its own drafts show, newest first`() = runTest {
        repository.saveDraft(me, "d1", DraftBody("first"))
        now += 10
        repository.saveDraft(me, "d2", DraftBody("second"))
        repository.saveDraft(other, "d3", DraftBody("not mine"))

        assertEquals(listOf("d2", "d1"), repository.observeDrafts(me).first().map { it.id })
        assertEquals(listOf("d3"), repository.observeDrafts(other).first().map { it.id })
    }

    @Test
    fun `given a draft never synced when it is deleted or blanked then it is gone at once`() = runTest {
        repository.saveDraft(me, "d1", DraftBody("gm"))
        repository.deleteDraft(me, "d1")
        repository.saveDraft(me, "d2", DraftBody("gn"))
        repository.saveDraft(me, "d2", DraftBody("  "))

        assertTrue(dao.all.isEmpty())
    }

    @Test
    fun `given a synced draft when it is deleted then it stays hidden and pending until the blank wrap goes out`() = runTest {
        repository.saveDraft(me, "d1", DraftBody("gm"))
        val saved = repository.pendingDrafts(me).single()
        repository.markSynced(me, "d1", wrapCreatedAt = 50, publishedUpdatedAt = saved.updatedAt)

        repository.deleteDraft(me, "d1")

        assertNull(repository.getDraft(me, "d1"))
        val tombstone = repository.pendingDrafts(me).single()
        assertTrue(tombstone.deleted)
        repository.markSynced(me, "d1", wrapCreatedAt = 60, publishedUpdatedAt = tombstone.updatedAt)
        assertTrue(dao.all.isEmpty())
    }

    @Test
    fun `given an edit made while its wrap was being published when marked synced then it stays pending`() = runTest {
        repository.saveDraft(me, "d1", DraftBody("gm"))
        val published = repository.pendingDrafts(me).single()
        repository.saveDraft(me, "d1", DraftBody("gm nostr"))

        repository.markSynced(me, "d1", wrapCreatedAt = 50, publishedUpdatedAt = published.updatedAt)

        val draft = repository.getDraft(me, "d1")!!
        assertTrue(draft.dirty)
        assertEquals(50L, draft.syncedAt)
    }

    @Test
    fun `given unsynced local text when another device's newer text arrives then both drafts are kept`() = runTest {
        repository.saveDraft(me, "d1", DraftBody("gm"))
        repository.markSynced(me, "d1", wrapCreatedAt = 50, publishedUpdatedAt = repository.pendingDrafts(me).single().updatedAt)
        now += 10
        repository.saveDraft(me, "d1", DraftBody("gm from the tablet"))

        repository.applyRemote(me, "d1", wrapCreatedAt = 60, body = DraftBody("gm from the phone"))

        val drafts = repository.observeDrafts(me).first()
        assertEquals(setOf("gm from the tablet", "gm from the phone"), drafts.map { it.content }.toSet())
        assertEquals("gm from the phone", repository.getDraft(me, "d1")?.content)
    }

    @Test
    fun `given a draft deleted before its first wrap was recorded when marked synced then the caller is told it is gone`() = runTest {
        repository.saveDraft(me, "d1", DraftBody("gm"))
        val published = repository.pendingDrafts(me).single()
        repository.deleteDraft(me, "d1")

        assertEquals(false, repository.markSynced(me, "d1", wrapCreatedAt = 50, publishedUpdatedAt = published.updatedAt))
    }

    @Test
    fun `given reply drafts when Reply opens on that note then the newest one is found`() = runTest {
        repository.saveDraft(me, "d1", DraftBody("older", replyToEventId = "e1"))
        now += 10
        repository.saveDraft(me, "d2", DraftBody("newer", replyToEventId = "e1"))

        assertEquals("d2", repository.findReplyDraft(me, "e1")?.id)
        assertNull(repository.findReplyDraft(me, "e2"))
    }
}
