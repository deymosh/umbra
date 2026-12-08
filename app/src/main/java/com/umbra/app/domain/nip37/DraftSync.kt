package com.umbra.app.domain.nip37

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Syncs the signed-in user's drafts with their private relays (NIP-37 kind 10013) as kind-31234
 * wraps, NIP-44 encrypted to themselves. Nothing goes to any other relay: with no private relay,
 * drafts stay on this device. Automatic syncs only use the signer's silent path and never open
 * it; [syncNow] may ask.
 */
interface DraftSync {
    /** The private relays drafts are synced with (blocked relays left out). */
    val privateRelays: StateFlow<List<String>>

    /** Wraps read from the relays that the signer would not decrypt without asking. */
    val lockedCount: StateFlow<Int>

    /** Publishes changed drafts in the background, if the signer allows it silently. */
    fun requestSync()

    /**
     * Stores [body] as draft [id] of [ownerPubkey], then syncs as [requestSync] does. Runs even
     * after the caller is gone, for a screen saving on its way out.
     */
    fun saveAndSync(ownerPubkey: String, id: String, body: DraftBody)

    /**
     * Decrypts locked wraps and publishes changed drafts, asking the signer when needed.
     * Returns false when something is still left unsynced. With no private relay there is
     * nothing to sync with: drafts stay on this device and this returns true.
     */
    suspend fun syncNow(): Boolean

    companion object {
        /** Syncs nothing; for tests and previews. */
        val NONE: DraftSync = object : DraftSync {
            override val privateRelays: StateFlow<List<String>> = MutableStateFlow(emptyList())
            override val lockedCount: StateFlow<Int> = MutableStateFlow(0)
            override fun requestSync() = Unit
            override fun saveAndSync(ownerPubkey: String, id: String, body: DraftBody) = Unit
            override suspend fun syncNow(): Boolean = true
        }
    }
}
