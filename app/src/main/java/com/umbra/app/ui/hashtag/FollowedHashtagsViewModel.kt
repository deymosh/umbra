package com.umbra.app.ui.hashtag

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.ListEdit
import com.umbra.app.domain.nip51.normalizeHashtag
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.usecase.ObserveFollowedHashtagsUseCase
import com.umbra.app.ui.common.InteractionActionsCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A followed hashtag; [listed] ones sit on the interests list itself and can be unfollowed here. */
@Immutable
data class FollowedHashtag(val tag: String, val listed: Boolean)

@Immutable
data class FollowedHashtagsState(
    val tags: List<FollowedHashtag> = emptyList(),
    val isLoading: Boolean = true,
    val canEdit: Boolean = false
)

/**
 * The hashtags the user follows (NIP-51 interests, kind 10015): what the Following feed and the
 * Home switcher read. Tags named on the list are followed and unfollowed here; ones that only come
 * from the user's interest sets are shown for completeness and edited with those sets.
 */
@HiltViewModel
class FollowedHashtagsViewModel @Inject constructor(
    private val userPreferences: UserPreferences,
    observeFollowedHashtags: ObserveFollowedHashtagsUseCase,
    coordinatorFactory: InteractionActionsCoordinator.Factory
) : ViewModel() {

    private val actions = coordinatorFactory.create(viewModelScope)

    private val _state = MutableStateFlow(FollowedHashtagsState(canEdit = actions.canSignEvents()))
    val state: StateFlow<FollowedHashtagsState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(observeFollowedHashtags.listed(), observeFollowedHashtags()) { listed, all ->
                (listed + all).sorted().map { FollowedHashtag(it, listed = it in listed) }
            }.collect { tags -> _state.update { it.copy(tags = tags, isLoading = false) } }
        }
    }

    /** Adds the hashtag [raw] (with or without its `#`) to the interests list. */
    fun follow(raw: String) {
        val tag = normalizeHashtag(raw) ?: return
        if (_state.value.tags.any { it.tag == tag && it.listed }) return
        edit(ListEdit("t", add = setOf(tag)))
    }

    fun unfollow(tag: String) = edit(ListEdit("t", remove = setOf(tag)))

    private fun edit(edit: ListEdit) {
        if (!actions.canSignEvents()) return
        actions.requestSignAndPublish(
            buildEventJson = { actions.buildListEdit(Event.KIND_INTERESTS_LIST, edit, fallbackValues = emptySet()) },
            currentUserHex = userPreferences.getPublicKey()
        )
    }
}
