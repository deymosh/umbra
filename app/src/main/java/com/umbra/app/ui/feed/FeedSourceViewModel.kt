package com.umbra.app.ui.feed

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.feed.FeedFilter
import com.umbra.app.domain.feed.FeedSource
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.ListSet
import com.umbra.app.domain.nip51.favoriteRelaysOf
import com.umbra.app.domain.relay.relayHostOf
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.repository.FeedRepository
import com.umbra.app.domain.usecase.ObserveFavoriteRelaysUseCase
import com.umbra.app.domain.usecase.ObserveFollowedHashtagsUseCase
import com.umbra.app.domain.usecase.ObserveOwnListSetsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What Home's top bar calls the feed it shows. */
@Immutable
sealed interface FeedTitle {
    /** A saved filter's own name. */
    data class Named(val name: String) : FeedTitle

    data class Hashtag(val tag: String) : FeedTitle

    /** Several filters active at once (set up in Filters). */
    data class Filters(val count: Int) : FeedTitle

    /** No filter active: every relay's notes. */
    data object Everyone : FeedTitle

    /** A follow set that's no longer among the user's sets. */
    data object MissingList : FeedTitle
}

/**
 * One row of the switcher; [id] is a filter id, a follow-set address or a hashtag. [scoped]: a
 * filter limited to chosen people rather than every relay's notes.
 */
@Immutable
data class FeedChoice(val id: String, val label: String, val selected: Boolean, val scoped: Boolean = false)

@Immutable
data class FeedSwitcherState(
    val title: FeedTitle = FeedTitle.Everyone,
    val filters: List<FeedChoice> = emptyList(),
    val followSets: List<FeedChoice> = emptyList(),
    val hashtags: List<FeedChoice> = emptyList(),
    /** Favourite relays (NIP-51 kind 10012); [FeedChoice.id] is the relay URL. Picking one opens
     * that relay's page rather than switching Home. */
    val relays: List<FeedChoice> = emptyList()
) {
    /** Nothing to switch to or open: the title is shown without the switcher affordance. */
    val canSwitch: Boolean get() = filters.size + followSets.size + hashtags.size > 1 || relays.isNotEmpty()
}

/**
 * Home's feed-source switcher: the user's saved filters, then their follow sets (NIP-51 kind
 * 30000), then the hashtags they follow (NIP-51 interests), then their favourite relays (NIP-51
 * kind 10012), which open a relay page. A read-only session has no follows, so it's offered only
 * the filters that don't depend on them.
 */
@HiltViewModel
class FeedSourceViewModel @Inject constructor(
    private val feedRepository: FeedRepository,
    userPreferences: UserPreferences,
    observeOwnListSets: ObserveOwnListSetsUseCase,
    observeFollowedHashtags: ObserveFollowedHashtagsUseCase,
    observeFavoriteRelays: ObserveFavoriteRelaysUseCase
) : ViewModel() {

    val state: StateFlow<FeedSwitcherState> = combine(
        feedRepository.getAllFilters(),
        feedRepository.observeFeedSource(),
        observeOwnListSets(Event.KIND_FOLLOW_SET),
        combine(observeFollowedHashtags(), observeFavoriteRelays(), ::Pair),
        userPreferences.getPublicKeyFlow()
    ) { filters, source, sets, (hashtags, favoriteRelays), _ ->
        feedSwitcherState(
            filters, source, sets, hashtags,
            canHaveFollows = userPreferences.canSignWithAmber(),
            favoriteRelays = favoriteRelaysOf(favoriteRelays)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedSwitcherState())

    fun selectFilter(id: String) {
        viewModelScope.launch { feedRepository.selectFilter(id) }
    }

    fun selectFollowSet(address: String) {
        viewModelScope.launch { feedRepository.setFeedSource(FeedSource.FollowSet(address)) }
    }

    fun selectHashtag(tag: String) {
        viewModelScope.launch { feedRepository.setFeedSource(FeedSource.Hashtag(tag.lowercase())) }
    }
}

internal fun feedSwitcherState(
    filters: List<FeedFilter>,
    source: FeedSource,
    sets: List<ListSet>,
    hashtags: Set<String>,
    canHaveFollows: Boolean,
    favoriteRelays: List<String> = emptyList()
): FeedSwitcherState {
    val active = filters.filter { it.isActive }
    val onFilters = source == FeedSource.Filters
    val title = when (source) {
        is FeedSource.Hashtag -> FeedTitle.Hashtag(source.tag)
        is FeedSource.FollowSet -> sets.firstOrNull { it.coordinate.toString() == source.address }
            ?.let { FeedTitle.Named(it.title) } ?: FeedTitle.MissingList
        FeedSource.Filters -> when (active.size) {
            0 -> FeedTitle.Everyone
            1 -> FeedTitle.Named(active.single().name)
            else -> FeedTitle.Filters(active.size)
        }
    }
    val offeredFilters = if (canHaveFollows) filters else filters.filter { !it.isScoped || it.isActive }
    return FeedSwitcherState(
        title = title,
        filters = offeredFilters.map { FeedChoice(it.id, it.name, selected = onFilters && active.size == 1 && it.isActive, scoped = it.isScoped) },
        followSets = if (!canHaveFollows) emptyList() else sets.sortedBy { it.title.lowercase() }.map { set ->
            val address = set.coordinate.toString()
            FeedChoice(address, set.title, selected = source == FeedSource.FollowSet(address))
        },
        hashtags = if (!canHaveFollows) emptyList() else hashtags.map { it.lowercase() }.distinct().sorted().map { tag ->
            FeedChoice(tag, tag, selected = source == FeedSource.Hashtag(tag))
        },
        relays = favoriteRelays.map { url -> FeedChoice(url, relayHostOf(url), selected = false) }
    )
}
