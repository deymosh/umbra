package com.umbra.app.data.repository

import com.umbra.app.data.db.dao.DraftDao
import com.umbra.app.data.db.entities.DraftEntity
import com.umbra.app.domain.nip37.Draft
import com.umbra.app.domain.nip37.DraftBody
import com.umbra.app.domain.nip37.DraftMerge
import com.umbra.app.domain.nip37.mergeRemoteDraft
import com.umbra.app.domain.nip37.newDraftId
import com.umbra.app.domain.repository.DraftRepository
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Drafts are the user's own unpublished words, so they live in the encrypted database. Every
 * read-modify-write runs under one lock: the composer's autosave, a delete and a wrap arriving
 * from a relay can touch the same draft at once.
 */
@Singleton
class DraftRepositoryImpl internal constructor(
    private val dao: DraftDao,
    private val clock: () -> Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : DraftRepository {

    @Inject
    constructor(@Named("encrypted") dao: DraftDao) : this(dao, System::currentTimeMillis)

    private val lock = Mutex()

    override fun observeDrafts(ownerPubkey: String): Flow<List<Draft>> =
        dao.observeVisible(ownerPubkey.lowercase())
            .map { rows -> rows.map { it.toDraft() } }
            .distinctUntilChanged()

    override suspend fun getDraft(ownerPubkey: String, id: String): Draft? = io {
        dao.get(ownerPubkey.lowercase(), id)?.takeUnless { it.deleted }?.toDraft()
    }

    override suspend fun findReplyDraft(ownerPubkey: String, replyToEventId: String): Draft? = io {
        dao.findReply(ownerPubkey.lowercase(), replyToEventId)?.toDraft()
    }

    override suspend fun saveDraft(ownerPubkey: String, id: String, body: DraftBody) {
        if (body.content.isBlank()) return deleteDraft(ownerPubkey, id)
        val owner = ownerPubkey.lowercase()
        locked {
            val existing = dao.get(owner, id)?.toDraft()
            if (existing != null && !existing.deleted && existing.body == body) return@locked
            val draft = (existing ?: Draft(id = id, content = body.content, updatedAt = 0L)).copy(
                content = body.content,
                replyToEventId = body.replyToEventId,
                kind = body.kind,
                sensitive = body.sensitive,
                updatedAt = nextUpdatedAt(existing),
                dirty = true,
                deleted = false
            )
            dao.upsert(draft.toEntity(owner))
        }
    }

    override suspend fun deleteDraft(ownerPubkey: String, id: String) {
        val owner = ownerPubkey.lowercase()
        locked {
            val existing = dao.get(owner, id)?.toDraft() ?: return@locked
            if (existing.syncedAt == null) {
                dao.delete(owner, id)
            } else if (!existing.deleted) {
                dao.upsert(existing.copy(deleted = true, dirty = true, updatedAt = nextUpdatedAt(existing)).toEntity(owner))
            }
        }
    }

    override suspend fun pendingDrafts(ownerPubkey: String): List<Draft> = io {
        dao.pending(ownerPubkey.lowercase()).map { it.toDraft() }
    }

    override suspend fun markSynced(ownerPubkey: String, id: String, wrapCreatedAt: Long, publishedUpdatedAt: Long): Boolean {
        val owner = ownerPubkey.lowercase()
        return io {
            lock.withLock {
                val existing = dao.get(owner, id)?.toDraft() ?: return@withLock false
                val caughtUp = existing.updatedAt == publishedUpdatedAt
                if (caughtUp && existing.deleted) {
                    dao.delete(owner, id)
                } else {
                    dao.upsert(
                        existing.copy(
                            syncedAt = maxOf(existing.syncedAt ?: 0L, wrapCreatedAt),
                            dirty = existing.dirty && !caughtUp
                        ).toEntity(owner)
                    )
                }
                true
            }
        }
    }

    override suspend fun syncedAt(ownerPubkey: String, id: String): Long? = io {
        dao.get(ownerPubkey.lowercase(), id)?.syncedAt
    }

    override suspend fun applyRemote(ownerPubkey: String, wrapId: String, wrapCreatedAt: Long, body: DraftBody?) {
        val owner = ownerPubkey.lowercase()
        locked {
            val local = dao.get(owner, wrapId)?.toDraft()
            when (val merge = mergeRemoteDraft(local, wrapId, wrapCreatedAt, body, newId = ::newDraftId)) {
                DraftMerge.Ignore -> Unit
                DraftMerge.Remove -> dao.delete(owner, wrapId)
                is DraftMerge.Put -> dao.upsert(merge.draft.toEntity(owner))
                is DraftMerge.PutAndFork -> {
                    dao.upsert(merge.remote.toEntity(owner))
                    dao.upsert(merge.fork.toEntity(owner))
                }
            }
        }
    }

    /** Strictly increasing per draft, so a sync snapshot never matches a later edit made within the same millisecond. */
    private fun nextUpdatedAt(existing: Draft?): Long = maxOf(clock(), (existing?.updatedAt ?: 0L) + 1)

    private suspend fun locked(block: suspend () -> Unit) = io { lock.withLock { block() } }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(ioDispatcher) { block() }
}

private fun DraftEntity.toDraft() = Draft(
    id = id,
    content = content,
    replyToEventId = replyToEventId,
    kind = kind,
    sensitive = sensitive,
    updatedAt = updatedAtMillis,
    syncedAt = syncedAt,
    dirty = dirty,
    deleted = deleted
)

private fun Draft.toEntity(owner: String) = DraftEntity(
    accountPubkey = owner,
    id = id,
    content = content,
    replyToEventId = replyToEventId,
    kind = kind,
    sensitive = sensitive,
    updatedAtMillis = updatedAt,
    syncedAt = syncedAt,
    dirty = dirty,
    deleted = deleted
)
