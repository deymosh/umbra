@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.umbra.app.data.repository

import com.umbra.app.domain.nip44.Nip44Gateway
import com.umbra.app.domain.nip51.RELAY_TAG_LISTS
import com.umbra.app.domain.nip51.RelayTagList
import com.umbra.app.domain.nip51.decodeRelayTagUrls
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.OwnRelayList
import com.umbra.app.domain.repository.UserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Watches the signed-in user's own private-by-default relay lists — search (kind 10007), index
 * (kind 10086) and private relays (NIP-37, kind 10013) — for a fresh NIP-44 encrypted part
 * ([RelayTagList.encryptedContent]) worth decrypting, and applies it as relay roles once decrypted
 * — for the whole session, not just while some particular screen happens to be open (see
 * NostrSessionManager.start()/stop(), which drives this).
 *
 * Decryption itself is just [Nip44Gateway.nip44Decrypt] — background/ContentProvider fast path
 * first, interactive Amber request (via the app-wide [com.umbra.app.data.amber.AmberRequestCoordinator])
 * as fallback. Each list is watched in its own coroutine, and the decrypt calls are deliberately
 * left free to run concurrently: when they land within milliseconds of each other at session
 * start (the common case, no remembered signer permission yet), Amber combines them into one
 * approval screen, answered together via its batched "results" response, which
 * AmberRequestCoordinator.deliverResult parses and dispatches to each waiter.
 */
@Singleton
class RelayListDecryptionCoordinator @Inject constructor(
    private val userRepository: UserRepository,
    private val userPreferences: UserPreferences,
    private val nip44Gateway: Nip44Gateway
) {
    // The running watchers; stop() cancels them, so a later session never stacks a second set
    // (which would ask the signer to decrypt each list twice).
    private var watchers: List<Job> = emptyList()

    /** Idempotent — safe to call on every NostrSessionManager.start(); a second call no-ops. */
    @Synchronized
    fun start(scope: CoroutineScope) {
        if (watchers.isNotEmpty()) return
        watchers = RELAY_TAG_LISTS.map { list -> scope.launch { watch(list) } }
    }

    @Synchronized
    fun stop() {
        watchers.forEach { it.cancel() }
        watchers = emptyList()
    }

    private suspend fun watch(list: OwnRelayList) {
        listSnapshotFlow(list)
            .collect { (ownPubkey, snapshot) ->
                val content = snapshot.encryptedContent ?: return@collect
                if (userRepository.wasRelayListContentApplied(content)) return@collect
                val plaintext = nip44Gateway.nip44Decrypt(content, ownPubkey, ownPubkey) ?: return@collect
                val merged = snapshot.relayUrls + decodeRelayTagUrls(plaintext)
                userRepository.applyDecryptedRelayTagList(list, ownPubkey, merged)
                userRepository.markRelayListContentApplied(content)
            }
    }

    private fun listSnapshotFlow(list: OwnRelayList): Flow<Pair<String, RelayTagList>> =
        userPreferences.getPublicKeyFlow()
            .flatMapLatest { pubkey ->
                if (pubkey.isNullOrBlank() || pubkey == UserPreferences.ANONYMOUS_PUBKEY) {
                    flowOf<Pair<String, RelayTagList>?>(null)
                } else {
                    userRepository.observeRelayTagList(list, pubkey)
                        .map { snapshot -> snapshot?.let { pubkey to it } }
                }
            }
            .filterNotNull()
}
