package com.umbra.app.ui.relay

import com.umbra.app.R
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.RelayUrlProblem
import com.umbra.app.domain.relay.newRelay
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.relay.relayUrlProblem
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.RelayRepository
import com.umbra.app.ui.common.UiMessage
import com.umbra.app.util.coroutines.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Why the inline add field refused a URL. */
enum class RelayAddError { INVALID_URL, DM_NEEDS_ENCRYPTED_TRANSPORT, ALREADY_LISTED, NOT_ALLOWED_ANONYMOUS }

/**
 * Edits the user's own relay lists for [RelayConfigViewModel] (manually constructed, sharing its
 * [state]). Every edit is stored as an unpublished change on the relay's row
 * ([Relay.pendingRoleEdits]) and takes effect for Umbra's own traffic at once; publishing is the
 * separate step [RelayListPublishingCoordinator] does. An anonymous session has no signer to
 * publish with, so its edits are stored as the published state directly.
 */
internal class RelayListEditCoordinator(
    private val relayRepository: RelayRepository,
    private val eventRepository: EventRepository,
    private val userPreferences: UserPreferences,
    private val state: MutableStateFlow<RelayConfigState>,
    private val scope: CoroutineScope
) {

    /** Puts the typed [rawUrl] on [role]'s list; returns why it can't, or null once queued. */
    fun addRelay(role: RelayRole, rawUrl: String): RelayAddError? {
        if (isAnonymousRestricted(role)) return RelayAddError.NOT_ALLOWED_ANONYMOUS
        when (relayUrlProblem(rawUrl, role)) {
            RelayUrlProblem.INVALID -> return RelayAddError.INVALID_URL
            RelayUrlProblem.DM_NEEDS_ENCRYPTED_TRANSPORT -> return RelayAddError.DM_NEEDS_ENCRYPTED_TRANSPORT
            null -> Unit
        }
        val url = normalizeRelayUrl(rawUrl)
        if (state.value.relays.any { it.url == url && it.isListed(role) }) return RelayAddError.ALREADY_LISTED
        setListed(url, role, listed = true)
        return null
    }

    /**
     * Puts [url] on [role]'s list or takes it off. Taking a published relay off keeps it visible
     * as removed until the list is published; setting a relay back to its published state (Undo)
     * clears the change.
     */
    fun setListed(url: String, role: RelayRole, listed: Boolean) {
        if (listed && isAnonymousRestricted(role)) {
            state.update { it.copy(errorMessage = anonymousRestrictionMessage(role)) }
            return
        }
        val anonymous = userPreferences.isAnonymousSession()
        edit(url) { current ->
            val base = current ?: newRelay(url)
            if (anonymous) base.withPublished(role, listed) else base.withListed(role, listed)
        }
    }

    /** The on/off switch of a discovered relay (the user's own relays have none). */
    fun setDiscoveredRelayEnabled(url: String, enabled: Boolean) {
        edit(url) { current -> current?.takeIf { !it.hasAnyAssignedRole() }?.copy(isEnabled = enabled) ?: current }
    }

    fun discardChanges() {
        scope.launch {
            runCatchingCancellable { relayRepository.discardPendingEdits() }
                .onFailure { e -> reportFailure(e) }
        }
    }

    /**
     * Applies [transform] to [url]'s row. A relay switched back on (auto-disabled for failing too
     * often, or a discovered relay put on a list) gets a fresh failure count, or it would trip the
     * limit again on its next failure.
     */
    private fun edit(url: String, transform: (Relay?) -> Relay?) {
        scope.launch {
            var switchedOn = false
            runCatchingCancellable {
                relayRepository.editRelayByUrl(url) { current ->
                    transform(current).also { updated ->
                        // The repository stores updated.normalized(), which is what decides isEnabled.
                        switchedOn = current?.isEnabled == false && updated?.normalized()?.isEnabled == true
                    }
                }
            }
                .onSuccess { if (switchedOn) eventRepository.resetRelayFailureCount(normalizeRelayUrl(url)) }
                .onFailure { e -> reportFailure(e) }
        }
    }

    private fun isAnonymousRestricted(role: RelayRole): Boolean =
        (role == RelayRole.INBOX || role == RelayRole.DM) && userPreferences.isAnonymousSession()

    private fun anonymousRestrictionMessage(role: RelayRole): UiMessage = UiMessage.Res(
        if (role == RelayRole.INBOX) R.string.error_inbox_anonymous_disabled else R.string.error_dm_anonymous_disabled
    )

    private fun reportFailure(e: Throwable) {
        state.update { it.copy(errorMessage = UiMessage.Res(R.string.error_update_relay, listOf(e.message ?: ""))) }
    }
}
