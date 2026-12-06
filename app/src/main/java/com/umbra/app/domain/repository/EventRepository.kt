package com.umbra.app.domain.repository

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.EventFilter
import com.umbra.app.domain.feed.FeedFilter
import com.umbra.app.domain.feed.FeedTimeline
import com.umbra.app.domain.nip45.RelayCountResult
import com.umbra.app.domain.model.EngagementCounts
import com.umbra.app.domain.model.EventCacheStats
import com.umbra.app.domain.model.FeedNotesResult
import com.umbra.app.domain.model.NoteView
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayIssue
import com.umbra.app.domain.relay.RelayRequestInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import com.umbra.app.domain.engagement.NoteEngagers
import com.umbra.app.domain.engagement.OwnEngagement

/**
 * Repository for managing Nostr events
 * Handles fetching events from relays, caching, and filtering
 */
interface EventRepository {
    /**
     * Marks an author as priority for persistence. Events from pinned authors bypass
     * feed-only persistence exclusions so profile backfill works even in curated feeds.
     */
    fun pinProfileAuthorForPersistence(pubkey: String)

    /**
     * Removes a previously pinned author for persistence bypass.
     */
    fun unpinProfileAuthorForPersistence(pubkey: String)

    /**
     * Records that content from [pubkey] was fetched/viewed (quoted note author, thread author,
     * mentioned profile, viewed profile screen) — not necessarily a followed author. Feeds a
     * bounded, most-recently-used set purely for dedup: returns true the first time this pubkey
     * is recorded (not yet evicted from the bounded set), so callers (see
     * TrackReferencedAuthorUseCase) know not to re-request hydration for a pubkey they've already
     * asked about this session. Default is a no-op (returns false); only the real repository
     * implementation tracks anything — test doubles don't need to change.
     */
    fun noteReferencedAuthor(pubkey: String): Boolean = false

    /**
     * True once [pubkey]'s NIP-65 relay list has been fetched and folded into the current
     * session's precise relay routing (see EventRepositoryImpl's `authorsWithKnownOutbox`) — i.e.
     * this author's notes are being requested from their real write relays, not just an unscoped
     * broadcast REQ. Callers use this to decide whether an author still needs their outbox
     * relay-list discovery accelerated (see FeedViewModel's outbox-sweep acceleration). Default is
     * `false`; only the real repository implementation tracks anything — test doubles don't need
     * to change.
     */
    fun isAuthorOutboxKnown(pubkey: String): Boolean = false

    /**
     * Clears all data from both databases (public and encrypted).
     */
    suspend fun clearAllData()

    /**
     * Clears [pubkey]'s durable backfill-progress watermarks (see BackfillAnchorStore) — called on
     * logout so this account's leftover bookkeeping doesn't linger past when the user asked
     * everything to be wiped.
     */
    fun clearBackfillAnchors(pubkey: String)

    /**
     * Activate user session: stores pubkey + feed config and applies all standard
     * subscription channels (feed, metadata, notifications, self-profile) to every
     * currently connected relay. Also called automatically for new relays on connect.
     */
    /**
     * @param authors When non-empty (i.e. [feedFilter] is scoped to follows), the feed-notes
     * relay subscription requests only these authors instead of an unscoped firehose. When
     * [feedFilter] has requiredHashtags (a hashtag feed source), it asks for those hashtags instead.
     */
    fun activateUserSession(pubkey: String?, feedFilter: FeedFilter, authors: Set<String> = emptySet())

    /**
     * Hashtags the signed-in user follows (NIP-51 interests). While the feed is scoped to
     * follows, the feed-notes subscription also asks for notes carrying one of them.
     */
    fun setFollowedHashtags(hashtags: Set<String>)

    /**
     * Set a stable namespace for REQ subscription IDs (e.g. per logged user session).
     */
    fun setSubscriptionNamespace(namespace: String)

