package com.umbra.app.testutil.fakes

import com.umbra.app.data.db.dao.RelayDao
import com.umbra.app.data.db.entities.RelayEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * In-memory [RelayDao] keyed by id, with the real table's unique-URL rule (an insert replaces the
 * row with the same URL), so [com.umbra.app.data.repository.RelayRepositoryImpl] runs unchanged.
 */
internal class FakeRelayDao(initial: List<RelayEntity> = emptyList()) : RelayDao {
    private val rows = MutableStateFlow(initial.associateBy { it.id })

    val all: List<RelayEntity> get() = rows.value.values.toList()

    override fun getAllRelays(): Flow<List<RelayEntity>> =
        rows.map { it.values.sortedByDescending { row -> row.addedAtMillis } }

    override suspend fun getAllRelaysOnce(): List<RelayEntity> = all

    override suspend fun getRelayByUrl(url: String): RelayEntity? = all.firstOrNull { it.url == url }

    override suspend fun getRelayById(id: String): RelayEntity? = rows.value[id]

    override suspend fun insertRelay(relay: RelayEntity) {
        rows.value = rows.value.filterValues { it.url != relay.url } + (relay.id to relay)
    }

    override suspend fun insertRelays(relays: List<RelayEntity>) = relays.forEach { insertRelay(it) }

    override suspend fun updateRelay(relay: RelayEntity) {
        if (relay.id in rows.value) rows.value = rows.value + (relay.id to relay)
    }

    override suspend fun updateRelayInfo(id: String, relayInfoJson: String?, fetchedAtMillis: Long?) {
        val row = rows.value[id] ?: return
        rows.value = rows.value + (id to row.copy(relayInfoJson = relayInfoJson, nip11FetchedAtMillis = fetchedAtMillis))
    }

    override suspend fun deleteRelayById(id: String) {
        rows.value = rows.value - id
    }

    override suspend fun deleteAll() {
        rows.value = emptyMap()
    }

    override suspend fun countRelays(): Int = rows.value.size
}
