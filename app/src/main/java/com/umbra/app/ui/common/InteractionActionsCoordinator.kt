package com.umbra.app.ui.common

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip55.AmberSignerGateway
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.repository.ContactListRepository
import com.umbra.app.domain.repository.MuteListRepository
import com.umbra.app.domain.repository.PinListRepository
import com.umbra.app.domain.usecase.BuildEventShareUrlUseCase
import com.umbra.app.domain.usecase.BuildOwnListEditUseCase
import com.umbra.app.domain.nip51.ListEdit
import com.umbra.app.domain.nip51.MuteItem
import com.umbra.app.domain.usecase.DeleteNoteUseCase
import com.umbra.app.domain.usecase.PublishSignedEventUseCase
import com.umbra.app.domain.usecase.RemoveDeletedNoteFromCacheUseCase
import com.umbra.app.domain.util.JsonUtils
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shared sign/publish/repository-mutation primitives for the interaction-action methods
 * (like, repost, mute, pin, delete, share, get-JSON) that both FeedViewModel and ProfileViewModel
 * otherwise hand-maintain as near-duplicates. Each ViewModel manually constructs and owns its own
 * instance of this class (never a singleton, never Hilt-injected).
 *
 * This class deliberately centralizes ONLY the plumbing that is genuinely identical between the
 * two callers: the Amber sign-then-publish round trip, mute list edits, the pin repository calls, and
 * JSON/share-URL formatting. It never calls `canSignWithAmber()` itself — the two callers show
 * different error messages (or none at all) when a write is blocked, so that guard and its
 * UI-state side effect stay on each caller's own wrapper method, one guard per call path. It also
 * never decides WHEN to mutate relative to a sign confirmation — every mutation this class
 * performs, for every caller, commits only after Amber confirms the signature; there is no
 * optimistic-apply-then-rollback path anywhere in this coordinator.
 */
