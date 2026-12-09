package com.umbra.app.ui.hashtag

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.feed.explicitPageShows
import com.umbra.app.domain.feed.nextBackwardPage
import com.umbra.app.domain.media.VideoCacheDataSourceProvider
import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.EventFilter
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.nip51.ListEdit
import com.umbra.app.domain.nip51.MuteItem
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.MuteListRepository
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.usecase.ObserveFollowedHashtagsUseCase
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class HashtagState(
    val tag: String,
    val notes: List<Event> = emptyList(),
    val profiles: Map<String, UserProfile> = emptyMap(),
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    /** Paging back found nothing older in the span it searches. */
    val olderExhausted: Boolean = false,
    /** The tag is on the user's NIP-51 interests list, so their follows feed shows it too. */
    val isFollowed: Boolean = false,
    /** The tag is on the user's NIP-51 mute list, so its notes are hidden everywhere. */
    val isMuted: Boolean = false,
    /** Following and muting publish list edits, so they need a signer. */
    val canEdit: Boolean = false
)

/**
 * Notes tagged `#tag`, fetched with a dedicated `#t` subscription and read back from the event
 * cache. An explicit visit shows the tag even when the home feed excludes it (the ingest gate lets
 * this channel's notes through too); every other feed exclusion and mute still applies, and #nsfw
 * notes are shown for the note card to veil ([explicitPageShows]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HashtagViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val eventRepository: EventRepository,
    private val userRepository: UserRepository,
    private val userPreferences: UserPreferences,
    muteListRepository: MuteListRepository,
    private val trackReferencedAuthor: TrackReferencedAuthorUseCase,
    private val videoCacheDataSourceProvider: VideoCacheDataSourceProvider,
    observeFollowedHashtags: ObserveFollowedHashtagsUseCase,
    observeHomeFeedFilter: ObserveHomeFeedFilterUseCase,
    coordinatorFactory: InteractionActionsCoordinator.Factory
) : ViewModel() {

    private val tag: String = checkNotNull(savedStateHandle.get<String>("tag")).removePrefix("#").lowercase()
    private val channelId = NostrChannels.hashtag(tag)
    private val actions = coordinatorFactory.create(viewModelScope)

    private val _state = MutableStateFlow(HashtagState(tag = tag, canEdit = actions.canSignEvents()))
    val state: StateFlow<HashtagState> = _state.asStateFlow()

    private val _shareUrl = MutableSharedFlow<String>()
    val shareUrl: SharedFlow<String> = _shareUrl.asSharedFlow()

    val userRepositoryPublic: UserRepository get() = userRepository
    val mediaDataSourceFactory get() = videoCacheDataSourceProvider.getCacheDataSourceFactory()

    // How many of the newest cached notes with the tag the page reads. Each page grows it, or the
    // older notes a page brings would arrive outside the window and never show.
    private val window = MutableStateFlow(INITIAL_WINDOW)

    init {
        viewModelScope.launch {
            observeFollowedHashtags.listed().collect { listed -> _state.update { it.copy(isFollowed = tag in listed) } }
        }
        eventRepository.subscribeChannel(
            channelId,
            listOf(EventFilter(kinds = setOf(Event.KIND_TEXT_NOTE), tagFilters = mapOf("t" to setOf(tag)), limit = FETCH_LIMIT))
        )
        // "No notes" only once the relays had their say: until then an empty cache just means
        // nothing has arrived yet.
        val relaysAnswered = MutableStateFlow(false)
        viewModelScope.launch {
            eventRepository.awaitChannelEoseOrTimeout(channelId, FIRST_PAGE_TIMEOUT_MS)
            relaysAnswered.value = true
        }
        val me = userPreferences.getPublicKey()
        val mutes = if (me.isNullOrBlank()) flowOf(null) else muteListRepository.getMuteList(me)
        viewModelScope.launch {
            combine(
                window.flatMapLatest { limit -> eventRepository.observeEventsWithTag("t", tag, setOf(Event.KIND_TEXT_NOTE), limit) },
                mutes,
                observeHomeFeedFilter(),
                relaysAnswered
            ) { tagged, muteList, filter, answered ->
                val shown = tagged.filter { note -> !note.isFromFuture() && explicitPageShows(note, tag, filter, muteList) }
                PageSnapshot(tagged.minOfOrNull { it.createdAt }, shown, muteList?.mutedHashtags?.contains(tag) == true, answered)
            }.collect { (oldest, notes, isMuted, answered) ->
                val authors = notes.mapTo(HashSet()) { it.pubkey.lowercase() }
                val profiles = userRepository.getProfilesByPubkey(authors)
                authors.filterNot { it in profiles }.forEach { trackReferencedAuthor(it) }
                // Paging anchors on the oldest note in the window, hidden ones included, so a page
                // of muted notes still moves the search back.
                val pageArrived = oldest != null && pagedFrom.let { it != null && oldest < it }
                oldestTaggedAt = oldest
                _state.update { current ->
                    current.copy(
                        notes = notes,
                        profiles = profiles,
                        isMuted = isMuted,
                        isLoading = notes.isEmpty() && !answered,
                        isLoadingMore = current.isLoadingMore && !pageArrived
                    )
                }
            }
        }
    }

    private data class PageSnapshot(val oldest: Long?, val notes: List<Event>, val isMuted: Boolean, val answered: Boolean)

    private var oldestTaggedAt: Long? = null
    private var pagedFrom: Long? = null
    private var emptyPages = 0
    private var olderPageTimeout: Job? = null

    /**
     * Asks relays for the page of `#tag` notes just older than the oldest one cached. A page that
     * brings nothing older (common over Tor: a slow relay, a partial answer) doesn't end paging:
     * the next page continues where it ended with twice the window ([nextBackwardPage]), and
     * only after [MAX_EMPTY_PAGES] such pages is the tag taken to have nothing older.
     */
    fun loadOlder() {
        val current = _state.value
        if (current.isLoading || current.isLoadingMore || current.olderExhausted) return
        val oldest = oldestTaggedAt ?: return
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

    /** Adds the tag to the user's interests list, or takes it off when it is already there. */
    fun toggleFollow() {
        if (!actions.canSignEvents()) return
        val edit = if (_state.value.isFollowed) ListEdit("t", remove = setOf(tag)) else ListEdit("t", add = setOf(tag))
        actions.requestSignAndPublish(
            buildEventJson = { actions.buildListEdit(Event.KIND_INTERESTS_LIST, edit, fallbackValues = emptySet()) },
            currentUserHex = userPreferences.getPublicKey()
        )
    }

    /** Puts the tag on the user's NIP-51 mute list, or takes it off. */
    fun toggleMute() {
        if (!actions.canSignEvents()) return
        actions.editMuteList(MuteItem.Kind.HASHTAG, tag, mute = !_state.value.isMuted)
    }

    fun like(event: Event, content: String, emoji: CustomEmoji?): Boolean {
        if (!actions.canSignEvents()) return false
        viewModelScope.launch {
            actions.requestSignAndPublish(
                NostrEventBuilder.reaction(event, content, emoji, relayHint(event.id)),
                userPreferences.getPublicKey()
            )
        }
        return true
    }

    fun repost(event: Event) {
        if (!actions.canSignEvents()) return
        viewModelScope.launch {
            actions.requestSignAndPublish(
                NostrEventBuilder.repost(event, relayHint(event.id)),
                userPreferences.getPublicKey()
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

    fun share(event: Event) {
        viewModelScope.launch { _shareUrl.emit(actions.buildShareUrl(event.id)) }
    }

    fun eventJson(event: Event): String = actions.getEventJson(event)

    override fun onCleared() {
        eventRepository.clearChannel(channelId)
    }

    private companion object {
        const val FETCH_LIMIT = 200
        // How long the first page waits for the relays' end-of-stored-events before "no notes".
        const val FIRST_PAGE_TIMEOUT_MS = 15_000L
        const val INITIAL_WINDOW = 300
        // Bounded like the home feed's render window; the event cache is bounded anyway.
        const val MAX_WINDOW = 2_000
        // Hashtags are sparse compared to a follow feed, so each page looks back a long way.
        const val OLDER_PAGE_WINDOW_SECS = 90L * 24 * 60 * 60
        // Empty pages from one note before giving up: 90, 180 and 360 days back to back, about
        // 21 months. A fourth would ask for 720 days, past the 365-day page cap loadOlderEvents
        // applies, and leave a gap.
        const val MAX_EMPTY_PAGES = 3
        // A page retries once after 15 s (EventRepositoryImpl), so give it both attempts.
        const val OLDER_PAGE_TIMEOUT_MS = 32_000L
    }
}
