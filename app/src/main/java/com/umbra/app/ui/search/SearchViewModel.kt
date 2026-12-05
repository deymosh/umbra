package com.umbra.app.ui.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.media.VideoCacheDataSourceProvider
import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.nip21.NostrUriEntity
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.MuteListRepository
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.search.HashtagSuggestion
import com.umbra.app.domain.search.MIN_SEARCH_QUERY_LENGTH
import com.umbra.app.domain.search.RecentSearches
import com.umbra.app.domain.search.directSearchTarget
import com.umbra.app.domain.search.hashtagSuggestions
import com.umbra.app.domain.search.rankProfileMatches
import com.umbra.app.domain.usecase.ObserveFollowedHashtagsUseCase
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import com.umbra.app.ui.common.ImmutableMapSnapshot
import com.umbra.app.ui.common.InteractionActionsCoordinator
import com.umbra.app.ui.common.toImmutableSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SearchSection { People, Notes, Hashtags }

@Immutable
data class SearchState(
    val query: String = "",
    val section: SearchSection = SearchSection.People,
    /** Newest first; shown while the query is blank. */
    val recent: List<String> = emptyList(),
    /** A pasted npub/nprofile/note/nevent, opened directly instead of searched. */
    val directTarget: NostrUriEntity? = null,
    val people: List<UserProfile> = emptyList(),
    val notes: List<Event> = emptyList(),
    val noteAuthors: ImmutableMapSnapshot<String, UserProfile> = ImmutableMapSnapshot(),
    val hashtags: List<HashtagSuggestion> = emptyList()
)

