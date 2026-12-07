package com.umbra.app.ui.relay

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.feed.FeedTimeline
import com.umbra.app.domain.feed.explicitPageShows
import com.umbra.app.domain.feed.nextBackwardPage
import com.umbra.app.domain.media.VideoCacheDataSourceProvider
import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.EventFilter
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.relay.isBrowsableRelayUrl
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.relay.relayHostOf
import com.umbra.app.domain.repository.BlockedRelaysRepository
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.MuteListRepository
import com.umbra.app.domain.repository.RelayRepository
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.usecase.ObserveHomeFeedFilterUseCase
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import com.umbra.app.ui.common.InteractionActionsCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Where the relay page's own connection stands. */
enum class RelayFeedConnection { CONNECTING, CONNECTED, UNREACHABLE }

@Immutable
data class RelayFeedState(
    val relayUrl: String,
    /** The relay's NIP-11 name when it's on the user's list and has one, else its host. */
    val name: String,
    /** False when the page dialed the relay itself, just for reading, outside the relay list. */
    val isInRelayList: Boolean = true,
    /** Not a ws:// or wss:// relay Umbra may dial (a local-network address, a bad link). */
    val isBrowsable: Boolean = true,
    /** The user blocked the relay, so the page doesn't connect to it. */
    val isBlocked: Boolean = false,
    val connection: RelayFeedConnection = RelayFeedConnection.CONNECTING,
    val notes: List<Event> = emptyList(),
    val profiles: Map<String, UserProfile> = emptyMap(),
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    /** Paging back found nothing older in the span it searches. */
    val olderExhausted: Boolean = false
)

