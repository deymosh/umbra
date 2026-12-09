package com.umbra.app.data.repository

import com.umbra.app.data.db.dao.FeedFilterDao
import com.umbra.app.data.db.mapper.toDomain
import com.umbra.app.data.db.mapper.toEntity
import com.umbra.app.domain.feed.DefaultFeedFilters
import com.umbra.app.domain.feed.FeedFilter
import com.umbra.app.domain.feed.FeedSource
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.repository.FeedRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Room-backed implementation of FeedRepository (SSoT).
 */
@Singleton
class FeedRepositoryImpl @Inject constructor(
    @Named("encrypted") private val feedFilterDao: FeedFilterDao,
    private val userPreferences: UserPreferences
) : FeedRepository {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // The process-start seed and a login's seed can overlap; each reads the table, then writes.
    private val seedLock = Mutex()

    init {
        repoScope.launch {
            ensureDefaultFiltersSeeded()
        }
    }

    // flowOn(IO): toDomain() (FeedFilterMapper) JSON-decodes three fields per filter
    // (mutedPubkeysJson/excludedTagsJson/excludedHashtagsJson) — with no flowOn this ran on
    // whatever dispatcher collected the flow, which for every collector here (FeedConfigViewModel,
    // FeedViewModel, NostrSessionManager) is viewModelScope/Main.immediate. Same bug shape already
    // fixed for RelayRepositoryImpl.getAllRelays().
    override fun getAllFilters(): Flow<List<FeedFilter>> =
        feedFilterDao.observeAllFilters()
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(Dispatchers.IO)

    // No synthetic fallback filter when this is empty — the user is allowed to have zero active
    // filters (nothing is mandatory). Callers (FeedViewModel.mergeFilters/computedFeedFlow,
    // NostrSessionManager) each fall back to DefaultFeedFilters.DEFAULT on an empty list, so zero
    // active filters shows the general default feed rather than nothing.
    override fun getActiveFilters(): Flow<List<FeedFilter>> =
        feedFilterDao.observeActiveFilters()
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(Dispatchers.IO)

    // withContext(IO): same reasoning as getAllFilters/getActiveFilters above — toDomain()
    // JSON-decodes three fields, which would otherwise run on this suspend fun's caller's own
    // dispatcher (Main.immediate for every current call site).
    override suspend fun getFilterById(id: String): FeedFilter? = withContext(Dispatchers.IO) {
        feedFilterDao.getFilterById(id)?.toDomain()
    }

    override suspend fun addFilter(filter: FeedFilter) {
        if (filter.isActive) {
            feedFilterDao.insertFilter(filter.toEntity().copy(isActive = true, updatedAtMillis = System.currentTimeMillis()))
            return
        }
        feedFilterDao.insertFilter(filter.toEntity().copy(updatedAtMillis = System.currentTimeMillis()))
    }

    override suspend fun updateFilter(filter: FeedFilter) {
        val exists = feedFilterDao.getFilterById(filter.id) != null
        if (!exists) return

        feedFilterDao.insertFilter(filter.toEntity().copy(updatedAtMillis = System.currentTimeMillis()))
    }

    // Deleting the (or an) active filter simply leaves however many filters remain active —
    // possibly zero. No forced fallback: the user is allowed to end up with no active filter.
    override suspend fun removeFilter(id: String) {
        feedFilterDao.deleteFilterById(id)
    }

    override suspend fun setFilterActive(id: String, active: Boolean) {
        feedFilterDao.setFilterActive(id, active, System.currentTimeMillis())
    }

    // Mute edits read the filter, then write a copy: serialized so concurrent edits can't drop one.
    private val mutedEditLock = Mutex()

    override suspend fun addMutedAuthor(filterId: String, pubkey: String) = mutedEditLock.withLock {
        val filter = getFilterById(filterId) ?: return@withLock
        val newMuted = filter.mutedPubkeys.toMutableSet()
        newMuted.add(pubkey)
        updateFilter(filter.copy(mutedPubkeys = newMuted))
    }

    override suspend fun removeMutedAuthor(filterId: String, pubkey: String) = mutedEditLock.withLock {
        val filter = getFilterById(filterId) ?: return@withLock
        val newMuted = filter.mutedPubkeys.toMutableSet()
        newMuted.remove(pubkey)
        updateFilter(filter.copy(mutedPubkeys = newMuted))
    }

    override suspend fun updateMutedAuthors(filterId: String, mutedPubkeys: Set<String>) = mutedEditLock.withLock {
        val filter = getFilterById(filterId) ?: return@withLock
        updateFilter(filter.copy(mutedPubkeys = mutedPubkeys))
    }

    override suspend fun resetToDefaults() = seedLock.withLock {
        feedFilterDao.deleteAll()
        insertAllDefaults()
        userPreferences.setFeedSource(FeedSource.Filters)
    }

    override suspend fun ensureDefaultFiltersSeeded() = seedLock.withLock {
        // Nobody signed in yet: which default starts active depends on the session, so the login
        // that follows seeds instead.
        if (userPreferences.getPublicKey() == null) return@withLock
        if (feedFilterDao.countFilters() == 0) {
            insertAllDefaults()
            return@withLock
        }
        // A table seeded before versions were recorded holds the first default set.
        val seeded = userPreferences.getFeedDefaultsVersion() ?: 1
        if (seeded >= DefaultFeedFilters.VERSION) return@withLock
        DefaultFeedFilters.SEEDS
            .filter { (filter, since) -> since > seeded && feedFilterDao.getFilterById(filter.id) == null }
            .forEach { (filter, _) -> feedFilterDao.insertFilter(filter.copy(isActive = false).toEntity()) }
        userPreferences.setFeedDefaultsVersion(DefaultFeedFilters.VERSION)
    }

    override fun observeFeedSource(): Flow<FeedSource> = userPreferences.getFeedSourceFlow()

    override suspend fun setFeedSource(source: FeedSource) = userPreferences.setFeedSource(source)

    override suspend fun selectFilter(id: String) {
        feedFilterDao.setOnlyActive(id, System.currentTimeMillis())
        userPreferences.setFeedSource(FeedSource.Filters)
    }

    private suspend fun insertAllDefaults() {
        val active = DefaultFeedFilters.initiallyActive(userPreferences.isAnonymousSession()).id
        val now = System.currentTimeMillis()
        // Listed order is the switcher's order, which follows createdAtMillis.
        val entities = DefaultFeedFilters.SEEDS.mapIndexed { index, (filter, _) ->
            filter.copy(isActive = filter.id == active, createdAtMillis = now + index, updatedAtMillis = now).toEntity()
        }
        feedFilterDao.insertFilters(entities)
        userPreferences.setFeedDefaultsVersion(DefaultFeedFilters.VERSION)
    }
}

