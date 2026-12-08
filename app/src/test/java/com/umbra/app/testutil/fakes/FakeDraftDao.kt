package com.umbra.app.testutil.fakes

import com.umbra.app.data.db.dao.DraftDao
import com.umbra.app.data.db.entities.DraftEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [DraftDao] with the same query semantics as the Room one. */
internal class FakeDraftDao : DraftDao {
    private val rows = MutableStateFlow<Map<Pair<String, String>, DraftEntity>>(emptyMap())

    val all: List<DraftEntity> get() = rows.value.values.toList()

    override fun observeVisible(accountPubkey: String): Flow<List<DraftEntity>> = rows.map { map ->
        map.values.filter { it.accountPubkey == accountPubkey && !it.deleted }.sortedByDescending { it.updatedAtMillis }
    }

    override suspend fun get(accountPubkey: String, id: String): DraftEntity? = rows.value[accountPubkey to id]

    override suspend fun findReply(accountPubkey: String, replyToEventId: String): DraftEntity? =
        rows.value.values
            .filter { it.accountPubkey == accountPubkey && it.replyToEventId == replyToEventId && !it.deleted }
            .maxByOrNull { it.updatedAtMillis }

    override suspend fun pending(accountPubkey: String): List<DraftEntity> =
        rows.value.values.filter { it.accountPubkey == accountPubkey && it.dirty }

    override suspend fun upsert(entity: DraftEntity) {
        rows.value = rows.value + ((entity.accountPubkey to entity.id) to entity)
    }

    override suspend fun delete(accountPubkey: String, id: String) {
        rows.value = rows.value - (accountPubkey to id)
    }

    override suspend fun deleteAll() {
        rows.value = emptyMap()
    }
}
