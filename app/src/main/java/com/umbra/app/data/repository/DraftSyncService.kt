@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.umbra.app.data.repository

import com.umbra.app.data.nostr.NostrClient
import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.EventFilter
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.nip37.DRAFT_WRAP_LIFETIME_SECONDS
import com.umbra.app.domain.nip37.DraftBody
import com.umbra.app.domain.nip37.DraftSync
import com.umbra.app.domain.nip37.EDITABLE_DRAFT_KINDS
import com.umbra.app.domain.nip37.draftEventJson
import com.umbra.app.domain.nip37.draftIdentifier
import com.umbra.app.domain.nip37.draftKind
import com.umbra.app.domain.nip37.isDeletedDraftWrap
import com.umbra.app.domain.nip37.parseDraftEvent
import com.umbra.app.domain.nip44.Nip44Gateway
import com.umbra.app.domain.nip55.AmberSignerGateway
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.repository.BlockedRelaysRepository
import com.umbra.app.domain.repository.DraftRepository
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.RelayRepository
import com.umbra.app.domain.usecase.parseSignedEvent
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "UmbraDraftSync"
private const val WRAP_READ_LIMIT = 500

/**
 * Session-scoped NIP-37 draft sync (NostrSessionManager starts and stops it). While a user is
 * signed in it keeps one pinned channel open on each of their private relays (kind 10013, blocked
 * relays left out) reading their own draft wraps; those relays get no other channel, and drafts go
 * to no other relay. Wraps the ingestion pipeline stores are decrypted and merged into the
 * drafts table (see mergeRemoteDraft); changed drafts are encrypted, signed and published back
 * when asked to ([requestSync]) and whenever a private relay connects, and a private relay that
 * connects is also sent the newest wrap of every draft, so relays that were offline catch up.
 *
 * Automatic work only takes the signer's silent path: a wrap the signer won't decrypt without
 * asking is counted in [lockedCount], and a draft it won't sign stays pending, until the user
 * runs [syncNow].
 */