/**
 * The Search tab: people (cached profiles plus a NIP-50 kind-0 search), notes (cached notes plus
 * a NIP-50 note search) and hashtags. Relay searches run only while the tab is on screen and the
 * query has settled; leaving the tab closes both REQs but keeps the results shown. Recent queries
 * are kept in [UserPreferences] (encrypted, wiped on logout).
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val eventRepository: EventRepository,
    private val userRepository: UserRepository,
    private val userPreferences: UserPreferences,
    private val muteListRepository: MuteListRepository,
    observeFollowedHashtags: ObserveFollowedHashtagsUseCase,
    private val trackReferencedAuthor: TrackReferencedAuthorUseCase,
    private val videoCacheDataSourceProvider: VideoCacheDataSourceProvider,
    coordinatorFactory: InteractionActionsCoordinator.Factory
) : ViewModel() {

    private val actions = coordinatorFactory.create(viewModelScope)
    private val query = savedStateHandle.getStateFlow(KEY_QUERY, "")
    private val section = savedStateHandle.getStateFlow(KEY_SECTION, SearchSection.People)
    private val onScreen = MutableStateFlow(false)
    private val results = MutableStateFlow(Results())

    private data class Results(
        val people: List<UserProfile> = emptyList(),
        val notes: List<Event> = emptyList(),
        val noteAuthors: Map<String, UserProfile> = emptyMap()
    )

    val state: StateFlow<SearchState> = combine(
        query,
        section,
        userPreferences.getRecentSearchesFlow(),
        results,
        observeFollowedHashtags().onStart { emit(emptySet()) }
    ) { query, section, recent, results, followed ->
        SearchState(
            query = query,
            section = section,
            recent = recent,
            directTarget = directSearchTarget(query),
            people = results.people,
            notes = results.notes,
            noteAuthors = results.noteAuthors.toImmutableSnapshot(),
            hashtags = hashtagSuggestions(query, followed, results.notes.flatMap { it.getHashtags() })
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchState(query = query.value))

    private val _shareUrl = MutableSharedFlow<String>()
    val shareUrl: SharedFlow<String> = _shareUrl.asSharedFlow()

    val userRepositoryPublic: UserRepository get() = userRepository
    val mediaDataSourceFactory get() = videoCacheDataSourceProvider.getCacheDataSourceFactory()

    init {
        viewModelScope.launch {
            combine(onScreen, query.debounce(DEBOUNCE_MS).map { it.trim() }) { visible, query -> query.takeIf { visible } }
                .distinctUntilChanged()
                .collectLatest { settled ->
                    when {
                        // Off screen: stop asking relays, keep what is shown.
                        settled == null -> closeRelaySearches()
                        settled.length < MIN_SEARCH_QUERY_LENGTH || directSearchTarget(settled) != null -> {
                            closeRelaySearches()
                            results.value = Results()
                        }
                        else -> coroutineScope {
                            launch { observePeople(settled) }
                            launch { observeNotes(settled) }
                        }
                    }
                }
        }
    }

    private suspend fun observePeople(query: String) {
        // "@alice" means the person alice: no name or NIP-05 carries the at sign.
        val term = query.removePrefix("@").trim()
        if (term.length < MIN_SEARCH_QUERY_LENGTH) {
            eventRepository.clearChannel(NostrChannels.PEOPLE_SEARCH)
            results.update { it.copy(people = emptyList()) }
            return
        }
        eventRepository.searchProfiles(term)
        userRepository.observeProfileSearch(term, PEOPLE_LIMIT).collect { profiles ->
            results.update { it.copy(people = rankProfileMatches(query, profiles)) }
        }
    }

    private suspend fun observeNotes(query: String) {
        val me = userPreferences.getPublicKey()
        val mutes = if (me.isNullOrBlank()) flowOf(null) else muteListRepository.getMuteList(me)
        combine(eventRepository.searchNotes(query), mutes) { notes, muteList ->
            notes.filterNot { it.isFromFuture() || muteList?.hides(it) == true }
        }.collect { notes ->
            val authors = notes.map { it.pubkey.lowercase() }.toSet()
            val profiles = userRepository.getProfilesByPubkey(authors)
            authors.filterNot { it in profiles }.forEach { trackReferencedAuthor(it) }
            results.update { it.copy(notes = notes, noteAuthors = profiles) }
        }
    }

    private fun closeRelaySearches() {
        eventRepository.clearChannel(NostrChannels.SEARCH)
        eventRepository.clearChannel(NostrChannels.PEOPLE_SEARCH)
    }

    /** The tab came on screen or left it; relay searches only run while it is showing. */
    fun setOnScreen(visible: Boolean) {
        onScreen.value = visible
    }

    fun setQuery(value: String) {
        savedStateHandle[KEY_QUERY] = value
    }

    fun selectSection(value: SearchSection) {
        savedStateHandle[KEY_SECTION] = value
    }

    /** Keeps the current query in recent searches: the user submitted it or opened a result. */
    fun commitQuery() {
        val current = query.value
        if (current.isBlank()) return
        userPreferences.setRecentSearches(RecentSearches.add(userPreferences.getRecentSearchesFlow().value, current))
    }

    fun useRecent(value: String) {
        setQuery(value)
        commitQuery()
    }

    fun removeRecent(value: String) {
        userPreferences.setRecentSearches(RecentSearches.remove(userPreferences.getRecentSearchesFlow().value, value))
    }

    fun clearRecent() {
        userPreferences.setRecentSearches(emptyList())
    }

    /** Remembers the query and the identifier's relay hints before the screen opens it. */
    fun openDirectTarget(target: NostrUriEntity) {
        val relays = when (target) {
            is NostrUriEntity.Profile -> target.relays
            is NostrUriEntity.Note -> target.relays
            is NostrUriEntity.Address -> target.relays
        }
        if (relays.isNotEmpty()) userRepository.discoverRelayHints(relays)
        commitQuery()
    }

    fun currentUserPubkey(): String? = userPreferences.getPublicKey()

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

    private suspend fun relayHint(eventId: String): String =
        eventRepository.getEventRelays(eventId).firstOrNull() ?: ""

    fun share(event: Event) {
        viewModelScope.launch { _shareUrl.emit(actions.buildShareUrl(event.id)) }
    }

    fun eventJson(event: Event): String = actions.getEventJson(event)

    override fun onCleared() {
        closeRelaySearches()
    }

    private companion object {
        const val KEY_QUERY = "query"
        const val KEY_SECTION = "section"
        // Typing pauses this long before relays are asked.
        const val DEBOUNCE_MS = 350L
        const val PEOPLE_LIMIT = 40
    }
}
