package com.umbra.app.data.repository

import com.umbra.app.data.db.dao.FeedFilterDao
import com.umbra.app.data.db.entities.FeedFilterEntity
import com.umbra.app.domain.feed.DefaultFeedFilters
import com.umbra.app.domain.feed.FeedSource
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.testutil.fakes.FakeUserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedRepositoryImplTest {

    private val pubkey = "a".repeat(64)

    @Test
    fun `given an empty table when seeding a signed-in session then following and global exist with following active`() = runTest {
        val dao = FakeFeedFilterDao()
        val repo = FeedRepositoryImpl(dao, FakeUserPreferences(initialPubkey = pubkey))

        repo.ensureDefaultFiltersSeeded()

        assertEquals(listOf("feed_following", "feed_default"), repo.getAllFilters().first().map { it.id })
        assertEquals(listOf("feed_following"), repo.getActiveFilters().first().map { it.id })
    }

    @Test
    fun `given an empty table when seeding a read-only session then global is active`() = runTest {
        val dao = FakeFeedFilterDao()
        val repo = FeedRepositoryImpl(dao, FakeUserPreferences(initialPubkey = UserPreferences.ANONYMOUS_PUBKEY))

        repo.ensureDefaultFiltersSeeded()

        assertEquals(listOf("feed_default"), repo.getActiveFilters().first().map { it.id })
    }

    @Test
    fun `given nobody signed in when seeding then nothing is written`() = runTest {
        val dao = FakeFeedFilterDao()
        val repo = FeedRepositoryImpl(dao, FakeUserPreferences())

        repo.ensureDefaultFiltersSeeded()

        assertEquals(0, dao.countFilters())
    }

    @Test
    fun `given an install seeded before following existed when seeding then following is added once, switched off`() = runTest {
        val dao = FakeFeedFilterDao()
        val prefs = FakeUserPreferences(initialPubkey = pubkey)
        dao.insertFilter(FeedFilterEntity(id = DefaultFeedFilters.DEFAULT.id, name = "Default", isActive = true))
        val repo = FeedRepositoryImpl(dao, prefs)

        repo.ensureDefaultFiltersSeeded()

        assertEquals(false, dao.getFilterById("feed_following")?.isActive)
        assertEquals(listOf("feed_default"), repo.getActiveFilters().first().map { it.id })
        assertEquals(DefaultFeedFilters.VERSION, prefs.seededFeedDefaults)

        // Deleted by the user: it stays deleted.
        repo.removeFilter("feed_following")
        repo.ensureDefaultFiltersSeeded()
        assertNull(dao.getFilterById("feed_following"))
    }

    @Test
    fun `given a deleted global filter on an old install when seeding then it is not brought back`() = runTest {
        val dao = FakeFeedFilterDao()
        dao.insertFilter(FeedFilterEntity(id = "filter_mine", name = "Mine", isActive = true))
        val repo = FeedRepositoryImpl(dao, FakeUserPreferences(initialPubkey = pubkey))

        repo.ensureDefaultFiltersSeeded()

        assertNull(dao.getFilterById(DefaultFeedFilters.DEFAULT.id))
        assertEquals(false, dao.getFilterById("feed_following")?.isActive)
    }

    @Test
    fun `given a hashtag source when a filter is selected then it is the only active one and the source resets`() = runTest {
        val dao = FakeFeedFilterDao()
        val repo = FeedRepositoryImpl(dao, FakeUserPreferences(initialPubkey = pubkey))
        repo.ensureDefaultFiltersSeeded()
        repo.setFilterActive(DefaultFeedFilters.DEFAULT.id, true)
        repo.setFeedSource(FeedSource.Hashtag("bitcoin"))

        repo.selectFilter(DefaultFeedFilters.DEFAULT.id)

        assertEquals(listOf("feed_default"), repo.getActiveFilters().first().map { it.id })
        assertEquals(FeedSource.Filters, repo.observeFeedSource().first())
    }

    @Test
    fun `given edited filters when reset then both defaults return and the source resets`() = runTest {
        val dao = FakeFeedFilterDao()
        val repo = FeedRepositoryImpl(dao, FakeUserPreferences(initialPubkey = pubkey))
        repo.ensureDefaultFiltersSeeded()
        repo.removeFilter("feed_following")
        repo.setFeedSource(FeedSource.Hashtag("bitcoin"))

        repo.resetToDefaults()

        assertTrue(dao.getFilterById("feed_following")?.isActive == true)
        assertEquals(FeedSource.Filters, repo.observeFeedSource().first())
    }

    private class FakeFeedFilterDao : FeedFilterDao {
        private val rows = MutableStateFlow<Map<String, FeedFilterEntity>>(emptyMap())

        private fun sorted(): Flow<List<FeedFilterEntity>> = rows.map { it.values.sortedBy(FeedFilterEntity::createdAtMillis) }

        override fun observeAllFilters(): Flow<List<FeedFilterEntity>> = sorted()
        override fun observeActiveFilters(): Flow<List<FeedFilterEntity>> = sorted().map { list -> list.filter { it.isActive } }
        override suspend fun getFilterById(id: String): FeedFilterEntity? = rows.value[id]
        override suspend fun countFilters(): Int = rows.value.size
        override suspend fun insertFilter(filter: FeedFilterEntity) {
            rows.value = rows.value + (filter.id to filter)
        }
        override suspend fun insertFilters(filters: List<FeedFilterEntity>) {
            rows.value = rows.value + filters.associateBy { it.id }
        }
        override suspend fun deleteFilterById(id: String) {
            rows.value = rows.value - id
        }
        override suspend fun deleteAll() {
            rows.value = emptyMap()
        }
        override suspend fun setFilterActive(id: String, active: Boolean, updatedAtMillis: Long) {
            val row = rows.value[id] ?: return
            insertFilter(row.copy(isActive = active, updatedAtMillis = updatedAtMillis))
        }
        override suspend fun setOnlyActive(id: String, updatedAtMillis: Long) {
            rows.value = rows.value.mapValues { (key, row) -> row.copy(isActive = key == id) }
        }
    }
}
