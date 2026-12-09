@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.umbra.app.ui.feed

import com.umbra.app.domain.feed.FeedFilter
import com.umbra.app.domain.feed.FeedTimeline
import com.umbra.app.domain.model.FeedNotesResult
import com.umbra.app.domain.model.NoteView
import com.umbra.app.domain.model.PendingRepost
import com.umbra.app.domain.nip51.MuteList
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.isTimestampFromFuture
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.FeedRepository
import com.umbra.app.domain.repository.MuteListRepository
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.ui.common.futureEventRecheckTicker
import com.umbra.app.ui.common.toImmutableSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Snapshot of the Room-sourced feed computation (visible notes + counts + reposts), before
 * merging with [FeedState]'s UI overlay (see [FeedStateMergeCoordinator.feedState]). Moved
 * verbatim from [FeedViewModel] — exists solely as the payload
 * [FeedStateMergeCoordinator.computedFeedFlow]'s `distinctUntilChanged` gate compares via
 * [stableFingerprint].
 */
internal data class ComputedFeedSnapshot(
    val events: List<Event> = emptyList(),
    val profiles: Map<String, UserProfile> = emptyMap(),
    val reactionCounts: Map<String, Int> = emptyMap(),
    val replyCounts: Map<String, Int> = emptyMap(),
    val repostCounts: Map<String, Int> = emptyMap(),
    val zapSats: Map<String, Long> = emptyMap(),
    /** Event id -> reposter pubkey, for the notes in [events] that arrived via a NIP-18 repost. */
    val repostedByPubkeys: Map<String, String> = emptyMap(),
    /** Event id -> the repost event's own created_at, for the notes in [events] that arrived via a NIP-18 repost. */
    val repostedAtByEvent: Map<String, Long> = emptyMap(),
    /** Event id -> the repost event itself, for the notes in [events] that arrived via a NIP-18 repost. */
    val repostEventByEvent: Map<String, Event> = emptyMap(),
    /** Reposts known but whose target hasn't resolved yet — rendered as a PendingRepostCard. */
    val pendingReposts: List<PendingRepost> = emptyList(),
    val oldestAt: Long? = null,
    /** The Home tab these notes were selected for. */
    val timeline: FeedTimeline = FeedTimeline.NOTES
)

// Order-independent so two structurally-equal maps fingerprint the same regardless of
// iteration order — combined via XOR (commutative) rather than a sequential fold.
private fun Map<String, Int>.valueFingerprint(): Int =
    entries.fold(0) { acc, (key, value) -> acc xor (key.hashCode() * 31 + value) }

private fun Map<String, String>.stringValueFingerprint(): Int =
    entries.fold(0) { acc, (key, value) -> acc xor (key.hashCode() * 31 + value.hashCode()) }

private fun Map<String, Long>.longValueFingerprint(): Int =
    entries.fold(0) { acc, (key, value) -> acc xor (key.hashCode() * 31 + value.hashCode()) }

private fun Map<String, Event>.eventValueFingerprint(): Int =
    entries.fold(0) { acc, (key, value) -> acc xor (key.hashCode() * 31 + value.id.hashCode()) }

private fun ComputedFeedSnapshot.stableFingerprint(): Int {
    var hash = 17
    events.asSequence().take(200).forEach { event ->
        hash = 31 * hash + event.id.hashCode()
    }
    // Fold the counts themselves, not just map sizes — a reaction/reply/repost count changing
    // on an event already covered by the map (size unchanged) must still invalidate the
    // fingerprint, or distinctUntilChanged silently drops a real count update.
    hash = 31 * hash + reactionCounts.valueFingerprint()
    hash = 31 * hash + replyCounts.valueFingerprint()
    hash = 31 * hash + repostCounts.valueFingerprint()
    hash = 31 * hash + zapSats.longValueFingerprint()
    hash = 31 * hash + repostedByPubkeys.stringValueFingerprint()
    hash = 31 * hash + repostedAtByEvent.longValueFingerprint()
    hash = 31 * hash + repostEventByEvent.eventValueFingerprint()
    // A pending repost transitioning to resolved (or a new one appearing) must also invalidate
    // the fingerprint — it changes what's rendered even if `events`' first 200 ids are unchanged.
    pendingReposts.asSequence().sortedBy { it.repostId }.forEach { pending ->
        hash = 31 * hash + pending.repostId.hashCode()
        hash = 31 * hash + pending.targetId.hashCode()
    }
    // Author profiles don't change the event/count identity above, but async NIP-05
    // verification (NotAvailable -> Pending -> Verified/Failed) lands as a later Room
    // emission for the same set of events/counts. Fold each profile's verification state
    // in so that update isn't mistaken for a no-op and dropped by distinctUntilChanged.
    profiles.asSequence().sortedBy { it.key }.forEach { (pubkey, profile) ->
        hash = 31 * hash + pubkey.hashCode()
        hash = 31 * hash + profile.nip05VerificationState.hashCode()
    }
    hash = 31 * hash + oldestAt.hashCode()
    hash = 31 * hash + timeline.hashCode()
    return hash
}