/**
 * One relay's top-level notes, read from that relay only: a channel pinned to it
 * ([EventRepository.subscribeRelayChannel]), read back from the cache by delivering relay
 * ([EventRepository.observeEventsSeenOn]). A relay outside the user's connected set is dialed over
 * Tor while the page is open and closed when it goes away. Mutes and every feed exclusion still
 * apply: the ingest gate drops what Home's filters hide, and the page re-checks at render, veiling
 * an #nsfw note that a hashtag page let into the cache.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class RelayFeedViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val eventRepository: EventRepository,
    private val userRepository: UserRepository,
    private val userPreferences: UserPreferences,
    relayRepository: RelayRepository,
    muteListRepository: MuteListRepository,
    private val trackReferencedAuthor: TrackReferencedAuthorUseCase,
    private val videoCacheDataSourceProvider: VideoCacheDataSourceProvider,
    observeHomeFeedFilter: ObserveHomeFeedFilterUseCase,
    coordinatorFactory: InteractionActionsCoordinator.Factory,
    blockedRelaysRepository: BlockedRelaysRepository
) : ViewModel() {

    private val relayUrl: String = normalizeRelayUrl(checkNotNull(savedStateHandle.get<String>("url")))
    private val channelId = NostrChannels.relayFeed(relayUrl)
    private val actions = coordinatorFactory.create(viewModelScope)

    private val _state = MutableStateFlow(
        RelayFeedState(relayUrl = relayUrl, name = relayHostOf(relayUrl), isBrowsable = isBrowsableRelayUrl(relayUrl))
    )
    val state: StateFlow<RelayFeedState> = _state.asStateFlow()

    private val _shareUrl = MutableSharedFlow<String>()
    val shareUrl: SharedFlow<String> = _shareUrl.asSharedFlow()

    val userRepositoryPublic: UserRepository get() = userRepository
    val mediaDataSourceFactory get() = videoCacheDataSourceProvider.getCacheDataSourceFactory()

    // How many of the newest cached notes from this relay the page reads; each page grows it, or
    // the older notes a page brings would arrive outside the window and never show.
    private val window = MutableStateFlow(INITIAL_WINDOW)

    private var oldestSeenAt: Long? = null
    private var pagedFrom: Long? = null
    private var emptyPages = 0
    private var olderPageTimeout: Job? = null

    // The connection watch of the open channel; cancelled when the relay gets blocked.
    private var connectionJob: Job? = null

    init {
        if (_state.value.isBrowsable) start(relayRepository, muteListRepository, observeHomeFeedFilter, blockedRelaysRepository)
    }

    private fun start(
        relayRepository: RelayRepository,
        muteListRepository: MuteListRepository,
        observeHomeFeedFilter: ObserveHomeFeedFilterUseCase,
        blockedRelaysRepository: BlockedRelaysRepository
    ) {
        // A blocked relay is never dialed: the channel opens only while the relay isn't blocked,
        // and closes (dropping a connection the page made) the moment it is.
        viewModelScope.launch {
            blockedRelaysRepository.blockedRelays
                .map { relayUrl in it }
                .distinctUntilChanged()
                .collect { blocked ->
                    _state.update { it.copy(isBlocked = blocked) }
                    if (blocked) closeChannel() else openChannel()
                }
        }
        viewModelScope.launch {
            relayRepository.getAllRelays()
                .map { relays -> relays.firstOrNull { normalizeRelayUrl(it.url) == relayUrl } }
                .distinctUntilChanged()
                .collect { relay ->
                    _state.update {
                        it.copy(
                            name = relay?.relayInfo?.name?.takeIf(String::isNotBlank) ?: relayHostOf(relayUrl),
                            isInRelayList = relay != null && relay.isEnabled
                        )
                    }
                }
        }
        val me = userPreferences.getPublicKey()
        val mutes = if (me.isNullOrBlank()) flowOf(null) else muteListRepository.getMuteList(me)
        viewModelScope.launch {
            combine(
                window.flatMapLatest { limit -> eventRepository.observeEventsSeenOn(relayUrl, setOf(Event.KIND_TEXT_NOTE), limit) },
                mutes,
                observeHomeFeedFilter()
            ) { seen, muteList, filter ->
                val shown = seen.filter { note ->
                    !note.isFromFuture() && FeedTimeline.NOTES.admits(note) && explicitPageShows(note, tag = null, filter, muteList)
                }
                seen.minOfOrNull { it.createdAt } to shown
            }.collect { (oldest, notes) ->
                val authors = notes.mapTo(HashSet()) { it.pubkey.lowercase() }
                val profiles = userRepository.getProfilesByPubkey(authors)
                authors.filterNot { it in profiles }.forEach { trackReferencedAuthor(it) }
                // Paging anchors on the oldest note in the window, replies and hidden notes
                // included, so a page that brings only those still moves the search back.
                val pageArrived = oldest != null && pagedFrom.let { it != null && oldest < it }
                oldestSeenAt = oldest
                _state.update { current ->
                    current.copy(
                        notes = notes,
                        profiles = profiles,
                        isLoading = current.isLoading && notes.isEmpty(),
                        isLoadingMore = current.isLoadingMore && !pageArrived
                    )
                }
            }
        }
    }

    private fun openChannel() {
        _state.update { it.copy(connection = RelayFeedConnection.CONNECTING, isLoading = it.notes.isEmpty()) }
        eventRepository.subscribeRelayChannel(
            channelId,
            relayUrl,
            listOf(EventFilter(kinds = setOf(Event.KIND_TEXT_NOTE), limit = FETCH_LIMIT))
        )
        val connected = eventRepository.observeConnectedRelayUrls()
            .map { urls -> urls.any { normalizeRelayUrl(it) == relayUrl } }
            .distinctUntilChanged()
        connectionJob?.cancel()
        connectionJob = viewModelScope.launch {
            launch {
                // Tor circuits are slow to build; a relay that hasn't answered by then is reported
                // unreachable, and the page still switches over if it connects later.
                val reached = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { connected.first { it } } != null
                if (!reached) _state.update { it.copy(connection = RelayFeedConnection.UNREACHABLE, isLoading = false) }
                connected.collect { isConnected ->
                    if (isConnected) {
                        _state.update { it.copy(connection = RelayFeedConnection.CONNECTED) }
                    } else if (_state.value.connection == RelayFeedConnection.CONNECTED) {
                        _state.update { it.copy(connection = RelayFeedConnection.CONNECTING) }
                    }
                }
            }
            launch {
                connected.first { it }
                delay(FIRST_ANSWER_GRACE_MS)
                _state.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun closeChannel() {
        connectionJob?.cancel()
        connectionJob = null
        olderPageTimeout?.cancel()
        eventRepository.clearChannel(channelId)
        _state.update { it.copy(isLoading = false, isLoadingMore = false) }
    }

    /**
     * Asks the relay for the page of notes just older than the oldest one it delivered. A page that
     * brings nothing older doesn't end paging: the next continues where it ended with twice the
     * window ([nextBackwardPage]); after [MAX_EMPTY_PAGES] such pages the relay is taken to have
     * nothing older.
     */
    fun loadOlder() {
        val current = _state.value
        if (current.isBlocked || current.isLoading || current.isLoadingMore || current.olderExhausted) return
        val oldest = oldestSeenAt ?: return
        if (oldest != pagedFrom) {
            pagedFrom = oldest
            emptyPages = 0
        }
        val page = nextBackwardPage(
            fromSecs = oldest,
            emptyPagesSoFar = emptyPages,
            baseWindowSecs = OLDER_PAGE_WINDOW_SECS,
            maxPages = MAX_EMPTY_PAGES
        )
        if (page == null) {
            _state.update { it.copy(olderExhausted = true) }
            return
        }
        emptyPages++
        _state.update { it.copy(isLoadingMore = true) }
        window.update { (it + FETCH_LIMIT).coerceAtMost(MAX_WINDOW) }
        eventRepository.loadOlderEvents(channelId, page.until, windowSeconds = page.windowSeconds, limit = FETCH_LIMIT)
        olderPageTimeout?.cancel()
        olderPageTimeout = viewModelScope.launch {
            delay(OLDER_PAGE_TIMEOUT_MS)
            _state.update { it.copy(isLoadingMore = false) }
        }
    }

    fun currentUserPubkey(): String? = userPreferences.getPublicKey()

    fun like(event: Event, content: String, emoji: CustomEmoji?): Boolean {
        if (!actions.canSignEvents()) return false
        viewModelScope.launch {
            actions.requestSignAndPublish(
                NostrEventBuilder.reaction(event, content, emoji, relayUrl),
                userPreferences.getPublicKey()
            )
        }
        return true
    }

    fun repost(event: Event) {
        if (!actions.canSignEvents()) return
        viewModelScope.launch {
            actions.requestSignAndPublish(NostrEventBuilder.repost(event, relayUrl), userPreferences.getPublicKey())
        }
    }

    fun share(event: Event) {
        viewModelScope.launch { _shareUrl.emit(actions.buildShareUrl(event.id)) }
    }

    fun eventJson(event: Event): String = actions.getEventJson(event)

    override fun onCleared() {
        eventRepository.clearChannel(channelId)
    }

    private companion object {
        const val FETCH_LIMIT = 100
        const val INITIAL_WINDOW = 300
        // Bounded like the home feed's render window; the event cache is bounded anyway.
        const val MAX_WINDOW = 2_000
        // A busy relay fills a day quickly; a quiet one is searched further back on each empty page.
        const val OLDER_PAGE_WINDOW_SECS = 24L * 60 * 60
        // Empty pages from one note before giving up: 1, 2, 4, 8, 16, 32 and 64 days back to back,
        // about four months — every window stays under loadOlderEvents' 365-day page cap.
        const val MAX_EMPTY_PAGES = 7
        // A page retries once after 15 s (EventRepositoryImpl), so give it both attempts.
        const val OLDER_PAGE_TIMEOUT_MS = 32_000L
        const val CONNECT_TIMEOUT_MS = 45_000L
        // After connecting, how long an empty page shows "loading" before it says the relay has
        // nothing (the REQ goes out on connect; a Tor round trip plus the relay's answer).
        const val FIRST_ANSWER_GRACE_MS = 15_000L
    }
}
