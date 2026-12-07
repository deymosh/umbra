package com.umbra.app.domain.repository

import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayRole
import kotlinx.coroutines.flow.Flow

/**
 * The relays Umbra knows about: the user's own lists (published flags plus unpublished edits) and
 * discovered relays.
 *
 * Every write is a read-modify-write of one row under a single lock, and every stored row goes
 * through [Relay.normalized] first (a row it returns null for is deleted). Two writers — say the
 * user's edit and an own relay list arriving from a relay — therefore never overwrite each other's
 * change to the same row.
 */
interface RelayRepository {

    fun getAllRelays(): Flow<List<Relay>>

    suspend fun getRelayById(id: String): Relay?

    /**
     * Rewrites the relay stored under [url] (normalized). [transform] receives null when there is
     * none and returns the row to store, or null to delete it.
     */
    suspend fun editRelayByUrl(url: String, transform: (Relay?) -> Relay?)

    /** Same as [editRelayByUrl], by id; no-op when the relay doesn't exist. */
    suspend fun editRelay(id: String, transform: (Relay) -> Relay?)

    /**
     * Sets what the user's published lists declare: for each role in [lists], exactly the given
     * relay URLs are on it from now on.
     *
     * For an own list received from a relay ([keepListed] false) unpublished edits stay as they
     * are, except those the new state already matches. After Umbra published a list
     * ([keepListed] true) every relay stays on or off the list exactly as the user has it now: an
     * edit made while the signer was open (Undo included) becomes a pending edit against the newly
     * published state instead of being lost.
     */
    suspend fun applyPublishedLists(lists: Map<RelayRole, Set<String>>, keepListed: Boolean = false)

    /** Drops every unpublished list edit. */
    suspend fun discardPendingEdits()

    /**
     * Seed default relays only for a true first-login scenario.
     * Must not override an existing empty list chosen by the user.
     */
    suspend fun bootstrapDefaultsOnFirstLogin()

    /**
     * Remove all persisted relay configuration for the current user/session.
     */
    suspend fun clearUserRelayConfig()
}
