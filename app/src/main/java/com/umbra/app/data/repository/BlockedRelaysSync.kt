@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.umbra.app.data.repository

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.BlockedRelaysSnapshot
import com.umbra.app.domain.nip51.blockedRelaysIn
import com.umbra.app.domain.nip51.publicBlockedRelaysOf
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.usecase.DecryptOwnListItemsUseCase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps [BlockedRelaysRepositoryImpl] in step with the signed-in user's newest kind-10006 list for
 * the whole session (NostrSessionManager starts and stops it). Public `relay` tags apply as soon as
 * the list is stored. Private items need the signer: a changed ciphertext is decrypted, asking the
 * user if Amber has no standing permission, and the result is stored with it so an unchanged list
 * never asks again. Until a changed list is decrypted, or if decryption is refused, the private
 * relays read last stay blocked: an unreadable list never lifts a block.
 */
@Singleton
class BlockedRelaysSync @Inject constructor(
    private val eventRepository: EventRepository,
    private val userPreferences: UserPreferences,
    private val blockedRelays: BlockedRelaysRepositoryImpl,
    private val decryptOwnListItems: DecryptOwnListItemsUseCase
) {
    private var job: Job? = null

    /** Idempotent: a second call while running does nothing. */
    @Synchronized
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            userPreferences.getPublicKeyFlow()
                .map { pubkey -> pubkey?.lowercase()?.takeIf { it.length == 64 && it != UserPreferences.ANONYMOUS_PUBKEY } }
                .distinctUntilChanged()
                .flatMapLatest { owner ->
                    if (owner == null) {
                        emptyFlow()
                    } else {
                        eventRepository.observeEventsByPubkeyAndKind(owner, Event.KIND_BLOCKED_RELAYS, 1)
                            .map { events -> owner to events.firstOrNull() }
                    }
                }
                .distinctUntilChanged()
                .collect { (owner, list) -> if (list != null) apply(owner, list) }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun apply(owner: String, list: Event) {
        val previous = blockedRelays.current()?.takeIf { it.ownerPubkey == owner }
        val content = list.content
        val privateRelays = when {
            content.isBlank() -> emptySet()
            previous?.privateContent == content -> previous.privateRelays
            else -> decryptOwnListItems(content, interactive = true)?.let(::blockedRelaysIn)
        }
        val next = BlockedRelaysSnapshot(
            ownerPubkey = owner,
            relays = publicBlockedRelaysOf(list) + (privateRelays ?: previous?.privateRelays.orEmpty()),
            // A list that couldn't be read keeps the old ciphertext, so the next session tries again.
            privateContent = if (privateRelays != null) content else previous?.privateContent.orEmpty(),
            privateRelays = privateRelays ?: previous?.privateRelays.orEmpty()
        )
        if (next != previous) blockedRelays.update(next)
    }
}