    /**
     * Starts verifying and storing every event relays deliver (signature check, NIP-09
     * deletions, relay/server/profile lists, cache, the signed-in user's archive). Session
     * lifetime: the session controller starts it with the session, so it runs whichever screen is
     * open. Idempotent.
     */
    fun startIngestion()

    /** Stops ingestion; events relays deliver afterwards are not processed. Idempotent. */
    fun stopIngestion()

    /**
     * Each event newly ingested while ingestion runs. Hot, no replay, and lossy under a burst:
     * only for cosmetic signals such as "the stream is live". Collecting it is never needed for
     * an event to be stored.
     */
    val ingestedEvents: Flow<Event>

    /**
     * Subscribe/update a dedicated channel (separate REQ namespace) across connected relays.
     */
    fun subscribeChannel(channelId: String, filters: List<EventFilter>)

    /**
     * [subscribeChannel], but sent to [relayUrl] only, its history pages ([loadOlderEvents])
     * included. A relay outside the connected set is dialed over Tor for as long as the channel is
     * open, read-only: no other channel goes to it, nothing is published there, and it never joins
     * the user's relay list. [clearChannel] closes that temporary connection again.
     */
    fun subscribeRelayChannel(channelId: String, relayUrl: String, filters: List<EventFilter>) =
        subscribeChannel(channelId, filters)

    /**
     * Cached events of [kinds] that [relayUrl] has delivered, newest first. Updates when the relay
     * delivers an event, including one already cached from another relay.
     */
    fun observeEventsSeenOn(relayUrl: String, kinds: Set<Int>, limit: Int = 300): Flow<List<Event>> =
        kotlinx.coroutines.flow.flowOf(emptyList())

    /**
     * Sets (or, with an empty list, clears) extra filters layered on top of [channelId]'s own
     * base filters from [subscribeChannel] — both are sent together as one subscription (NIP-01:
     * multiple filters per REQ, still one subscription slot) rather than as two separate channels.
     * For a caller whose filters change independently of and more often than the channel's base
     * (e.g. FEED_NOTES' base is the followed-authors note filter, its overlay is the
     * currently-visible notes' engagement filter, which churns on scroll) — updating either one
     * always sends the other's latest value too, they don't clobber each other. A no-op if
     * [channelId] has no base filters yet.
     */
    fun setChannelOverlay(channelId: String, overlayFilters: List<EventFilter>)

    /**
     * Close a dedicated channel (and any overlay set on it) on all connected relays.
     */
    fun clearChannel(channelId: String)

    /**
     * Re-sends every active channel's filters as a fresh REQ to [relayUrl]. Used after a
     * NIP-42 AUTH challenge succeeds so the original subscriptions (which the relay may have
     * required auth for) are replayed instead of left dropped for that relay.
     */
    fun reapplyChannelsToRelay(relayUrl: String)

    /**
     * Pull-to-refresh for a live channel: re-sends [channelId]'s current subscription to every
     * connected relay right away, even when its filters are unchanged (the REQ reuses the open
     * subscription's id, which replaces it). Where the channel keeps a per-relay `since` watermark
     * (the home feed, inbox and outbox), a relay is only asked for what arrived after it last
     * reported being caught up. Suspends until the first refreshed relay answers with EOSE, or
     * [timeoutMs] passes, or at once when no relay could be asked. Events arrive through the same
     * flows as the live subscription; later relays keep answering after this returns.
     */
    suspend fun refreshChannel(channelId: String, timeoutMs: Long)

    /**
     * Suspends until every relay currently subscribed to [channelId] has sent EOSE (NIP-01: end
     * of stored events — the relay has nothing more to backfill for this REQ), or [timeoutMs]
     * elapses, whichever comes first. Used to close ephemeral/one-shot channels (history pages,
     * profile hydration) as soon as every relay is done rather than always waiting out a fixed
     * delay. Returns immediately if the channel currently has no active relay subscriptions.
     */
    suspend fun awaitChannelEoseOrTimeout(channelId: String, timeoutMs: Long)

