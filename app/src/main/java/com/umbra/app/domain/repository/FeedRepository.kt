package com.umbra.app.domain.repository

import com.umbra.app.domain.feed.FeedFilter
import com.umbra.app.domain.feed.FeedSource
import kotlinx.coroutines.flow.Flow

/**
 * Domain repository interface for feed configuration.
 * Manages feed filters and display preferences.
 */
interface FeedRepository {

    /**
     * Get all feed filters as a stream of updates
     */
    fun getAllFilters(): Flow<List<FeedFilter>>

    /**
     * Get the currently active filters (multiple allowed)
     */
    fun getActiveFilters(): Flow<List<FeedFilter>>

    /**
     * Get a specific filter by ID
     */
    suspend fun getFilterById(id: String): FeedFilter?

    /**
     * Add a new feed filter
     */
    suspend fun addFilter(filter: FeedFilter)

    /**
     * Update an existing filter
     */
    suspend fun updateFilter(filter: FeedFilter)

    /**
     * Remove a filter by ID
     */
    suspend fun removeFilter(id: String)

    /**
     * Set a single filter active/inactive
     */
    suspend fun setFilterActive(id: String, active: Boolean)

    /**
     * Create a new muted pubkey entry
     */
    suspend fun addMutedAuthor(filterId: String, pubkey: String)

    /**
     * Remove a muted pubkey
     */
    suspend fun removeMutedAuthor(filterId: String, pubkey: String)

    suspend fun updateMutedAuthors(filterId: String, mutedPubkeys: Set<String>)

    /**
     * Reset to default filters
     */
    suspend fun resetToDefaults()

    /**
     * Seeds the default filters for the signed-in session; safe to call any number of times and a
     * no-op before anyone is signed in. An empty table gets every default, with Following active
     * (Global for a read-only session). A table that already has filters only gets defaults newer
     * than the last seeded DefaultFeedFilters.VERSION, inserted switched off, once: a default the
     * user deleted after that never comes back. Runs once at process start (FeedRepositoryImpl's
     * init block) and again at login, since a logout wipes the feed_filter table.
     */
    suspend fun ensureDefaultFiltersSeeded()

    /** Home's chosen source (see FeedSource); persists across launches, reset by a logout. */
    fun observeFeedSource(): Flow<FeedSource>

    suspend fun setFeedSource(source: FeedSource)

    /** Makes [id] the only active filter and shows Home as that filter saves it. */
    suspend fun selectFilter(id: String)
}