class InteractionActionsCoordinator(
    private val userPreferences: UserPreferences,
    private val muteListRepository: MuteListRepository,
    private val contactListRepository: ContactListRepository,
    private val pinListRepository: PinListRepository,
    private val amberSignerGateway: AmberSignerGateway,
    private val publishSignedEventUseCase: PublishSignedEventUseCase,
    private val deleteNoteUseCase: DeleteNoteUseCase,
    private val removeDeletedNoteFromCacheUseCase: RemoveDeletedNoteFromCacheUseCase,
    private val buildEventShareUrlUseCase: BuildEventShareUrlUseCase,
    private val buildOwnListEdit: BuildOwnListEditUseCase,
    private val scope: CoroutineScope
) {
    private val logger = UmbraLog.tag("InteractionActionsCoordinator")

    /**
     * Injectable so a ViewModel asks for one dependency instead of repeating the coordinator's
     * nine, then binds it to its own scope with [create].
     */
    class Factory @Inject constructor(
        private val userPreferences: UserPreferences,
        private val muteListRepository: MuteListRepository,
        private val contactListRepository: ContactListRepository,
        private val pinListRepository: PinListRepository,
        private val amberSignerGateway: AmberSignerGateway,
        private val publishSignedEventUseCase: PublishSignedEventUseCase,
        private val deleteNoteUseCase: DeleteNoteUseCase,
        private val removeDeletedNoteFromCacheUseCase: RemoveDeletedNoteFromCacheUseCase,
        private val buildEventShareUrlUseCase: BuildEventShareUrlUseCase,
        private val buildOwnListEdit: BuildOwnListEditUseCase
    ) {
        fun create(scope: CoroutineScope) = InteractionActionsCoordinator(
            userPreferences, muteListRepository, contactListRepository, pinListRepository, amberSignerGateway,
            publishSignedEventUseCase, deleteNoteUseCase, removeDeletedNoteFromCacheUseCase,
            buildEventShareUrlUseCase, buildOwnListEdit, scope
        )
    }

    /**
     * The next version of one of the user's lists as an edit of their latest published one — see
     * BuildOwnListEditUseCase for why other clients' tags and private content must survive.
     */
    suspend fun buildListEdit(
        kind: Int,
        edit: ListEdit,
        fallbackValues: Set<String>,
        privately: Boolean = false,
        identifier: String? = null,
        newTitle: String? = null
    ): String = buildOwnListEdit(kind, edit, fallbackValues, privately, identifier, newTitle)

    fun canSignEvents(): Boolean = userPreferences.canSignWithAmber()

    fun getEventJson(event: Event): String =
        JsonUtils.PrettyJson.encodeToString(Event.serializer(), event)

    suspend fun buildShareUrl(eventId: String): String = buildEventShareUrlUseCase(eventId)

    /**
     * Signs [eventJson] via Amber, then either runs [onSigned] (an optimistic UI-state update
     * meant to be committed only once the signature is actually confirmed) followed by publishing
     * the result, or runs [onRejected] on a null/failed sign. Fire-and-forget: launches its own
     * coroutine on [scope] rather than suspending the caller.
     *
     * Delegates to the [buildEventJson] overload below with an eager (already-fixed) event, so a
     * caller whose event content cannot go stale during the Amber wait (e.g. [deleteEvent]'s
     * delete-request JSON, which targets a fixed event id regardless of timing) never pays for the
     * lazy-rebuild machinery it doesn't need.
     */
    fun requestSignAndPublish(
        eventJson: String,
        currentUserHex: String?,
        onSigned: suspend () -> Unit = {},
        onRejected: suspend () -> Unit = {}
    ) = requestSignAndPublish(buildEventJson = { eventJson }, currentUserHex, onSigned, onRejected)

    /**
     * Same Amber sign-then-publish round trip as the [eventJson] overload above, except
     * [buildEventJson] is invoked lazily, right before signing rather than by the caller ahead of
     * time. Use this for any event whose content is derived from a caller-owned list/set that
     * could itself change while Amber's approval prompt is pending (an unbounded wait): rebuilding
     * from the live list at sign time — instead of a snapshot taken before the wait started — keeps
     * two overlapping same-kind actions (e.g. muting two different users back to back) from
     * silently reverting each other's already-published change on relays.
     */
    fun requestSignAndPublish(
        buildEventJson: suspend () -> String,
        currentUserHex: String?,
        onSigned: suspend () -> Unit = {},
        onRejected: suspend () -> Unit = {}
    ) {
        scope.launch {
            val signedEvent = try {
                amberSignerGateway.signEvent(buildEventJson(), currentUserHex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e(e) { "Error requesting signed event: ${scrubThrowableMessageForLogs(e)}" }
                null
            }
            if (signedEvent != null) {
                onSigned()
                publishSignedEvent(signedEvent)
            } else {
                onRejected()
            }
        }
    }

    /**
     * Broadcasts [signedEventJson] to relays. [onFailure] lets each caller apply its own
     * error-message side effect (or none) on a publish failure.
     */
    fun publishSignedEvent(signedEventJson: String, onFailure: suspend (Throwable) -> Unit = {}) {
        scope.launch {
            publishSignedEventUseCase(signedEventJson).onFailure { e ->
                logger.e(e) { "Error publishing event: ${scrubThrowableMessageForLogs(e)}" }
                onFailure(e)
            }
        }
    }

    /**
     * Mutes [value] (a person, hashtag, word or thread) or takes it off the user's NIP-51 mute
     * list. New mutes go into the list's encrypted private part when the user keeps mutes private;
     * an unmute takes the item off both parts. The list is rebuilt at sign time from the latest
     * published version, so mutes from other clients and back-to-back edits all survive.
     */
    fun editMuteList(kind: MuteItem.Kind, value: String, mute: Boolean, onSigned: suspend () -> Unit = {}) {
        val owner = userPreferences.getPublicKey()?.takeIf { it.length == 64 }?.lowercase() ?: return
        val privately = mute && userPreferences.getPrivateMutesFlow().value
        requestSignAndPublish(
            buildEventJson = {
                val publicValues = muteListRepository.getMuteList(owner).first()?.items.orEmpty()
                    .filter { it.kind == kind && !it.isPrivate }
                    .mapTo(HashSet()) { it.value }
                buildListEdit(
                    Event.KIND_MUTED_USERS,
                    if (mute) ListEdit(kind.tagName, add = setOf(value)) else ListEdit(kind.tagName, remove = setOf(value)),
                    fallbackValues = publicValues,
                    privately = privately
                )
            },
            currentUserHex = owner,
            onSigned = onSigned
        )
    }

    /**
     * Follows [pubkey] or unfollows them on the user's kind-3 contact list, rebuilt at sign time
     * from the latest published version like [editMuteList]. The cached list changes only once the
     * signer confirms; [onDone] gets whether that local commit worked, [onRejected] a refused sign.
     */
    fun editContactList(
        pubkey: String,
        follow: Boolean,
        onDone: suspend (Result<Unit>) -> Unit = {},
        onRejected: suspend () -> Unit = {}
    ) {
        val owner = userPreferences.getPublicKey()?.takeIf { it.length == 64 }?.lowercase()
        val target = pubkey.lowercase()
        if (owner == null || target == owner) {
            // Nothing to sign; still settle the caller's in-flight state.
            scope.launch { onRejected() }
            return
        }
        requestSignAndPublish(
            buildEventJson = {
                buildListEdit(
                    Event.KIND_CONTACT_LIST,
                    if (follow) ListEdit("p", add = setOf(target)) else ListEdit("p", remove = setOf(target)),
                    fallbackValues = contactListRepository.getCurrentFollowedPubkeys()
                )
            },
            currentUserHex = owner,
            onSigned = {
                onDone(if (follow) contactListRepository.follow(target) else contactListRepository.unfollow(target))
            },
            onRejected = onRejected
        )
    }

    suspend fun applyPinChange(eventId: String, pin: Boolean): Result<Unit> =
        if (pin) pinListRepository.pin(eventId) else pinListRepository.unpin(eventId)

    /**
     * Orchestrates a NIP-09 delete: builds the delete request and fires the sign-and-publish round
     * trip, running both [onDeleteConfirmed] (the caller's visible-state removal) and the local
     * cache/archive removal only once Amber has actually confirmed the signature — from inside
     * [requestSignAndPublish]'s `onSigned` callback, before the signed event is published.
     * [onCacheRemoveFailure] fires if that cache/archive removal itself fails. A rejected or failed
     * sign runs neither: nothing is applied ahead of confirmation, so there is nothing to roll
     * back. Neither current caller gates this on `canSignWithAmber()`; this primitive does not add
     * one.
     */
    fun deleteEvent(
        event: Event,
        currentUserHex: String,
        onDeleteConfirmed: () -> Unit = {},
        onCacheRemoveFailure: () -> Unit = {}
    ) {
        val eventJson = deleteNoteUseCase(event, currentUserHex).getOrElse { return }
        requestSignAndPublish(
            eventJson,
            currentUserHex,
            onSigned = {
                onDeleteConfirmed()
                removeDeletedNoteFromCacheUseCase(event.id).onFailure { onCacheRemoveFailure() }
            }
        )
    }
}