    /**
     * Load a page of events older than [untilTimestamp] for the given channel.
     * Events arrive via the same [getCachedEvents] flow. The temporary subscription
     * closes automatically after a timeout.
    */
    fun loadOlderEvents(
        channelId: String,
        untilTimestamp: Long,
        windowSeconds: Long = 7 * 24 * 60 * 60L,
        limit: Int = 200
    )

    /**
     * Re-requests [channelId]'s base filter for the explicit `[sinceTimestamp, untilTimestamp]`
     * window against whatever relays are *currently* connected — unlike [loadOlderEvents], this
     * never clamps the window to what's already cached for the channel's author. Use this when a
     * window was already fetched once but against a *different* relay set than is connected now
     * (e.g. the user's real NIP-65 relay list replacing bootstrap defaults) — a newly-added relay
     * can hold events in that window the old set never had (public relays prune/lose history; a
     * private relay may keep everything), so "we already have the oldest event we're going to get
     * for this window" no longer holds. Events arrive via the same [getCachedEvents] flow. The
     * temporary subscription closes automatically after a timeout.
     */
    fun resyncRecentHistory(
        channelId: String,
        sinceTimestamp: Long,
        untilTimestamp: Long,
        limit: Int = 200
    )

    /**
     * Returns the oldest cached note timestamp for a specific author.
     */
    suspend fun getOldestAuthorNoteTimestamp(pubkey: String): Long?

    /**
     * Returns the oldest cached note timestamp for events that reference the user (INBOX_NOTES).
     */
    suspend fun getOldestInboxNoteTimestamp(pubkey: String): Long?

    /**
     * Returns the oldest cached reaction timestamp for events that reference the user (part of INBOX_NOTES' interactions filter).
     */
    suspend fun getOldestInboxReactionTimestamp(pubkey: String): Long?

    /**
     * Get cached events
     * @return Flow of cached events
     */
    fun getCachedEvents(): Flow<List<Event>>

    /**
     * Observe latest persisted events directly from Room.
     */
    fun observeRecentEvents(limit: Int = 2000): Flow<List<Event>>

    /**
     * Get one event from local cache storage by id.
     */
    suspend fun getEventById(id: String): Event?

    /**
     * Relay(s) known to have delivered [eventId] to the in-memory cache, if any — empty if the
     * event was never cached (e.g. it's the signed-in user's own event, persisted to Room instead)
     * or has since been evicted. Transport provenance only, not a Nostr protocol property.
     */
    suspend fun getEventRelays(eventId: String): Set<String>

    /**
     * Reactions, replies, reposts and zapped sats known for each of [targetIds], counted with the
     * same rule ([com.umbra.app.domain.model.engagementLinksOf]) the feed uses. Ids with nothing
     * known are absent. The default is empty so test doubles needn't implement it.
     */
    suspend fun getEngagementCounts(targetIds: Collection<String>): Map<String, EngagementCounts> = emptyMap()

    /**
     * Fires when [getEngagementCounts] would answer differently although no event arrived — a
     * zap recipient's receipt signer was just verified, so their zaps start counting.
     */
    fun observeEngagementChanges(): Flow<Unit> = emptyFlow()

    /**
     * Who reacted to, reposted and zapped [noteId], from what is already cached (the user's own
     * reactions and reposts included), updating as more arrives and as zap trust is learned. Only
     * reads: the caller opens the REQ ([com.umbra.app.domain.engagement.engagerFilters]).
     */
    fun observeNoteEngagers(noteId: String): Flow<NoteEngagers> = flowOf(NoteEngagers())

    /** The notes the signed-in user has reacted to, reposted or zapped (see [OwnEngagement]). */
    fun observeOwnEngagement(): Flow<OwnEngagement> = flowOf(OwnEngagement())