/**
 * State-merge collaborator extracted from [FeedViewModel]. Constructor shape and
 * manual-instantiation style follow [RelayIssueBannerCoordinator]/
 * [FeedEngagementSchedulingCoordinator]'s precedent: a package-`internal
 * class`, manually constructed by the facade (not Hilt-injected).
 *
 * [uiState]/[displayLimit] are the facade's own [MutableStateFlow] instances, passed by direct
 * reference (never duplicated) — mirrors [RelayIssueBannerCoordinator]'s `uiState` parameter.
 * [onVisibleNotesComputed] is the cross-coordinator coupling callback: [computedFeedFlow]'s
 * combine chain hands every raw emission's visible notes to it in place of a direct cross-class
 * call into [FeedEngagementSchedulingCoordinator] — wired by [FeedViewModel] to
 * `feedEngagementSchedulingCoordinator::schedulePendingRelayWork`. Delivery goes through
 * `visibleNotesChannel`, drained on this coordinator's (main-thread) scope, because the
 * callback's recipient mutates plain vars that must stay confined to that scope.
 *
 * [feedAuthorsFlow] is `internal`, not `private` — three facade functions
 * (`observeFollowedAuthorOutboxDiscovery` x2, `observeActiveFeedFilterChanges`) read it directly
 * outside this cluster's own combine chain, a cross-boundary dependency worth calling out
 * explicitly since it isn't obvious from this coordinator's public surface alone.
 */
