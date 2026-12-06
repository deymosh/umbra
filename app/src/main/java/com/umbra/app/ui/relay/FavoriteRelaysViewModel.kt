package com.umbra.app.ui.relay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.favoriteRelayEdit
import com.umbra.app.domain.nip51.favoriteRelaysOf
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.usecase.ObserveFavoriteRelaysUseCase
import com.umbra.app.ui.common.InteractionActionsCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The star on a relay's page and its details: the user's NIP-51 favourite relays (kind 10012,
 * public `relay` tags), which Home's feed switcher lists. Starring publishes a new list through
 * the signer, so read-only sessions only see the state.
 */
@HiltViewModel
class FavoriteRelaysViewModel @Inject constructor(
    observeFavoriteRelays: ObserveFavoriteRelaysUseCase,
    private val userPreferences: UserPreferences,
    coordinatorFactory: InteractionActionsCoordinator.Factory
) : ViewModel() {

    private val actions = coordinatorFactory.create(viewModelScope)

    private val list: StateFlow<Event?> = observeFavoriteRelays().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Normalized URLs of the favourite relays. */
    val favorites: StateFlow<Set<String>> = list
        .map { favoriteRelaysOf(it).toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val canEdit: Boolean get() = actions.canSignEvents()

    /** Stars [relayUrl], or takes the star off when it is already a favourite. */
    fun toggle(relayUrl: String) {
        if (!actions.canSignEvents()) return
        val favorite = normalizeRelayUrl(relayUrl) !in favorites.value
        actions.requestSignAndPublish(
            buildEventJson = {
                actions.buildListEdit(Event.KIND_FAVORITE_RELAYS, favoriteRelayEdit(list.value, relayUrl, favorite), fallbackValues = emptySet())
            },
            currentUserHex = userPreferences.getPublicKey()
        )
    }
}