    /**
     * Like [getEventById], but falls back to a one-shot relay lookup (a short-lived REQ for
     * exactly this id) when the event isn't already cached locally — fixes the common case of
     * opening a note/mention/notification reference that has scrolled out of the in-memory
     * cache. [timeoutMs] bounds how long the relay round-trip is allowed to take against relays
     * we're already connected to.
     *
     * [relayHints] are NIP-19 relay hints (a nevent1's TLV type 1) that came with the reference,
     * if any — the whole reason a nevent/nprofile carries them over a bare note/npub is to tell a
     * client where to find an entity it doesn't already have. When present, [connectToRelayHints]
     * dials them directly and the effective wait is extended to give a fresh Tor connection to an
     * unfamiliar relay realistic time to complete — a bare [timeoutMs] (sized for already-
     * connected relays) would almost always lose that race otherwise. The default implementation
     * here is cache-only (no network) — only the real repository implementation performs the
     * relay fallback; test doubles don't need to change.
     */
    suspend fun fetchEventById(id: String, timeoutMs: Long = 5000L, relayHints: List<String> = emptyList()): Event? = getEventById(id)

    /**
     * Best-effort, immediate connect to [relayUrls] — bypasses the normal session-level relay-set
     * reconcile (debounced, see NostrSessionManager.RELAY_SET_DEBOUNCE_MS) so a relay hint has a
     * realistic chance of being reachable before a bounded wait (e.g. [fetchEventById]'s
     * [relayHints]) times out. Does not persist [relayUrls] into the configured relay list itself
     * — callers that want that (so the hint keeps helping after this call's wait ends) should also
     * call UserRepository.discoverRelayHints. No-op default; only the real repository
     * implementation has a websocket client to dial with.
     */
    fun connectToRelayHints(relayUrls: List<String>) {}

    /**
     * Records [relayUrls] as relays *seen hinted* for [pubkey] (a NIP-19 nprofile1/nevent1's TLV
     * relay hints, wherever this pubkey turned up as an author/mention) — routing data, not a
     * connection action (see [connectToRelayHints] for that). Fallback outbox-routing tier: when a
     * followed author's own declared kind:10002 outbox isn't known yet, a relay we've *seen* them
     * hinted at is still real routing signal — better than treating them as fully unscoped. See
     * [computeAuthorsPerRelay]'s `hintRelaysFor` param, which this feeds. No-op default; only the
     * real repository implementation keeps this cache.
     */
    fun recordRelayHint(pubkey: String, relayUrls: List<String>) {}

    /**
     * Reads back whatever [recordRelayHint] has accumulated for [pubkey] so far — the read side of
     * that cache, for callers that want to dial a pubkey's hinted relays directly (e.g. backfilling
     * an open profile screen whose declared kind:10002 outbox isn't known yet) rather than only
     * having it consulted internally by [computeAuthorsPerRelay]'s routing. No-op default (empty);
     * only the real repository implementation keeps this cache.
     */
    fun getRelayHints(pubkey: String): List<String> = emptyList()

    /**
     * Resolve latest replaceable/parameterized replaceable event by coordinate.
     */
    suspend fun getLatestAddressableEvent(kind: Int, pubkey: String, identifier: String): Event?

    /**
     * [getLatestAddressableEvent], falling back to a bounded relay lookup of the coordinate
     * (dialing [relayHints] first) when nothing is cached — another user's addressable event
     * (an article, a list) only ever exists in memory once something fetched it. Default: the
     * cache-only lookup.
     */
    suspend fun fetchAddressableEvent(
        kind: Int,
        pubkey: String,
        identifier: String,
        relayHints: List<String> = emptyList(),
        timeoutMs: Long = 8_000L
    ): Event? = getLatestAddressableEvent(kind, pubkey, identifier)

    /**
     * Get multiple events from local cache storage by ids.
     */
    suspend fun getEventsByIds(ids: List<String>): List<Event>

