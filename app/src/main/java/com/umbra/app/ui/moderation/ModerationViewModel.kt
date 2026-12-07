package com.umbra.app.ui.moderation

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.R
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.nip51.MuteItem
import com.umbra.app.domain.nip51.threadMuteId
import com.umbra.app.domain.nip56.ReportTarget
import com.umbra.app.domain.nip56.ReportType
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.repository.ContactListRepository
import com.umbra.app.domain.usecase.ObserveHomeFeedFilterUseCase
import com.umbra.app.ui.common.InteractionActionsCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn

/**
 * The note and profile menus' shared actions — follow or unfollow an author, mute a thread,
 * report a note or a person (NIP-56) — as one app-wide instance behind [LocalModeration], so every
 * screen's notes offer them without each ViewModel wiring its own copy.
 *
 * Every action is the user's own, published through their signer: a thread mute is an `e` tag on
 * their NIP-51 mute list (editable and removable from the mute list screen like any other mute),
 * and a report is a public kind-1984 event that only goes to their own write relays.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ModerationViewModel @Inject constructor(
    private val userPreferences: UserPreferences,
    contactListRepository: ContactListRepository,
    observeHomeFeedFilter: ObserveHomeFeedFilterUseCase,
    coordinatorFactory: InteractionActionsCoordinator.Factory
) : ViewModel() {

    private val actions = coordinatorFactory.create(viewModelScope)

    private val owner = userPreferences.getPublicKeyFlow()
        .map { key -> key?.takeIf { it.length == 64 && userPreferences.canSignWithAmber() }?.lowercase() }
        .distinctUntilChanged()

    /** Whether the session can sign, following sign-in and logout. */
    val canModerate: StateFlow<Boolean> = owner.map { it != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, actions.canSignEvents())

    /** Who the user follows, lowercase. Eager: the note menu reads it synchronously for its label. */
    val followedPubkeys: StateFlow<Set<String>> = owner
        .flatMapLatest { owner ->
            if (owner == null) {
                flowOf(emptySet())
            } else {
                contactListRepository.getContactList(owner).map { list ->
                    list?.followedPubkeys.orEmpty().mapTo(HashSet()) { it.lowercase() }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** The Home filter's Hide NSFW, which veils #nsfw notes on every surface ([LocalVeilNsfw]). */
    val veilNsfw: StateFlow<Boolean> = observeHomeFeedFilter()
        .map { it.hideNsfw }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _reportTarget = MutableStateFlow<ReportTarget?>(null)

    /** What the report sheet is open for, or null when it is closed. */
    val reportTarget: StateFlow<ReportTarget?> = _reportTarget.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)

    /** One-off confirmations and errors, as string resources, for a toast. */
    val messages: Flow<Int> = _messages.receiveAsFlow()

    fun isFollowing(pubkey: String): Boolean = pubkey.lowercase() in followedPubkeys.value

    fun toggleFollow(pubkey: String) {
        if (!actions.canSignEvents()) return
        actions.editContactList(pubkey, follow = !isFollowing(pubkey), onDone = { result ->
            if (result.isFailure) send(R.string.error_follow_action_failed)
        })
    }

    /** Hides [event]'s whole conversation: its thread root goes on the mute list as an `e` tag. */
    fun muteThread(event: Event) {
        if (!actions.canSignEvents()) return
        actions.editMuteList(MuteItem.Kind.THREAD, event.threadMuteId(), mute = true, onSigned = {
            send(R.string.thread_muted_toast)
        })
    }

    fun openReport(target: ReportTarget) {
        if (actions.canSignEvents()) _reportTarget.value = target
    }

    fun closeReport() {
        _reportTarget.value = null
    }

    /** Signs and publishes a report of the open target; [comment] is the user's optional reason. */
    fun submitReport(type: ReportType, comment: String) {
        val target = _reportTarget.value ?: return
        _reportTarget.value = null
        if (type !in target.types) return
        actions.requestSignAndPublish(
            eventJson = NostrEventBuilder.report(target, type, comment),
            currentUserHex = userPreferences.getPublicKey(),
            onSigned = { send(R.string.report_sent_toast) }
        )
    }

    private fun send(@StringRes message: Int) {
        _messages.trySend(message)
    }
}