internal class FeedStateMergeCoordinator(
    private val eventRepository: EventRepository,
    private val feedRepository: FeedRepository,
    private val muteListRepository: MuteListRepository,
    private val userPreferences: UserPreferences,
    /** The filter Home follows (ObserveHomeFeedFilterUseCase): active filters scoped by the feed source. */
    homeFeedFilter: Flow<FeedFilter>,
    /** The authors a filter limits the feed to (ObserveFeedAuthorsUseCase); empty when unscoped. */
    private val observeFeedAuthors: (FeedFilter) -> Flow<Set<String>>,
    /** Hashtags the user follows (NIP-51 interests): a follows-scoped feed also shows posts carrying them. */
    private val followedHashtagsFlow: Flow<Set<String>>,
    /** Home's Notes / Conversations tab: which half of the feed the query selects. */
    private val timeline: StateFlow<FeedTimeline>,
    private val scope: CoroutineScope,
    private val displayLimit: MutableStateFlow<Int>,
    private val uiState: MutableStateFlow<FeedState>,
    private val onVisibleNotesComputed: (List<NoteView>) -> Unit
) {

    // Active filters flow (may contain multiple active filters, or none — the user is allowed
    // to have zero active filters, in which case the feed shows nothing; no synthetic fallback).
    // Each note must pass one of them (matchesFilter); what fills the feed is homeFeedFilterFlow's.
    private val activeFiltersFlow = feedRepository.getActiveFilters()
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    internal val homeFeedFilterFlow: SharedFlow<FeedFilter> = homeFeedFilter
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    // NIP-51 published mute list (kind 10000) for the logged-in user — a global, network-synced
    // block layer applied on top of each feed filter's local mutes: people and hashtags at the
    // query, words and threads (MuteList.hides) at the visibility pass below.
    private val syncedMuteListFlow: SharedFlow<MuteList?> = userPreferences.getPublicKeyFlow()
        .map { it?.takeIf { key -> key.length == 64 }?.lowercase() }
        .distinctUntilChanged()
        .flatMapLatest { ownerPubkey ->
            if (ownerPubkey == null) flowOf(null) else muteListRepository.getMuteList(ownerPubkey)
        }
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val syncedQueryMutesFlow: Flow<Pair<Set<String>, Set<String>>> = syncedMuteListFlow
        .map { it?.mutedPubkeys.orEmpty() to it?.mutedHashtags.orEmpty() }
        .distinctUntilChanged()

    // The authors Home's filter limits the feed to — the follow list and/or chosen follow sets —
    // which both the feed query and the relay REQ restrict to. Empty when unscoped.
    // Each filter paired with its own authors: combining the filter and the authors as two
    // flows would, on a switch, run the new filter with the previous one's authors — Global's
    // empty set means everyone — until the new authors arrived.
    internal val filterWithAuthorsFlow: SharedFlow<Pair<FeedFilter, Set<String>>> = homeFeedFilterFlow
        .flatMapLatest { filter -> observeFeedAuthors(filter).map { authors -> filter to authors } }
        .distinctUntilChanged()
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    internal val feedAuthorsFlow: Flow<Set<String>> = filterWithAuthorsFlow
        .map { it.second }
        .distinctUntilChanged()

    /**
     * Live Room flow: kind-1 notes joined with author profiles and engagement counts.
     * For B: we observe an inclusive feed (not limited to a single active filter) and
     * compute which active filters match each event later in the state combine.
     */
    private val notesFlow: SharedFlow<Pair<FeedTimeline, FeedNotesResult>> = combine(
        displayLimit,
        userPreferences.getPublicKeyFlow(),
        filterWithAuthorsFlow,
        syncedQueryMutesFlow,
        combine(followedHashtagsFlow.distinctUntilChanged(), timeline, ::Pair)
    ) { limit, currentPubkeyRaw, (mergedFilter, feedAuthors), (syncedMutedPubkeys, syncedMutedHashtags), (followedHashtags, selectedTimeline) ->
        val currentUserPubkey = currentPubkeyRaw?.takeIf { it.length == 64 }
        val currentNpub = currentUserPubkey?.let {
            runCatching { Bech32Encoder.encodeNpub(it).lowercase() }.getOrNull()
        }
        eventRepository.observeFeedNotes(
            since = 0L,
            limit = limit,
            authors = if (mergedFilter.isScoped) feedAuthors else emptySet(),
            mutedPubkeys = mergedFilter.mutedPubkeys + syncedMutedPubkeys,
            excludedHashtagsLower = mergedFilter.excludedHashtags.mapTo(HashSet()) { it.lowercase() } + syncedMutedHashtags,
            hideNsfw = mergedFilter.hideNsfw,
            currentNpub = currentNpub,
            currentUserPubkey = currentUserPubkey,
            followedHashtagsLower = if (mergedFilter.scopeToFollows) followedHashtags else emptySet(),
            requiredHashtagsLower = mergedFilter.requiredHashtags,
            timeline = selectedTimeline
        ).map { result -> selectedTimeline to result }
    }
        .flatMapLatest { it }
        .flowOn(Dispatchers.IO)
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    // stateIn (not shareIn): feedState below combines this with uiState, and combine() can't
    // produce anything until *every* source has emitted at least once. notesFlow's own upstream
    // combine (public key/active filters/muted/followed-authors flows) can take a moment to
    // settle on a cold start, which used to stall feedState's first emission entirely — including
    // parts of uiState that were already ready (e.g. currentUserProfile, populated straight from
    // the encrypted DB independent of any relay activity, see FeedViewModel.observeCurrentUserProfile).
    // stateIn gives this an immediate default (empty) value so feedState can emit right away using
    // whatever uiState already has, instead of waiting on the feed computation to catch up too.
    //
    // Cross-coordinator coupling, Main-confined: the combine stage upstream of the
    // flowOn(Dispatchers.Default) hop passes every raw emission's visible-notes list into this
    // UNLIMITED (un-gated by the snapshot dedup below) channel, and its collection — launched on
    // this coordinator's scope, i.e. the owning ViewModel's main-thread scope — invokes
    // [onVisibleNotesComputed] there. Calls remain once per raw combine emission (the contract
    // FeedStateMergeCoordinatorTest pins; FeedEngagementSchedulingCoordinator's own fingerprint
    // check is what dedups no-op re-deliveries in production), but each one now runs on Main
    // instead of inside the combine block on a Default worker — the callback's recipient mutates
    // plain coordinator vars that Main-side facade calls touch too.
    private val visibleNotesChannel = Channel<List<NoteView>>(capacity = Channel.UNLIMITED)

    init {
        scope.launch {
            for (notes in visibleNotesChannel) {
                onVisibleNotesComputed(notes)
            }
        }
    }

    private val computedFeedWithNotes = combine(
        notesFlow,
        activeFiltersFlow,
        syncedMuteListFlow,
        userPreferences.getPublicKeyFlow(),
        futureEventRecheckTicker()
    ) { (selectedTimeline, result), filters, muteList, currentPubkey, _ ->
        // Zero active filters means nothing to filter *against*, not "hide everything" — notes
        // itself already reflects mergeActiveFeedFilters' own fallback (DefaultFeedFilters.DEFAULT) at the
        // query/relay-REQ level, so this stage should show what that fallback already fetched
        // instead of vacuously failing every note's filters.any{} check.
        val visibleNotes = result.notes.filter { note ->
            // Empty override sets: the hashtag/tag-name/content-prefix hygiene baseline
            // isUsefulClientNote() defaults to is intentionally NOT applied here — matchesFilter()
            // below already re-checks the exact same exclusions against the user's own (fully
            // editable, defaults-but-overridable) active FeedFilter(s), so applying the hardcoded
            // baseline too would make it impossible for the user to actually disable a default
            // exclusion. Only the structural kind/reply/"/"-in-tag-name checks apply here.
            isOnTimeline(note, selectedTimeline) &&
                !note.event.isFromFuture() &&
                (note.repostedAt == null || !isTimestampFromFuture(note.repostedAt)) &&
                (filters.isEmpty() || filters.any { filter -> matchesFilter(note.event, filter) }) &&
                (muteList == null || note.event.pubkey.equals(currentPubkey, ignoreCase = true) || !muteList.hides(note.event))
        }
        val visiblePendingReposts = result.pendingReposts.filterNot { isTimestampFromFuture(it.repostedAt) }

        // Hand the visible set to the Main-side callback channel (see visibleNotesChannel's doc):
        // NOT deduped here, NOT run on this Default worker.
        scope.launch { visibleNotesChannel.send(visibleNotes) }

        ComputedFeedSnapshot(
            events = visibleNotes.map { it.event },
            profiles = (
                visibleNotes.mapNotNull { n -> n.authorProfile?.let { n.event.pubkey.lowercase() to it } } +
                    visibleNotes.mapNotNull { n ->
                        val pubkey = n.repostedByPubkey ?: return@mapNotNull null
                        n.repostedByProfile?.let { pubkey.lowercase() to it }
                    } +
                    visibleNotes.mapNotNull { n -> n.replyToProfile?.let { it.pubkey.lowercase() to it } }
                ).toMap(),
            reactionCounts = visibleNotes.associate { it.event.id to it.reactionCount },
            replyCounts = visibleNotes.associate { it.event.id to it.replyCount },
            repostCounts = visibleNotes.associate { it.event.id to it.repostCount },
            zapSats = visibleNotes.filter { it.zapSats > 0 }.associate { it.event.id to it.zapSats },
            repostedByPubkeys = visibleNotes.mapNotNull { n ->
                n.repostedByPubkey?.let { n.event.id to it }
            }.toMap(),
            repostedAtByEvent = visibleNotes.mapNotNull { n ->
                n.repostedAt?.let { n.event.id to it }
            }.toMap(),
            repostEventByEvent = visibleNotes.mapNotNull { n ->
                n.repostEvent?.let { n.event.id to it }
            }.toMap(),
            // Not content-filterable against `filters` the way visibleNotes is above — there's no
            // target event yet to check isTopLevelFeedNote()/matchesFilter() against.
            pendingReposts = visiblePendingReposts,
            // Taken before the per-filter visibility pass: paging back must continue from the
            // oldest note the window actually loaded, or a stretch of hidden notes at the
            // bottom would make every page re-request the same span.
            oldestAt = result.notes.minOfOrNull { it.event.createdAt },
            timeline = selectedTimeline
        )
    }
        .conflate()
        .distinctUntilChanged { old, new ->
            old.stableFingerprint() == new.stableFingerprint()
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), ComputedFeedSnapshot())

    /** Public computed-snapshot flow (fingerprint-deduped), unchanged in shape from before. */
    val computedFeedFlow: StateFlow<ComputedFeedSnapshot> get() = computedFeedWithNotes

    /** Public feed state derived by merging computed feed snapshot with UI overlay. */
    val feedState: StateFlow<FeedState> = combine(computedFeedFlow, uiState) { computed, ui ->
        val shouldShowInitialLoading = shouldShowFeedInitialLoading(ui, computed.events)
        val stillLoading = ui.isLoadingMore &&
            (ui.lastOlderAnchor == null || computed.oldestAt == null || computed.oldestAt >= ui.lastOlderAnchor)

        ui.copy(
            events = computed.events,
            profiles = (ui.quotedAuthorProfiles.toMap() + computed.profiles).toImmutableSnapshot(),
            reactionCounts = computed.reactionCounts.toImmutableSnapshot(),
            replyCounts = computed.replyCounts.toImmutableSnapshot(),
            repostCounts = computed.repostCounts.toImmutableSnapshot(),
            zapSats = computed.zapSats.toImmutableSnapshot(),
            repostedByPubkeys = computed.repostedByPubkeys.toImmutableSnapshot(),
            repostedAtByEvent = computed.repostedAtByEvent.toImmutableSnapshot(),
            repostEventByEvent = computed.repostEventByEvent.toImmutableSnapshot(),
            pendingReposts = computed.pendingReposts.toImmutableSnapshot(),
            isLoading = shouldShowInitialLoading,
            isLoadingMore = stillLoading,
            oldestLoadedAt = computed.oldestAt,
            timeline = computed.timeline,
            lastOlderAnchor = if (!stillLoading && computed.oldestAt != null) computed.oldestAt else ui.lastOlderAnchor
        )
    }.stateIn(
        scope         = scope,
        started       = SharingStarted.WhileSubscribed(5_000),
        initialValue  = FeedState(isLoading = true)
    )

    /**
     * Notes: a top-level kind-1 note or a NIP-68 picture (reposted or not). Conversations: a
     * kind-1 reply that wasn't reposted into the feed (the query never selects reposts for it).
     */
    private fun isOnTimeline(note: NoteView, timeline: FeedTimeline): Boolean {
        val event = note.event
        if (event.kind != Event.KIND_TEXT_NOTE && event.kind != Event.KIND_PICTURE) return false
        val structurallyValid = event.passesContentExclusions(
            excludedHashtags = emptySet(),
            excludedTagNamePrefixes = emptySet(),
            excludedContentPrefixes = emptySet()
        )
        if (!structurallyValid || !timeline.admits(event)) return false
        return timeline == FeedTimeline.NOTES || note.repostedByPubkey == null
    }

    /**
     * Determine whether [event] matches [filter] — gates whether the event is included in the
     * feed at all (an event needs to match at least one active filter to be visible).
     */
    private fun matchesFilter(event: Event, filter: FeedFilter): Boolean {
        val evtPub = event.pubkey.lowercase()

        // Muted authors in the filter exclude event
        if (filter.mutedPubkeys.any { it.equals(evtPub, ignoreCase = true) }) return false

        // NSFW hiding
        if (filter.hideNsfw && event.hasAnyHashtag(setOf("nsfw"))) return false

        // Excluded tags: match by tag *name* (equals or startsWith), not by value
        if (filter.excludedTags.isNotEmpty() && event.hasAnyTagNamePrefix(filter.excludedTags)) return false

        // Excluded hashtags (explicit #t tags)
        if (filter.excludedHashtags.isNotEmpty() && event.hasAnyHashtag(filter.excludedHashtags)) return false

        // Excluded content prefixes (e.g. long-form-post proxy notes)
        if (filter.excludedContentPrefixes.any { event.content.startsWith(it, ignoreCase = true) }) return false

        return true
    }
}