    /**
     * Get locally persisted events that reference any of the given event ids via #e tags.
     */
    suspend fun getEventsReferencingIds(targetIds: List<String>): List<Event>

    /**
     * Observe events by author and kind from local cache storage.
     */
    fun observeEventsByPubkeyAndKind(pubkey: String, kind: Int, limit: Int = 100): Flow<List<Event>>

    /**
     * Events by others that `p`-tag [pubkey] (mentions, replies, reactions, reposts, zap
     * receipts), newest first — what the inbox subscription has delivered so far.
     */
    fun observeInbox(pubkey: String, limit: Int = 400): Flow<List<Event>> = kotlinx.coroutines.flow.flowOf(emptyList())

    /** Cached events of [kinds] carrying tag [tagName] = [value] (case-insensitive), newest first. */
    fun observeEventsWithTag(tagName: String, value: String, kinds: Set<Int>, limit: Int = 300): Flow<List<Event>> =
        kotlinx.coroutines.flow.flowOf(emptyList())

    /**
     * Observe total amount of events by author and kind from local cache storage.
     */
    fun observeCountEventsByPubkeyAndKind(pubkey: String, kind: Int): Flow<Int>

    /**
     * Clear event cache
     */
    suspend fun clearCache()

    /**
     * Snapshot of the in-memory (non-persisted) event cache's current occupancy. Default returns
     * an empty/zero stat pair; only the real repository implementation has anything to report.
     */
    suspend fun getInMemoryCacheStats(): EventCacheStats = EventCacheStats(size = 0, maxSize = 0)

    /**
     * Shrinks the in-memory event cache under real OS memory pressure (see
     * `UmbraApp.onTrimMemory`) without lowering its normal ceiling — the cache is free to grow
     * back afterward via ordinary ingestion. [aggressive] selects a deeper trim for
     * `TRIM_MEMORY_BACKGROUND`+ versus a lighter one for `TRIM_MEMORY_UI_HIDDEN`. Default is a
     * no-op; only the real repository implementation has a cache to trim.
     */
    suspend fun trimMemory(aggressive: Boolean) {}

    suspend fun deleteEvent(eventId: String)

    /**
     * Connect to all enabled relays
     */
    suspend fun connectToEnabledRelays(relays: List<Relay>): Result<Unit>

    /**
     * Disconnect from all relays
     */
    fun disconnectFromAll()

    /**
     * Publish an event to relays — the author's own outbox plus, for a reply/mention, the
     * inbox relays of every addressed pubkey (see NIP-65 outbox model).
     * @param event The event to publish
     * @return the set of relay URLs the event was actually sent to
     */
    suspend fun publishEvent(event: Event): Result<Set<String>>

    /**
     * Publish NIP-42 AUTH event to a specific relay.
     */
    suspend fun publishAuthEvent(relayUrl: String, event: Event): Result<Unit>

    /**
     * Observe outgoing REQ messages sent to relays.
     */
    fun observeRelayRequests(): Flow<List<RelayRequestInfo>>

    /**
     * Observe relay-side errors/notices (rate limits, auth issues, connectivity failures).
     */
    fun observeRelayIssues(): Flow<RelayIssue>

    /**
     * Observe relay URLs that currently have an active WebSocket connection.
     */
    fun observeConnectedRelayUrls(): Flow<Set<String>>

    /**
     * Clears [relayUrl]'s consecutive connect-failure count — call when the user manually
     * re-enables a relay that got auto-disabled (see [RelayIssue] kind AUTO_DISABLED) so it gets
     * a fresh run at the failure threshold instead of immediately re-tripping.
     */
    fun resetRelayFailureCount(relayUrl: String)

    /**
     * Immediately tears down [relayUrl]'s connection and forgets its per-relay tracking state —
     * call when a relay is disabled and must stop being used right away, rather than waiting for
     * the next [connectToEnabledRelays] reconcile pass to notice it's no longer eligible.
     */
    fun disconnectRelay(relayUrl: String)

