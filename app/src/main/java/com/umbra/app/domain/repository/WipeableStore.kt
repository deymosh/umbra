package com.umbra.app.domain.repository

/**
 * Local data outside the encrypted database that logout and panic wipe must remove (read-later
 * items, cached NIP-05 checks, sync watermarks, usage counters, picked reaction emoji). Each store
 * registers itself into the set LogoutUseCase receives, so a new store is wiped by declaring it,
 * not by remembering to edit the logout path.
 */
interface WipeableStore {
    /** Removes everything this store kept, on disk and in memory. */
    suspend fun wipe()
}
