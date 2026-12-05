package com.umbra.app.ui.feed

import android.net.Uri
import com.umbra.app.R
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.nip18.isRepostKind
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.model.EngagementCounts
import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.ui.common.InteractionActionsCoordinator
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.usecase.BuildThreadFiltersUseCase
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.nip25.ReactionEmoji
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.repository.ReactionEmojiRepository
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import com.umbra.app.domain.media.VideoCacheDataSourceProvider
import com.umbra.app.ui.common.UiMessage
import com.umbra.app.ui.common.PULL_REFRESH_TIMEOUT_MS
import com.umbra.app.ui.common.PullRefreshController
import com.umbra.app.ui.common.collectViewportHttpPrefetchUrls
import com.umbra.app.ui.common.collectViewportImagePrefetchUrls
import com.umbra.app.ui.common.futureEventRecheckTicker
import com.umbra.app.ui.common.mergeBounded
import com.umbra.app.ui.common.requestViewportMentionedProfiles
import com.umbra.app.ui.common.resolveViewportQuotedEvents
import com.umbra.app.util.ImagePrefetcher
import com.umbra.app.util.UrlPrefetcher
import com.umbra.app.util.logging.UmbraLog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Immutable
import com.umbra.app.domain.util.JsonUtils
import kotlinx.serialization.encodeToString
import com.umbra.app.ui.common.ImmutableMapSnapshot
import com.umbra.app.ui.common.toImmutableSnapshot
import javax.inject.Inject

private val HEX_64_REGEX = Regex("^[a-fA-F0-9]{64}$")

@Immutable
data class ThreadState(
    val eventId: String,
    val anchor: Event? = null,
    val events: List<Event> = emptyList(),
    val replyCounts: ImmutableMapSnapshot<String, Int> = ImmutableMapSnapshot(),
    val reactionCounts: ImmutableMapSnapshot<String, Int> = ImmutableMapSnapshot(),
    val repostCounts: ImmutableMapSnapshot<String, Int> = ImmutableMapSnapshot(),
    val zapSats: ImmutableMapSnapshot<String, Long> = ImmutableMapSnapshot(),
    val profiles: ImmutableMapSnapshot<String, UserProfile> = ImmutableMapSnapshot(),
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val errorMessage: UiMessage? = null,
    // Quoted events resolved via viewport prefetch (see prefetchViewportImages) that aren't
    // already part of this thread's own event graph — same rationale as
    // FeedState.resolvedQuotedEvents; fixes quoted notes never rendering in the thread view for
    // quotes of notes outside the thread itself.
    val resolvedQuotedEvents: ImmutableMapSnapshot<String, Event> = ImmutableMapSnapshot()
)

