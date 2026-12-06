package com.umbra.app.ui.engagement

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.engagement.NoteEngagers
import com.umbra.app.domain.engagement.engagerFilters
import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.MuteListRepository
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import com.umbra.app.ui.common.ImmutableMapSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The three lists an engagers sheet can show, in tab order. */
enum class EngagementTab { REACTIONS, REPOSTS, ZAPS }

@Immutable
data class EngagersUiState(
    val noteId: String? = null,
    val tab: EngagementTab = EngagementTab.REACTIONS,
    val engagers: NoteEngagers = NoteEngagers(),
    val profiles: ImmutableMapSnapshot<String, UserProfile> = ImmutableMapSnapshot(),
    /** True until the relays have answered the sheet's REQ (or stopped trying). */
    val loading: Boolean = true
)

/**
 * Backs the who-reacted / reposted / zapped sheet for one note. While open, the sheet keeps its
 * own REQ for every reaction, repost and zap receipt on the note, of any age, so the list isn't
 * limited to what the screen behind it happened to fetch. People the user muted are left out.
 */
@HiltViewModel
class EngagersViewModel @Inject constructor(
    private val eventRepository: EventRepository,
    private val userRepository: UserRepository,
    private val muteListRepository: MuteListRepository,
    private val userPreferences: UserPreferences,
    private val trackReferencedAuthor: TrackReferencedAuthorUseCase
) : ViewModel() {

    private val _state = MutableStateFlow(EngagersUiState())
    val state: StateFlow<EngagersUiState> = _state.asStateFlow()

    private var channel: String? = null
    private var jobs: List<Job> = emptyList()
    private val requestedProfiles = HashSet<String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun open(noteId: String, tab: EngagementTab) {
        val id = noteId.lowercase()
        if (_state.value.noteId == id) {
            selectTab(tab)
            return
        }
        close()
        _state.value = EngagersUiState(noteId = id, tab = tab)
        val channelId = NostrChannels.engagers(id)
        channel = channelId
        eventRepository.subscribeChannel(channelId, engagerFilters(id))
        val muted = userPreferences.getPublicKeyFlow().flatMapLatest { pubkey ->
            if (pubkey.isNullOrBlank()) flowOf(emptySet()) else muteListRepository.getMuteList(pubkey).map { it?.mutedPubkeys.orEmpty() }
        }
        jobs = listOf(
            viewModelScope.launch {
                combine(eventRepository.observeNoteEngagers(id), muted) { engagers, mutedPubkeys ->
                    if (mutedPubkeys.isEmpty()) engagers else engagers.copy(
                        reactions = engagers.reactions.filterNot { it.pubkey in mutedPubkeys },
                        reposts = engagers.reposts.filterNot { it.pubkey in mutedPubkeys },
                        zaps = engagers.zaps.filterNot { it.pubkey in mutedPubkeys }
                    )
                }.collect { engagers ->
                    _state.update { it.copy(engagers = engagers) }
                    loadProfiles(engagers)
                }
            },
            viewModelScope.launch {
                eventRepository.awaitChannelEoseOrTimeout(channelId, LOAD_TIMEOUT_MS)
                _state.update { it.copy(loading = false) }
            }
        )
    }

    fun selectTab(tab: EngagementTab) = _state.update { it.copy(tab = tab) }

    /** Profiles for everyone listed; unknown ones are looked up once and read again shortly after. */
    private suspend fun loadProfiles(engagers: NoteEngagers) {
        val pubkeys = (
            engagers.reactions.map { it.pubkey } +
                engagers.reposts.map { it.pubkey } +
                engagers.zaps.filterNot { it.anonymous }.map { it.pubkey }
            ).distinct()
        val known = _state.value.profiles
        val wanted = pubkeys.filter { known[it] == null }
        if (wanted.isEmpty()) return
        val found = userRepository.getProfilesByPubkey(wanted)
        if (found.isNotEmpty()) _state.update { it.copy(profiles = it.profiles + found) }
        val missing = wanted.filter { it !in found && requestedProfiles.add(it) }
        if (missing.isEmpty()) return
        missing.forEach { trackReferencedAuthor(it) }
        viewModelScope.launch {
            delay(PROFILE_RETRY_MS)
            val late = userRepository.getProfilesByPubkey(missing)
            if (late.isNotEmpty()) _state.update { it.copy(profiles = it.profiles + late) }
        }
    }

    fun close() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        channel?.let(eventRepository::clearChannel)
        channel = null
        requestedProfiles.clear()
        _state.value = EngagersUiState()
    }

    override fun onCleared() = close()

    private companion object {
        const val LOAD_TIMEOUT_MS = 10_000L
        const val PROFILE_RETRY_MS = 3_000L
    }
}

/** How many people [tab] lists. */
internal fun NoteEngagers.countFor(tab: EngagementTab): Int = when (tab) {
    EngagementTab.REACTIONS -> reactions.size
    EngagementTab.REPOSTS -> reposts.size
    EngagementTab.ZAPS -> zaps.size
}
