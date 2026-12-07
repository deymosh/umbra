package com.umbra.app.ui.relay

import com.umbra.app.R
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.nip44.Nip44Gateway
import com.umbra.app.domain.nip51.encodeRelayTagUrls
import com.umbra.app.domain.nip55.AmberSignerGateway
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.OwnRelayList
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.repository.RelayRepository
import com.umbra.app.domain.usecase.PublishSignedEventUseCase
import com.umbra.app.ui.common.UiMessage
import com.umbra.app.util.coroutines.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The lists with unpublished edits in [relays], in publishing order. */
internal fun listsWithPendingEdits(relays: List<Relay>): List<OwnRelayList> {
    val touched = relays.flatMapTo(HashSet()) { relay -> relay.pendingRoleEdits.keys.map { it.list } }
    return OwnRelayList.entries.filter { it in touched }
}

/** For each role of [list], the relays on it once the pending edits are applied. */
internal fun listedUrls(relays: List<Relay>, list: OwnRelayList): Map<RelayRole, Set<String>> =
    list.roles.associateWith { role -> relays.filter { it.isListed(role) }.mapTo(LinkedHashSet()) { it.url } }

/**
 * Publishes the user's relay lists that have unpublished edits (the "Publish" action of
 * RelayConfigScreen's changes bar), sharing [RelayConfigViewModel]'s [state] for progress and
 * errors. One signer round trip per list: kind 10002 and 10050 are signed as they are; search
 * (10007), index (10086) and private relays (10013) are NIP-44 encrypted to the user first, so
 * only they can read them. A rejected or failed list stops the rest.
 *
 * After each list is published, its relays' published flags become exactly what was signed
 * ([RelayRepository.applyPublishedLists] with keepListed), and anything the user changed while the
 * signer was open stays pending for the next publish.
 */
internal class RelayListPublishingCoordinator(
    private val amberSignerGateway: AmberSignerGateway,
    private val nip44Gateway: Nip44Gateway,
    private val publishSignedEventUseCase: PublishSignedEventUseCase,
    private val relayRepository: RelayRepository,
    private val userPreferences: UserPreferences,
    private val state: MutableStateFlow<RelayConfigState>,
    private val scope: CoroutineScope
) {

    fun publishRelayLists() {
        if (state.value.isPublishing) return
        if (!userPreferences.canSignWithAmber()) {
            state.update {
                it.copy(errorMessage = UiMessage.Res(R.string.error_publish_relay_lists_unavailable))
            }
            return
        }
        state.update { it.copy(isPublishing = true) }
        scope.launch {
            try {
                val relays = relayRepository.getAllRelays().first()
                for (list in listsWithPendingEdits(relays)) {
                    val urls = listedUrls(relays, list)
                    val signedEvent = signList(list, urls) ?: return@launch
                    val result = publishSignedEventUseCase(signedEvent)
                    if (result.isFailure) {
                        state.update {
                            it.copy(errorMessage = UiMessage.Res(R.string.error_publish_relay_list, listOf(result.exceptionOrNull()?.message ?: "")))
                        }
                        return@launch
                    }
                    runCatchingCancellable { relayRepository.applyPublishedLists(urls, keepListed = true) }
                        .onFailure { e ->
                            state.update { it.copy(errorMessage = UiMessage.Res(R.string.error_update_relay, listOf(e.message ?: ""))) }
                        }
                }
            } finally {
                state.update { it.copy(isPublishing = false) }
            }
        }
    }

    /** Builds, encrypts where the list is private, and signs [list]. Null on any rejection/failure. */
    private suspend fun signList(list: OwnRelayList, urls: Map<RelayRole, Set<String>>): String? {
        val ownPubkey = userPreferences.getPublicKey() ?: return null
        val eventJson = when (list) {
            OwnRelayList.RELAYS -> {
                val write = urls[RelayRole.OUTBOX].orEmpty()
                val read = urls[RelayRole.INBOX].orEmpty()
                NostrEventBuilder.relayList(writeOnly = write - read, readOnly = read - write, both = write intersect read)
            }
            OwnRelayList.DM -> NostrEventBuilder.dmRelayList(urls[RelayRole.DM].orEmpty())
            OwnRelayList.SEARCH, OwnRelayList.INDEX, OwnRelayList.PRIVATE -> {
                val plaintext = encodeRelayTagUrls(urls.values.flatten().toSet())
                val ciphertext = nip44Gateway.nip44Encrypt(plaintext, ownPubkey, ownPubkey) ?: return null
                NostrEventBuilder.encryptedRelayTagList(list.eventKind, ciphertext)
            }
        }
        return amberSignerGateway.signEvent(eventJson, ownPubkey)
    }
}
