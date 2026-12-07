package com.umbra.app.ui.relay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.blockedRelayEdit
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.repository.BlockedRelaysRepository
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.usecase.DecryptOwnListItemsUseCase
import com.umbra.app.ui.common.InteractionActionsCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first

/**
 * Block and unblock on a relay's page and its details: the user's NIP-51 blocked relays
 * (kind 10006). A block goes into the list's encrypted private items, so nobody else can read which
 * relays the user blocks; lifting one takes the relay off both the public tags and the private
 * items. Both publish a new list through the signer, so read-only sessions only see the state.
 * The block takes effect once the signed list is stored (BlockedRelaysSync).
 */
@HiltViewModel
class BlockedRelaysViewModel @Inject constructor(
    blockedRelaysRepository: BlockedRelaysRepository,
    private val eventRepository: EventRepository,
    private val userPreferences: UserPreferences,
    private val decryptOwnListItems: DecryptOwnListItemsUseCase,
    coordinatorFactory: InteractionActionsCoordinator.Factory
) : ViewModel() {

    private val actions = coordinatorFactory.create(viewModelScope)

    /** Normalized URLs of the blocked relays. */
    val blocked: StateFlow<Set<String>> = blockedRelaysRepository.blockedRelays

    val canEdit: Boolean get() = actions.canSignEvents()

    private val _updateFailed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits when a block or unblock wasn't signed or couldn't be built; nothing changed. */
    val updateFailed: SharedFlow<Unit> = _updateFailed.asSharedFlow()

    /** Blocks [relayUrl], or lifts the block when [block] is false. */
    fun setBlocked(relayUrl: String, block: Boolean) {
        if (!actions.canSignEvents()) return
        if ((normalizeRelayUrl(relayUrl) in blocked.value) == block) return
        val owner = userPreferences.getPublicKey()?.lowercase() ?: return
        actions.requestSignAndPublish(
            buildEventJson = {
                val list = eventRepository.observeEventsByPubkeyAndKind(owner, Event.KIND_BLOCKED_RELAYS, 1).first().firstOrNull()
                val privateTags = decryptOwnListItems(list?.content.orEmpty(), interactive = true)
                actions.buildListEdit(
                    Event.KIND_BLOCKED_RELAYS,
                    blockedRelayEdit(list, privateTags, relayUrl, block),
                    fallbackValues = emptySet(),
                    // A block always goes in the private part, and fails rather than overwrite
                    // private items it can't read. An unblock with unreadable private items still
                    // takes the relay off the public tags, leaving the private part as it was.
                    privately = block || privateTags != null
                )
            },
            currentUserHex = owner,
            onRejected = { _updateFailed.tryEmit(Unit) }
        )
    }
}
