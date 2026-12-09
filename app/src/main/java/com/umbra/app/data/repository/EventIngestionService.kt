package com.umbra.app.data.repository

import com.umbra.app.data.db.mapper.toEntity
import com.umbra.app.data.db.mapper.toTagEntities
import com.umbra.app.domain.crypto.EventCrypto
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.replaceableKey
import com.umbra.app.domain.nip17.DmRelayList
import com.umbra.app.domain.nip51.extractRelayTagList
import com.umbra.app.domain.nip65.RelayListMetadata
import com.umbra.app.domain.nipb7.UserServerList
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.util.coroutines.runCatchingCancellable
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The one place every relay event is verified and stored: BIP-340 check, NIP-09 deletions,
 * relay/server/profile lists saved through [UserRepository], dedupe, the in-memory cache and the
 * signed-in user's archive.
 *
 * Its lifetime is the Nostr session, not a screen: `NostrSessionManager.start()` starts it and
 * `stop()` stops it (through `EventRepository.startIngestion()`/`stopIngestion()`). Relay events
 * arrive on a zero-replay `SharedFlow`, so anything emitted while nothing collects it is lost —
 * ingestion must therefore run whichever screen is open, including after a process-death restore
 * or a deep link that never shows the feed.
 *
 * Manually constructed by `EventRepositoryImpl` (one instance, on its scope), like
 * [EventIngestCache]. [events] re-publishes each newly ingested event for cosmetic consumers
 * (the feed's "stream is live" banner); dropping one there loses nothing.
 */
internal class EventIngestionService(
    private val scope: CoroutineScope,
    private val relayEvents: Flow<Pair<String, Event>>,
    private val ingestCache: EventIngestCache,
    private val userRepository: UserRepository,
    private val seenEventIds: MutableSet<String>,
    /** Validated, lowercased signed-in pubkey, or null when anonymous / signed out. */
    private val currentUserPubkey: () -> String?,
    /** A verified kind-10002 was stored; the repository updates routing for its author. */
    private val onRelayListIngested: (pubkeyLower: String, relayList: RelayListMetadata) -> Unit
) {
    private companion object {
        const val TAG = "UmbraEventIngest"
        // A burst (backfill, a history page, many relays answering at once) is queued, never
        // dropped: an event this pipeline misses is not seen again until a relay redelivers it.
        const val RELAY_EVENT_BUFFER = 10_000
        // Events from different relays verify and store in parallel, so a burst from one relay
        // cannot hold back an unrelated event a lookup is waiting on; bounded so a burst cannot
        // fan out without limit.
        const val EVENT_PROCESSING_CONCURRENCY = 8
        // Bound for verifiedEventIds.
        const val MAX_VERIFIED_IDS = 5000
    }

    private val logger = UmbraLog.tag(TAG)
    private val lifecycleLock = Any()
    private var job: Job? = null
    private val eventLogCounter = AtomicInteger(0)

    // Id + signature pairs whose Schnorr check passed: a redelivery skips that check (see
    // verify()). Only ever short-circuits the check itself, never a persistence decision.
    private val verifiedEventIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val _events = MutableSharedFlow<Event>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<Event> = _events.asSharedFlow()

    val isRunning: Boolean
        get() = synchronized(lifecycleLock) { job?.isActive == true }

    /** Idempotent: a second start while running does nothing. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(): Unit = synchronized(lifecycleLock) {
        if (job?.isActive == true) return
        job = scope.launch {
            relayEvents
                .buffer(capacity = RELAY_EVENT_BUFFER)
                .flatMapMerge(concurrency = EVENT_PROCESSING_CONCURRENCY) { (relayUrl, rawEvent) ->
                    flow { ingest(relayUrl, rawEvent)?.let { emit(it) } }
                }
                .collect { _events.tryEmit(it) }
        }
    }

    fun stop(): Unit = synchronized(lifecycleLock) {
        job?.cancel()
        job = null
    }

    /** BIP-340 check with the per-id memo; CPU-bound, so it runs on [Dispatchers.Default]. */
    suspend fun verify(event: Event): Boolean {
        // The memo stands for the signature check only: a relay can replay a known id and
        // signature over other content or another pubkey, so the id is always recomputed (a
        // cheap hash) before the memo is trusted.
        val memoKey = event.id + event.sig
        if (verifiedEventIds.contains(memoKey)) return EventCrypto.verifyEventId(event)
        val verified = withContext(Dispatchers.Default) { EventCrypto.verifyEvent(event) }
        if (verified) {
            verifiedEventIds.add(memoKey)
            if (verifiedEventIds.size > MAX_VERIFIED_IDS) {
                verifiedEventIds.clear()
                verifiedEventIds.add(memoKey)
            }
        }
        return verified
    }

    /** Returns the event when it was newly ingested into the cache, null otherwise. */
    private suspend fun ingest(relayUrl: String, rawEvent: Event): Event? {
        val event = ingestCache.normalizeIncomingEvent(rawEvent)

        if (!verify(event)) {
            if (event.kind == Event.KIND_RELAY_LIST_METADATA) {
                logger.d { "Dropped kind:10002 for pubkey=${event.pubkey.take(8)}...: failed verifyEvent" }
            }
            return null
        }

        if (event.kind == Event.KIND_EVENT_DELETION) {
            ingestCache.applyIncomingDeletion(event)
            if (currentUserPubkey() == event.pubkey.lowercase() && seenEventIds.add(event.id)) {
                ingestCache.scheduleInsert(event.toEntity(), event.toTagEntities())
            }
            return null
        }

        // A redelivery (every relay, every matching subscription) was saved the first time.
        if (event.id !in seenEventIds) saveListsAndProfile(event)

        if (!ingestCache.shouldPersistEvent(event)) return null

        // The same event arrives once per matching subscription and once per relay. add()
        // evicts the eldest id itself at capacity, so concurrent branches never race a clear.
        if (!seenEventIds.add(event.id)) {
            ingestCache.recordRelayForSeenEvent(event.id, relayUrl)
            return null
        }

        val ownPubkey = currentUserPubkey()
        val result = ingestCache.ingest(event, relayUrl, ownPubkey)
        ingestCache.cacheVerifiedRepostTarget(event, ownPubkey)
        ingestCache.scheduleInsert(event.toEntity(), event.toTagEntities(), event.replaceableKey())
        if (result.storedInMemoryCache) {
            ingestCache.enqueueSnapshotEvent(event)
            ingestCache.scheduleSnapshotEmit()
        }

        val loggedCount = eventLogCounter.incrementAndGet()
        if (loggedCount % 100 == 0) {
            logger.d { "Event stream active: +$loggedCount events (cache=${result.cacheSize})" }
        }
        return event
    }

    /**
     * Lists and profiles are saved here, not by whichever screen shows them, so they are stored
     * even when no screen that needs them is alive.
     */
    private suspend fun saveListsAndProfile(event: Event) {
        when (event.kind) {
            Event.KIND_RELAY_LIST_METADATA -> {
                val parsed = RelayListMetadata.fromEvent(event)
                runCatchingCancellable { userRepository.saveRelayList(parsed) }
                    .onSuccess {
                        logger.d {
                            "Saved kind:10002 for pubkey=${event.pubkey.take(8)}...: " +
                                "${parsed.writeRelays.size} write, ${parsed.readRelays.size} read, ${parsed.allRelays.size} unmarked"
                        }
                    }
                    .onFailure { e ->
                        logger.d { "Failed to save kind:10002 for pubkey=${event.pubkey.take(8)}...: ${scrubThrowableMessageForLogs(e)}" }
                    }
                onRelayListIngested(event.pubkey.lowercase(), parsed)
            }
            Event.KIND_DM_RELAY_LIST ->
                runCatchingCancellable { userRepository.saveDmRelayList(DmRelayList.fromEvent(event)) }
            Event.KIND_BLOSSOM_SERVER_LIST ->
                runCatchingCancellable { userRepository.saveServerList(UserServerList.fromEvent(event)) }
            // Search/index/private relay lists: the user's own become relay roles, anyone else's
            // widen relay discovery the way kind-10002 outboxes do.
            Event.KIND_SEARCH_RELAYS, Event.KIND_INDEX_RELAYS, Event.KIND_PRIVATE_RELAYS ->
                extractRelayTagList(event)?.let { runCatchingCancellable { userRepository.saveRelayTagList(it) } }
            Event.KIND_METADATA ->
                runCatchingCancellable {
                    userRepository.saveProfile(UserProfile.fromJSON(event.pubkey, event.content, event.createdAt, event.tags))
                }
        }
    }
}