@HiltViewModel
class ThreadViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val eventRepository: EventRepository,
    private val userRepository: UserRepository,
    private val reactionEmojiRepository: ReactionEmojiRepository,
    private val userPreferences: UserPreferences,
    private val videoCacheDataSourceProvider: VideoCacheDataSourceProvider,
    private val trackReferencedAuthorUseCase: TrackReferencedAuthorUseCase,
    private val imagePrefetcher: ImagePrefetcher? = null,
    private val urlPrefetcher: UrlPrefetcher? = null,
    coordinatorFactory: InteractionActionsCoordinator.Factory
) : ViewModel() {

    // Shared sign/publish/delete/share path (same one Feed and Profile use): signs through Amber,
    // rethrows cancellation, and commits a deletion only once Amber has actually signed it.
    private val actions = coordinatorFactory.create(viewModelScope)

    companion object {
        private const val TAG = "UmbraThreadVM"
        private const val THREAD_ROOM_WINDOW = 3000
        // A reply chain deeper than this is pathological; stop walking rather than loop on relays.
        private const val MAX_ANCESTOR_FETCH_DEPTH = 64
        private const val ANCESTOR_FETCH_TIMEOUT_MS = 8_000L
        private const val THREAD_VIEWPORT_PREFETCH_SCOPE = "thread-viewport"
        private const val THREAD_VIEWPORT_URL_PREFETCH_SCOPE = "thread-url-viewport"
    }

    private val logger = UmbraLog.tag(TAG)

    private val eventRef: String = checkNotNull(savedStateHandle["eventId"])
    private var hasLoadedInitialGraph = false
    private var viewportPrefetchJob: Job? = null
    private val roomSeedEvents = MutableStateFlow<List<Event>>(emptyList())
    private val anchorEventId = MutableStateFlow<String?>(null)
    private val buildThreadFilters = BuildThreadFiltersUseCase()
    private var threadChannelId: String? = null

    private val _state = MutableStateFlow(ThreadState(eventId = eventRef))
    val state: StateFlow<ThreadState> = _state.asStateFlow()
    val threadItems: StateFlow<List<Event>> = state
        .map { it.events }
        .distinctUntilChanged { old, new ->
            old.size == new.size && old.map { it.id } == new.map { it.id }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Cached (not the plain uncached factory) so thread-view playback shares the same disk cache
    // feed/profile/composer already write to/read from - a video already watched in the feed no
    // longer had to be redownloaded just because it's being viewed from its thread.
    val mediaDataSourceFactory get() = videoCacheDataSourceProvider.getCacheDataSourceFactory()
    val userRepositoryPublic get() = userRepository

    val reactionEmojis: StateFlow<List<ReactionEmoji>> = reactionEmojiRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun canSignEvents(): Boolean = userPreferences.canSignWithAmber()

    fun currentUserPubkey(): String? = userPreferences.getPublicKey()

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private val _shareUrlEffect = MutableSharedFlow<String>()
    val shareUrlEffect: SharedFlow<String> = _shareUrlEffect.asSharedFlow()

    fun shareEvent(event: Event) {
        viewModelScope.launch {
            _shareUrlEffect.emit(actions.buildShareUrl(event.id))
        }
    }

    fun getEventJson(event: Event): String {
        return JsonUtils.PrettyJson.encodeToString(Event.serializer(), event)
    }

    fun likeEvent(event: Event, content: String = "+", emoji: CustomEmoji? = null): Boolean {
        if (!userPreferences.canSignWithAmber()) return false
        viewModelScope.launch {
            requestSignEvent(
                eventJson = NostrEventBuilder.reaction(event, content, emoji, relayHint(event.id)),
                currentUserHex = userPreferences.getPublicKey()
            )
        }
        return true
    }

    fun addReactionEmoji(emoji: ReactionEmoji) {
        viewModelScope.launch { reactionEmojiRepository.add(emoji) }
    }

    fun removeReactionEmoji(key: String) {
        viewModelScope.launch { reactionEmojiRepository.remove(key) }
    }

    fun repostEvent(event: Event) {
        if (!userPreferences.canSignWithAmber()) return
        viewModelScope.launch {
            requestSignEvent(
                eventJson = NostrEventBuilder.repost(event, relayHint(event.id)),
                currentUserHex = userPreferences.getPublicKey()
            )
        }
    }

    /**
     * Relay hint for reaction/repost tag relay slots: the first relay the target was seen on,
     * empty when unknown (the tags stay valid per NIP-18/NIP-25 either way). Suspends rather than
     * blocking, so callers build the event inside a coroutine.
     */
    private suspend fun relayHint(eventId: String): String =
        eventRepository.getEventRelays(eventId).firstOrNull() ?: ""

    fun deleteEvent(event: Event) {
        val currentUserPubkey = userPreferences.getPublicKey()?.lowercase() ?: return
        actions.deleteEvent(
            event = event,
            currentUserHex = currentUserPubkey,
            onDeleteConfirmed = {
                _state.update { current -> current.copy(events = current.events.filter { it.id != event.id }) }
            },
            onCacheRemoveFailure = {
                _state.update { it.copy(errorMessage = UiMessage.Res(R.string.error_delete_note_failed)) }
            }
        )
    }

    fun requestSignEvent(eventJson: String, currentUserHex: String? = null) =
        actions.requestSignAndPublish(eventJson, currentUserHex)

    fun publishSignedEvent(signedJson: String) = actions.publishSignedEvent(signedJson)

    init {
        bootstrapFromRoom()
        observeThread()
        observeProfiles()
    }

    private fun bootstrapFromRoom() {
        viewModelScope.launch {
            val anchor = resolveAnchorFromReference(eventRef)
            if (anchor == null) {
                hasLoadedInitialGraph = true
                _state.update { it.copy(anchor = null, events = emptyList(), isLoading = false, notFound = true) }
                return@launch
            }
            anchorEventId.value = anchor.id
            subscribeToThread(anchor)
            val seedEvents = buildLocalThreadSeed(anchor)
            roomSeedEvents.value = seedEvents
            launch { fetchMissingAncestors(anchor) }
            // viewModelScope defaults to Dispatchers.Main.immediate — without this hop, the
            // DFS/count-building work in processThreadGraph (collectDescendants, distinctBy,
            // associateBy over what can be a large, deep thread) would run directly on the UI
            // thread for the very first, usually-largest graph build when the screen opens.
            // observeThread()'s own ongoing recomputation already does this same hop; this path
            // just hadn't been given it.
            val bootstrappedGraph = withContext(Dispatchers.Default) { processThreadGraph(seedEvents) }
            val roomEvents = bootstrappedGraph.thread
            if (roomEvents.isNotEmpty()) {
                _state.update {
                    it.copy(
                        anchor = bootstrappedGraph.anchor,
                        events = roomEvents,
                        replyCounts = bootstrappedGraph.replyCounts.toImmutableSnapshot(),
                        reactionCounts = bootstrappedGraph.reactionCounts.toImmutableSnapshot(),
                        repostCounts = bootstrappedGraph.repostCounts.toImmutableSnapshot(),
                        zapSats = bootstrappedGraph.zapSats.toImmutableSnapshot(),
                        profiles = bootstrappedGraph.profileSlice.toImmutableSnapshot(),
                        isLoading = false,
                        notFound = false,
                        eventId = anchor.id
                    )
                }
            }
        }
    }

    private data class ThreadGraphSignature(
        val eventIds: Set<String>,
        val profilePubkeys: Set<String>,
        val engagementChecksum: Int
    )

    private data class ThreadGraphResult(
        val anchor: Event?,
        val thread: List<Event>,
        val replyCounts: Map<String, Int>,
        val reactionCounts: Map<String, Int>,
        val repostCounts: Map<String, Int>,
        val zapSats: Map<String, Long>,
        val profileSlice: Map<String, UserProfile>,
        val signature: ThreadGraphSignature
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeThread() {
        viewModelScope.launch {
            combine(
                eventRepository.observeRecentEvents(THREAD_ROOM_WINDOW),
                roomSeedEvents,
                anchorEventId,
                // Forces periodic re-processing so a reply hidden by isFromFuture() (see
                // processThreadGraph below) reappears once its timestamp passes, not only when
                // Room happens to emit for an unrelated reason.
                futureEventRecheckTicker(),
                // Counts can change with no new event (a zap's receipt signer just verified).
                eventRepository.observeEngagementChanges().onStart { emit(Unit) }
            ) { roomEvents, seedEvents, _, _, _ ->
                (seedEvents + roomEvents).distinctBy { it.id }
            }
                .conflate()
                .mapLatest { mergedEvents ->
                    withContext(Dispatchers.Default) {
                        processThreadGraph(mergedEvents)
                    }
                }
                .distinctUntilChanged { old, new -> old.signature == new.signature }
                .collect { result ->
                    trackThreadAuthors(result.thread)
                    _state.update { current ->
                        val isFirstLoad = !hasLoadedInitialGraph
                        if (isFirstLoad && (result.anchor != null || current.events.isEmpty())) {
                            hasLoadedInitialGraph = true
                        }

                        current.copy(
                            anchor = result.anchor,
                            events = result.thread,
                            replyCounts = result.replyCounts.toImmutableSnapshot(),
                            reactionCounts = result.reactionCounts.toImmutableSnapshot(),
                            repostCounts = result.repostCounts.toImmutableSnapshot(),
                            zapSats = result.zapSats.toImmutableSnapshot(),
                            profiles = current.profiles + result.profileSlice,
                            isLoading = !hasLoadedInitialGraph,
                            notFound = hasLoadedInitialGraph && result.anchor == null,
                            eventId = result.anchor?.id ?: current.eventId
                        )
                    }
                }
        }
    }

    /**
     * Tracks every distinct author currently in the thread graph (anchor, ancestors,
     * descendants) so their outbox relays (NIP-65) can be discovered even when they aren't
     * followed — see TrackReferencedAuthorUseCase. Bounded defensively: a thread's author count
     * is normally small, but a pathological fan-out shouldn't be able to fire an unbounded burst
     * of one-shot hydration REQs from a single collect tick.
     */
    private fun trackThreadAuthors(events: List<Event>) {
        events.asSequence()
            .map { it.pubkey }
            .distinct()
            .take(50)
            .forEach { trackReferencedAuthorUseCase(it) }
    }

    private suspend fun resolveAnchorFromReference(rawReference: String): Event? {
        val normalized = Uri.decode(rawReference)
            .trim()
            .removePrefix("nostr://")
            .removePrefix("nostr:")

        // fetchEventById (not getEventById): this is the anchor the user actually navigated to
        // (a tapped link/mention/notification/thread), so a bounded relay wait if it's not
        // already cached is worth it — unlike the ancestor-walk below, which stays cache-only.
        //
        // nevent1/naddr1 (unlike bare note1) can carry relay hints (NIP-19 TLV type 1) — exactly
        // the case this anchor might not be reachable on any already-configured relay yet.
        // discoverRelayHints registers them as discovered relays for future opens/retries
        // (best-effort/async, gated behind the normal debounced reconcile); fetchEventById's own
        // relayHints param additionally dials them directly for *this* wait (see its doc comment)
        // instead of only relying on that debounce to eventually catch up. naddr gets the same
        // via fetchAddressableEvent, which asks relays when the coordinate isn't cached;
        // tracking the author lets their outbox relays answer too.
        return when {
            normalized.startsWith("note1", ignoreCase = true) -> {
                Bech32Encoder.decodeNote(normalized)?.let { eventRepository.fetchEventById(it) }
            }
            normalized.startsWith("nevent1", ignoreCase = true) -> {
                val nevent = Bech32Encoder.decodeNevent(normalized) ?: return null
                userRepository.discoverRelayHints(nevent.relays)
                eventRepository.fetchEventById(nevent.eventId, relayHints = nevent.relays)
            }
            normalized.startsWith("naddr1", ignoreCase = true) -> {
                val naddr = Bech32Encoder.decodeNaddr(normalized) ?: return null
                userRepository.discoverRelayHints(naddr.relays)
                trackReferencedAuthorUseCase(naddr.authorPubkey)
                eventRepository.fetchAddressableEvent(
                    kind = naddr.kind,
                    pubkey = naddr.authorPubkey,
                    identifier = naddr.identifier,
                    relayHints = naddr.relays
                )
            }
            HEX_64_REGEX.matches(normalized) -> eventRepository.fetchEventById(normalized)
            else -> null
        }
    }

    private suspend fun buildLocalThreadSeed(anchor: Event): List<Event> {
        val eventMap = linkedMapOf<String, Event>()
        eventMap[anchor.id] = anchor

        var parentId = anchor.getParentEventId()
        val visitedParents = mutableSetOf<String>()
        while (!parentId.isNullOrBlank() && visitedParents.add(parentId)) {
            val parent = eventRepository.getEventById(parentId) ?: break
            eventMap[parent.id] = parent
            parentId = parent.getParentEventId()
        }

        val descendantIds = mutableSetOf<String>()
        var frontier = eventMap.keys.toSet()

        while (frontier.isNotEmpty()) {
            val referencingEvents = eventRepository.getEventsReferencingIds(frontier.toList())
                .distinctBy { it.id }
            val directReplies = referencingEvents.filter { event ->
                event.threadParentId()?.let(frontier::contains) == true
            }
            val newReplies = directReplies.filter { descendantIds.add(it.id) }
            newReplies.forEach { reply -> eventMap[reply.id] = reply }
            frontier = newReplies.map { it.id }.toSet()
        }

        val threadIds = eventMap.keys.toList()
        val directEngagement = eventRepository.getEventsReferencingIds(threadIds)
            .filter { it.kind == Event.KIND_REACTION || isRepostKind(it.kind) }
        directEngagement.forEach { engagement -> eventMap.putIfAbsent(engagement.id, engagement) }

        return eventMap.values.toList()
    }

    /**
     * The cache-only seed above stops at the first ancestor not already in memory, which is the
     * normal case when a reply is opened from a notification or a link: the thread showed up
     * headless, with nothing above the anchor. This walks the same parent chain from the
     * network, one bounded lookup per missing level, using each child's NIP-10/NIP-22 relay hint
     * for its parent and tracking the parent's author (from the tag's pubkey hint) so their outbox
     * relays get dialed too. The root is fetched up front in parallel so the top of the thread
     * appears even while a long middle chain is still resolving. Every hit is folded into
     * [roomSeedEvents], which observeThread already merges into the graph.
     */
    private suspend fun fetchMissingAncestors(anchor: Event) = coroutineScope {
        fun addToSeed(event: Event) = roomSeedEvents.update { seed ->
            if (seed.any { it.id == event.id }) seed else seed + event
        }
        suspend fun resolve(id: String, referencedBy: Event): Event? {
            eventRepository.getEventById(id)?.let { return it }
            referencedBy.authorHintFor(id)?.let { trackReferencedAuthorUseCase(it) }
            return eventRepository.fetchEventById(
                id,
                timeoutMs = ANCESTOR_FETCH_TIMEOUT_MS,
                relayHints = referencedBy.relayHintsFor(id)
            )
        }

        val rootId = anchor.threadRootId()
        if (!rootId.isNullOrBlank() && rootId != anchor.id) {
            launch { resolve(rootId, anchor)?.let(::addToSeed) }
        }

        var child = anchor
        var parentId = anchor.getParentEventId()
        val visited = mutableSetOf(anchor.id)
        while (!parentId.isNullOrBlank() && visited.add(parentId) && visited.size <= MAX_ANCESTOR_FETCH_DEPTH) {
            val parent = resolve(parentId, child) ?: break
            addToSeed(parent)
            child = parent
            parentId = parent.getParentEventId()
        }
    }

    private suspend fun processThreadGraph(allEvents: List<Event>): ThreadGraphResult {
        val map = allEvents.associateBy { it.id }
        val activeAnchorId = anchorEventId.value
        val anchor = activeAnchorId?.let(map::get)
        if (anchor == null) {
            return ThreadGraphResult(
                anchor = null,
                thread = emptyList(),
                replyCounts = emptyMap(),
                reactionCounts = emptyMap(),
                repostCounts = emptyMap(),
                zapSats = emptyMap(),
                profileSlice = emptyMap(),
                signature = ThreadGraphSignature(
                    eventIds = emptySet(),
                    profilePubkeys = emptySet(),
                    engagementChecksum = 0
                )
            )
        }

        val parentChain = mutableListOf<Event>()
        var parentId = anchor.getParentEventId()
        val visited = mutableSetOf<String>()
        while (!parentId.isNullOrBlank() && visited.add(parentId)) {
            // A missing middle link (still being fetched, or unreachable) shouldn't hide what's
            // above it: skip to the thread root when we have it, so the top post still shows.
            val parent = map[parentId] ?: run {
                val rootId = anchor.threadRootId()
                map[rootId]?.takeIf { it.id != anchor.id && visited.add(it.id) }?.let(parentChain::add)
                null
            } ?: break
            parentChain.add(parent)
            parentId = parent.getParentEventId()
        }

        // Replies stream in passively like a feed, so spoofed-future timestamps are filtered the
        // same way — unlike the anchor/parentChain above, which the user explicitly navigated to
        // and must never be hidden just because of a bogus timestamp.
        val descendants = collectDescendants(anchor.id, allEvents).filterNot { it.isFromFuture() }
        val thread = (parentChain.asReversed() + anchor + descendants).distinctBy { it.id }
        val pubkeys = thread.map { it.pubkey }.distinct()
        // Lowercased so this map's keys always match the lowercase event.pubkey it's looked up by
        // (ThreadScreen.kt's state.profiles[event.pubkey] reads) — currently harmless since
        // UserProfile.pubkey is itself always lowercase by construction, but removes the implicit
        // assumption instead of relying on it.
        val profileSlice = userRepository.getProfilesByPubkey(pubkeys)
        // Same counts, from the same rule, as the feed shows for these notes.
        val engagement = eventRepository.getEngagementCounts(thread.map { it.id })
        val replyCounts = engagement.mapValues { it.value.replies }.filterValues { it > 0 }
        val reactionCounts = engagement.mapValues { it.value.reactions }.filterValues { it > 0 }
        val repostCounts = engagement.mapValues { it.value.reposts }.filterValues { it > 0 }
        val zapSats = engagement.mapValues { it.value.zapSats }.filterValues { it > 0 }

        val engagementChecksum = engagement.hashCode()

        // Reorders only the anchor's direct-reply branches, now that counts are known — nested
        // replies within a branch stay chronological (collectDescendants' own DFS order), since
        // ranking deep reply chains would make them harder to follow, not easier.
        val reorderedDescendants = reorderTopLevelDescendants(
            descendants = descendants,
            anchor = anchor,
            engagement = engagement
        )
        val finalThread = (parentChain.asReversed() + anchor + reorderedDescendants).distinctBy { it.id }

        return ThreadGraphResult(
            anchor = anchor,
            thread = finalThread,
            replyCounts = replyCounts,
            reactionCounts = reactionCounts,
            repostCounts = repostCounts,
            zapSats = zapSats,
            profileSlice = profileSlice,
            signature = ThreadGraphSignature(
                eventIds = finalThread.map { it.id }.toSet(),
                profilePubkeys = profileSlice.keys,
                engagementChecksum = engagementChecksum
            )
        )
    }

    /**
     * profileFlow is app-wide (every screen's profile fetches land here), but this screen only
     * ever renders this thread's own participants and resolved quoted-note authors — merging in
     * every unrelated profile update elsewhere in the app replaced this thread's state (forcing a
     * recomposition of anything reading it) for no benefit while a thread is open. Participants'
     * and quoted authors' profiles are already populated directly via getProfiles() (see
     * processThreadGraph / prefetchViewportImages' quotedAuthorProfiles fetch); this subscription
     * only needs to keep those already-relevant entries fresh, not adopt new ones.
     */
    private fun observeProfiles() {
        viewModelScope.launch {
            userRepository.profileFlow.collect { profile ->
                val normalizedPubkey = profile.pubkey.lowercase()
                val current = _state.value
                val isRelevant = current.events.any { it.pubkey.equals(normalizedPubkey, ignoreCase = true) } ||
                    current.resolvedQuotedEvents.toMap().values.any { it.pubkey.equals(normalizedPubkey, ignoreCase = true) }
                if (!isRelevant) return@collect

                _state.update {
                    it.copy(profiles = it.profiles + (profile.pubkey to profile))
                }
            }
        }
    }

    /**
     * Asks relays for everything pointing at this thread (replies, NIP-22 comments, engagement)
     * instead of relying on whatever the feed happened to have cached — a thread opened from a
     * profile, link or notification otherwise shows few or no replies.
     */
    private val pullRefresh = PullRefreshController(viewModelScope)
    val isRefreshing: StateFlow<Boolean> = pullRefresh.isRefreshing

    /** Pull-to-refresh: asks every connected relay again for this thread's replies and engagement. */
    fun refresh() {
        val channelId = threadChannelId ?: return
        pullRefresh.refresh { eventRepository.refreshChannel(channelId, PULL_REFRESH_TIMEOUT_MS) }
    }

    private fun subscribeToThread(anchor: Event) {
        val channelId = NostrChannels.thread(anchor.id)
        threadChannelId = channelId
        eventRepository.subscribeChannel(channelId, buildThreadFilters(anchor.id, anchor.threadRootId()))
    }

    private fun collectDescendants(anchorId: String, allEvents: List<Event>): List<Event> {
        // NIP-10 replies and NIP-22 comments both hang off their parent's id (a comment's
        // lowercase `e` tag is its parent), so one parent map covers both.
        val byParent = allEvents
            .filter { it.threadParentId() != null }
            .groupBy { it.threadParentId() }

        val out = mutableListOf<Event>()
        val visited = mutableSetOf<String>()

        // DFS keeps a reply directly under its parent branch.
        fun walk(parent: String) {
            val children = (byParent[parent] ?: emptyList()).sortedBy { it.createdAt }
            children.forEach { child ->
                if (visited.add(child.id)) {
                    out.add(child)
                    walk(child.id)
                }
            }
        }

        walk(anchorId)

        return out
    }

    fun prefetchViewportImages(events: List<Event>, firstVisibleIndex: Int, visibleCount: Int) {
        if (events.isEmpty() || visibleCount <= 0) return

        val snapshotEvents = events.toList()
        viewportPrefetchJob?.cancel()
        viewportPrefetchJob = viewModelScope.launch(Dispatchers.Default) {
            val imageUrls = collectViewportImagePrefetchUrls(
                events = snapshotEvents,
                firstVisibleIndex = firstVisibleIndex,
                visibleCount = visibleCount,
                lookAheadItems = 4,
                maxUrls = 12
            )
            if (imageUrls.isNotEmpty()) {
                imagePrefetcher?.prefetchWindowUrls(scopeTag = THREAD_VIEWPORT_PREFETCH_SCOPE, urls = imageUrls)
            }

            val urls = collectViewportHttpPrefetchUrls(
                events = snapshotEvents,
                firstVisibleIndex = firstVisibleIndex,
                visibleCount = visibleCount,
                lookAheadItems = 8,
                maxUrls = 16,
                includeImages = false
            )
            if (urls.isNotEmpty()) {
                urlPrefetcher?.prefetchWindowUrls(scopeTag = THREAD_VIEWPORT_URL_PREFETCH_SCOPE, urls = urls)
            }

            val alreadyKnownIds = snapshotEvents.mapTo(HashSet()) { it.id } + _state.value.resolvedQuotedEvents.keys
            val newlyResolvedQuotes = resolveViewportQuotedEvents(
                eventRepository = eventRepository,
                trackReferencedAuthorUseCase = trackReferencedAuthorUseCase,
                events = snapshotEvents,
                firstVisibleIndex = firstVisibleIndex,
                visibleCount = visibleCount,
                alreadyKnownIds = alreadyKnownIds
            )
            if (newlyResolvedQuotes.isNotEmpty()) {
                _state.update { it.copy(resolvedQuotedEvents = it.resolvedQuotedEvents.mergeBounded(newlyResolvedQuotes)) }

                // Quoted-note authors aren't thread participants, so processThreadGraph()'s bulk
                // getProfiles(pubkeys) never covers them, and profileFlow (replay=0) only reaches
                // a collector for hydration that happens to land while it's actively collecting —
                // useless for an author whose kind:0 was already cached before this thread opened.
                // Fetch (cache-or-Room, no network unless actually missing) and merge explicitly
                // so an already-known quoted author's avatar/name render on the first viewport
                // pass, not just when their metadata happens to arrive mid-session.
                val quotedAuthorPubkeys = newlyResolvedQuotes.values.map { it.pubkey }.distinct()
                val quotedAuthorProfiles = userRepository.getProfilesByPubkey(quotedAuthorPubkeys)
                if (quotedAuthorProfiles.isNotEmpty()) {
                    _state.update { it.copy(profiles = it.profiles + quotedAuthorProfiles) }
                }
            }

            requestViewportMentionedProfiles(
                userRepository = userRepository,
                trackReferencedAuthorUseCase = trackReferencedAuthorUseCase,
                events = snapshotEvents,
                firstVisibleIndex = firstVisibleIndex,
                visibleCount = visibleCount
            )
        }
    }

    /**
     * Get cached URL metadata (captured during prefetch)
     */
    fun getUrlMetadata(url: String) = urlPrefetcher?.getMetadata(url)

    override fun onCleared() {
        threadChannelId?.let(eventRepository::clearChannel)
        viewportPrefetchJob?.cancel()
        imagePrefetcher?.resetScope(THREAD_VIEWPORT_PREFETCH_SCOPE)
        urlPrefetcher?.resetScope(THREAD_VIEWPORT_URL_PREFETCH_SCOPE)
    }
}

/**
 * Orders the top-level branches of [descendants] (each branch = a direct reply to [anchor] plus
 * its own nested replies, kept contiguous):
 * 1. the anchor author's own replies first, oldest first — an author answering their own note is
 *    adding to the post, so those read in the order they were written;
 * 2. then everyone else's by descending [replyPopularity], newest first on a tie.
 * Nested replies within a branch keep their existing (chronological) order.
 *
 * [descendants] is expected to be [ThreadViewModel]'s own `collectDescendants`'s DFS pre-order
 * output, which already guarantees each top-level branch's events are contiguous (a branch's
 * nested replies always immediately follow their branch root, before the next sibling root) — so
 * branches can be recovered by splitting on "parent == anchor" without re-walking the reply
 * graph. Top-level (file-scope), not a private method, so it's directly unit-testable without
 * constructing a full ThreadViewModel.
 */
internal fun reorderTopLevelDescendants(
    descendants: List<Event>,
    anchor: Event,
    engagement: Map<String, EngagementCounts>
): List<Event> {
    if (descendants.size <= 1) return descendants

    val branches = mutableListOf<MutableList<Event>>()
    descendants.forEach { event ->
        if (event.threadParentId() == anchor.id) {
            branches.add(mutableListOf(event))
        } else {
            (branches.lastOrNull() ?: mutableListOf<Event>().also { branches.add(it) }).add(event)
        }
    }

    val (byAuthor, byOthers) = branches.partition { it.first().pubkey.equals(anchor.pubkey, ignoreCase = true) }
    return (
        byAuthor.sortedBy { it.first().createdAt } +
            byOthers.sortedWith(
                compareByDescending<List<Event>> { replyPopularity(engagement[it.first().id]) }
                    .thenByDescending { it.first().createdAt }
            )
        ).flatten()
}

/**
 * How much attention a reply drew: each reply, reaction and repost counts one, and zaps count
 * one per 100 sats with any zap worth at least one — so a zapped reply ranks with a liked one
 * without a single large zap burying everything else.
 */
internal fun replyPopularity(counts: EngagementCounts?): Long {
    if (counts == null) return 0
    val zapScore = if (counts.zapSats > 0) maxOf(1L, counts.zapSats / 100) else 0L
    return counts.replies + counts.reactions + counts.reposts + zapScore
}