    /**
     * Pool-wide counterpart to [resetRelayFailureCount] — clears every relay's accumulated
     * failure/cooldown/SOCKS-retry state. Call when circuit health recovers after a confirmed
     * "Tor Active but circuits dead" episode (see [RelayIssue] kind TOR_CIRCUITS_RECOVERED /
     * com.umbra.app.domain.relay.TorCircuitHealthTracker), immediately followed by a fresh
     * [connectToEnabledRelays] pass so the now-forgiven relays actually retry.
     */
    fun resetAllRelayBackoff()

    /**
     * Request NIP-45 COUNT results for a given relay/filter set.
     */
    fun requestCount(relayUrl: String, subscriptionId: String, filters: List<EventFilter>)

    /**
     * Observe parsed NIP-45 COUNT responses from relays.
     */
    fun observeRelayCounts(): Flow<RelayCountResult>

    // ── SSoT Room Flows — the Single Source of Truth for UI ──────────────────

    /**
     * Observe feed notes (kind 1) joined with author profiles and live engagement
     * counts from the local Room cache.
     *
     * Room re-emits whenever [events], [user_profiles] or [event_tags] change —
     * including when a kind-0 metadata event is inserted, so all UI components
     * observing a pubkey receive the updated [NoteView.authorProfile] automatically.
     *
     * @param since   Unix timestamp (seconds); only events newer than this are returned.
     *                Use 0 to return all cached events.
     * @param limit   Maximum number of notes to return, sorted newest-first.
     * @param authors When non-empty, restricts results to this author set (follow list / curation).
     * @param followedHashtagsLower With [authors], also lets in notes from anyone that carry one
     *                of these hashtags (NIP-51 interests).
     * @param requiredHashtagsLower When non-empty, only notes and pictures carrying one of these
     *                hashtags (a hashtag feed source); reposts are left out.
     * @param timeline When set, only that half of the feed ([FeedTimeline.admits]): Home's Notes
     *                or Conversations tab. Applied before [limit]. Null selects both.
     *
     * Returns [FeedNotesResult] (not a bare `List<NoteView>`) since a resolution pass can also
     * surface reposts whose target isn't available yet — see [FeedNotesResult.pendingReposts].
     */
    fun observeFeedNotes(
        since: Long = 0L,
        limit: Int = 300,
        authors: Set<String> = emptySet(),
        mutedPubkeys: Set<String> = emptySet(),
        excludedHashtagsLower: Set<String> = emptySet(),
        includeMentions: Boolean = true,
        hideNsfw: Boolean = true,
        currentNpub: String? = null,
        currentUserPubkey: String? = null,
        followedHashtagsLower: Set<String> = emptySet(),
        requiredHashtagsLower: Set<String> = emptySet(),
        timeline: FeedTimeline? = null
    ): Flow<FeedNotesResult>

    /**
     * Observe notes for a single author (profile screen), joined with profile
     * info and engagement counts. See [observeFeedNotes] for why this returns [FeedNotesResult].
     *
     * @param kind   Nostr event kind — typically [Event.KIND_TEXT_NOTE].
     */
    fun observeProfileNotes(
        pubkey: String,
        kind: Int = Event.KIND_TEXT_NOTE,
        limit: Int = 100
    ): Flow<FeedNotesResult>

    /**
     * Opens (or retargets) the NIP-50 note search REQ on [NostrChannels.SEARCH] and returns the
     * cached kind-1 notes containing [query], local and relay results together.
     */
    suspend fun searchNotes(query: String): Flow<List<Event>>

    /**
     * Opens (or retargets) the NIP-50 kind-0 search REQ on [NostrChannels.PEOPLE_SEARCH]. Matching
     * profiles are stored by ingestion like any other kind 0; read them back through
     * [UserRepository.observeProfileSearch].
     */
    fun searchProfiles(query: String)
}

