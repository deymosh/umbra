package com.umbra.app.domain.repository

import com.umbra.app.domain.nip37.Draft
import com.umbra.app.domain.nip37.DraftBody
import kotlinx.coroutines.flow.Flow

/**
 * The signed-in user's drafts, any number per account, in the encrypted database. Every write is
 * scoped to [ownerPubkey], so one account never sees another's drafts. Edits mark a draft dirty
 * until [com.umbra.app.domain.nip37.DraftSync] publishes its NIP-37 wrap.
 */
interface DraftRepository {
    /** Drafts not deleted, most recently edited first. */
    fun observeDrafts(ownerPubkey: String): Flow<List<Draft>>

    /** A draft not deleted, or null. */
    suspend fun getDraft(ownerPubkey: String, id: String): Draft?

    /** The most recently edited draft replying to [replyToEventId], so Reply on that note resumes it. */
    suspend fun findReplyDraft(ownerPubkey: String, replyToEventId: String): Draft?

    /** Creates or edits draft [id]; blank content deletes it instead. */
    suspend fun saveDraft(ownerPubkey: String, id: String, body: DraftBody)

    /**
     * Deletes draft [id]. One that ever reached the relays stays as a deleted row until its blank
     * wrap is published; one that never did is removed at once.
     */
    suspend fun deleteDraft(ownerPubkey: String, id: String)

    /** Drafts whose wrap is out of date on the relays, deleted ones included. */
    suspend fun pendingDrafts(ownerPubkey: String): List<Draft>

    /**
     * Records that a wrap created at [wrapCreatedAt] was published for draft [id] as it stood at
     * [publishedUpdatedAt]. The draft stays dirty if it was edited after that snapshot. False when
     * the draft is gone (deleted before it ever synced), so nothing could record the wrap.
     */
    suspend fun markSynced(ownerPubkey: String, id: String, wrapCreatedAt: Long, publishedUpdatedAt: Long): Boolean

    /** The created_at the draft [id] last caught up with, deleted rows included; null if unknown. */
    suspend fun syncedAt(ownerPubkey: String, id: String): Long?

    /** Applies a wrap read from a relay ([body] null for a deletion); see mergeRemoteDraft. */
    suspend fun applyRemote(ownerPubkey: String, wrapId: String, wrapCreatedAt: Long, body: DraftBody?)
}