@Singleton
class DraftSyncService @Inject constructor(
    private val eventRepository: EventRepository,
    private val relayRepository: RelayRepository,
    private val blockedRelays: BlockedRelaysRepository,
    private val nostrClient: NostrClient,
    private val userPreferences: UserPreferences,
    private val drafts: DraftRepository,
    private val signer: AmberSignerGateway,
    private val nip44: Nip44Gateway
) : DraftSync {
    private val logger = UmbraLog.tag(TAG)

    // Pushes outlive the screen that asked for them (the composer closing is the usual trigger).
    private val workScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pushLock = Mutex()
    private val pullLock = Mutex()

    private var job: Job? = null
    private var subscribedRelays: List<String> = emptyList()

    @Volatile
    private var owner: String? = null

    private val _privateRelays = MutableStateFlow<List<String>>(emptyList())
    override val privateRelays: StateFlow<List<String>> = _privateRelays.asStateFlow()

    // Wrap event id → wrap, for wraps the signer would not decrypt silently.
    private val lockedWraps = ConcurrentHashMap<String, Event>()
    private val _lockedCount = MutableStateFlow(0)
    override val lockedCount: StateFlow<Int> = _lockedCount.asStateFlow()

    // Wraps this device published: their echo from a relay is already accounted for.
    private val publishedWrapIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // Draft id → the newest wrap read or published this session (see replicateTo).
    private val knownWraps = ConcurrentHashMap<String, Event>()

    // Wraps that decrypted to something the composer can't edit; not worth decrypting again.
    private val unreadableWrapIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Idempotent: a second call while running does nothing. */
    @Synchronized
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        val owners = userPreferences.getPublicKeyFlow()
            .map { pubkey -> pubkey?.lowercase()?.takeIf { it.length == 64 && it != UserPreferences.ANONYMOUS_PUBKEY } }
            .distinctUntilChanged()
        job = scope.launch {
            launch {
                combine(owners, relayRepository.getAllRelays(), blockedRelays.blockedRelays) { owner, relays, blocked ->
                    owner to if (owner == null) {
                        emptyList()
                    } else {
                        relays.asSequence()
                            .filter { it.isListed(RelayRole.PRIVATE) }
                            .map { normalizeRelayUrl(it.url) }
                            .filterNot { it in blocked }
                            .distinct()
                            .sorted()
                            .toList()
                    }
                }
                    .distinctUntilChanged()
                    .collect { (owner, relays) -> applyRelays(owner, relays) }
            }
            launch {
                owners.flatMapLatest { owner ->
                    if (owner == null) {
                        emptyFlow()
                    } else {
                        eventRepository.observeEventsByPubkeyAndKind(owner, Event.KIND_DRAFT_WRAP, WRAP_READ_LIMIT)
                            .map { wraps -> owner to wraps }
                    }
                }.collect { (owner, wraps) -> pull(owner, wraps, interactive = false) }
            }
            launch {
                var wasOpen = emptySet<String>()
                combine(eventRepository.observeConnectedRelayUrls(), _privateRelays) { open, private ->
                    val openNormalized = open.mapTo(HashSet(), ::normalizeRelayUrl)
                    private.filter { it in openNormalized }.toSet()
                }
                    .distinctUntilChanged()
                    .collect { open ->
                        val opened = open - wasOpen
                        wasOpen = open
                        if (opened.isNotEmpty()) {
                            replicateTo(opened)
                            push(interactive = false)
                        }
                    }
            }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        subscribedRelays.forEach { eventRepository.clearChannel(NostrChannels.drafts(it)) }
        subscribedRelays = emptyList()
        owner = null
        _privateRelays.value = emptyList()
        lockedWraps.clear()
        _lockedCount.value = 0
        unreadableWrapIds.clear()
        knownWraps.clear()
    }

    override fun requestSync() {
        workScope.launch { push(interactive = false) }
    }

    override fun saveAndSync(ownerPubkey: String, id: String, body: DraftBody) {
        workScope.launch {
            drafts.saveDraft(ownerPubkey, id, body)
            push(interactive = false)
        }
    }

    override suspend fun syncNow(): Boolean {
        val owner = owner ?: return true
        pull(owner, lockedWraps.values.toList(), interactive = true)
        val pushed = push(interactive = true)
        return pushed && lockedWraps.isEmpty()
    }

    @Synchronized
    private fun applyRelays(owner: String?, relays: List<String>) {
        this.owner = owner
        _privateRelays.value = relays
        (subscribedRelays - relays.toSet()).forEach { eventRepository.clearChannel(NostrChannels.drafts(it)) }
        if (owner != null) {
            val filters = listOf(EventFilter(kinds = setOf(Event.KIND_DRAFT_WRAP), authors = setOf(owner)))
            // Re-sending an unchanged filter is a no-op (channel fingerprints), so every relay is
            // simply (re)pinned.
            relays.forEach { eventRepository.subscribeRelayChannel(NostrChannels.drafts(it), it, filters) }
        }
        subscribedRelays = relays
    }

    private suspend fun pull(owner: String, wraps: List<Event>, interactive: Boolean) = pullLock.withLock {
        if (!interactive) {
            // Wraps no longer stored (replaced by a newer one) need no unlocking.
            val stored = wraps.mapTo(HashSet()) { it.id }
            lockedWraps.keys.retainAll(stored)
        }
        for (wrap in wraps.sortedBy { it.createdAt }) {
            if (wrap.kind == Event.KIND_DRAFT_WRAP && wrap.pubkey.equals(owner, ignoreCase = true)) remember(wrap)
            try {
                applyWrap(owner, wrap, interactive)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w { "Draft wrap not applied: ${scrubThrowableMessageForLogs(e)}" }
            }
        }
        _lockedCount.value = lockedWraps.size
    }

    private suspend fun applyWrap(owner: String, wrap: Event, interactive: Boolean) {
        if (wrap.kind != Event.KIND_DRAFT_WRAP || !wrap.pubkey.equals(owner, ignoreCase = true)) return
        if (wrap.id in publishedWrapIds || wrap.id in unreadableWrapIds) return
        val id = wrap.draftIdentifier() ?: return
        val known = drafts.syncedAt(owner, id)
        if (known != null && wrap.createdAt <= known) {
            lockedWraps.remove(wrap.id)
            return
        }
        if (wrap.isDeletedDraftWrap) {
            drafts.applyRemote(owner, id, wrap.createdAt, null)
            return
        }
        if (wrap.draftKind()?.let { it !in EDITABLE_DRAFT_KINDS } == true) {
            unreadableWrapIds += wrap.id
            return
        }
        // A wrap already waiting for the user is only retried by syncNow.
        if (!interactive && lockedWraps.containsKey(wrap.id)) return
        val plaintext = if (interactive) {
            nip44.nip44Decrypt(wrap.content, owner, owner)
        } else {
            nip44.tryNip44DecryptInBackground(wrap.content, owner, owner)
        }
        if (plaintext == null) {
            lockedWraps[wrap.id] = wrap
            return
        }
        lockedWraps.remove(wrap.id)
        val body = parseDraftEvent(plaintext)
        if (body == null) {
            unreadableWrapIds += wrap.id
            return
        }
        drafts.applyRemote(owner, id, wrap.createdAt, body)
    }

    /** Publishes every pending draft; false when one is left (no open private relay, signer declined). */
    private suspend fun push(interactive: Boolean): Boolean = pushLock.withLock {
        val owner = owner ?: return@withLock true
        val relays = _privateRelays.value
        if (relays.isEmpty()) return@withLock true
        val pending = drafts.pendingDrafts(owner)
        if (pending.isEmpty()) return@withLock true
        if (relays.none(nostrClient::isConnected)) return@withLock false
        for (draft in pending) {
            val body = draft.body.takeUnless { draft.deleted }
            val wrap = publishWrap(owner, draft.id, draft.kind, body, relays, interactive) ?: return@withLock false
            val recorded = drafts.markSynced(owner, draft.id, wrap.createdAt, draft.updatedAt)
            // Deleted while its wrap was on the way: take the text back off the relays at once,
            // since nothing here remembers the draft any more.
            if (!recorded && body != null) {
                publishWrap(owner, draft.id, draft.kind, null, relays, interactive) ?: return@withLock false
            }
        }
        drafts.pendingDrafts(owner).isEmpty()
    }

    /**
     * Encrypts [body] (null: a blank deletion wrap), signs and publishes draft [id]'s wrap to the
     * private [relays] that are open. Null when the signer declines or no relay is open.
     */
    private suspend fun publishWrap(
        owner: String,
        id: String,
        kind: Int,
        body: DraftBody?,
        relays: List<String>,
        interactive: Boolean
    ): Event? {
        val now = System.currentTimeMillis() / 1000
        val content = if (body == null) {
            ""
        } else {
            val plaintext = draftEventJson(body, owner, now)
            (if (interactive) nip44.nip44Encrypt(plaintext, owner, owner) else nip44.tryNip44EncryptInBackground(plaintext, owner, owner))
                ?: return null
        }
        val unsigned = NostrEventBuilder.draftWrap(id, kind, content, now + DRAFT_WRAP_LIFETIME_SECONDS)
        val signedJson = (if (interactive) signer.signEvent(unsigned, owner) else signer.trySignEventInBackground(unsigned, owner))
            ?: return null
        val wrap = runCatching { parseSignedEvent(signedJson) }.getOrNull() ?: return null
        if (wrap.kind != Event.KIND_DRAFT_WRAP || !wrap.pubkey.equals(owner, ignoreCase = true) || wrap.sig.isBlank()) return null
        val open = relays.filter(nostrClient::isConnected)
        if (open.isEmpty()) return null
        publishedWrapIds += wrap.id
        remember(wrap)
        open.forEach { nostrClient.publishEvent(it, wrap) }
        return wrap
    }

    /** Keeps [wrap] as its draft's newest known wrap, for private relays that connect later. */
    private fun remember(wrap: Event) {
        val id = wrap.draftIdentifier() ?: return
        knownWraps.merge(id, wrap) { old, new -> if (new.createdAt >= old.createdAt) new else old }
    }

    /**
     * Private relays don't share events with each other, so one that was offline when a draft
     * changed would never get it: each private relay that connects is sent the newest known wrap
     * of every draft (a relay drops what it already has).
     */
    private fun replicateTo(relays: Set<String>) {
        val wraps = knownWraps.values.toList()
        relays.forEach { relay -> wraps.forEach { nostrClient.publishEvent(relay, it) } }
    }
}
