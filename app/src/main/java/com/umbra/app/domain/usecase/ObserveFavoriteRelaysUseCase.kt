package com.umbra.app.domain.usecase

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.repository.EventRepository
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * The signed-in user's latest NIP-51 favourite-relays list (kind 10012), read from their own
 * archive, which the login subscription keeps current. Null when there is no list yet or nobody
 * is signed in.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveFavoriteRelaysUseCase @Inject constructor(
    private val eventRepository: EventRepository,
    private val userPreferences: UserPreferences
) {
    operator fun invoke(): Flow<Event?> = userPreferences.getPublicKeyFlow()
        .map { it?.takeIf { key -> key.length == 64 }?.lowercase() }
        .distinctUntilChanged()
        .flatMapLatest { owner ->
            if (owner == null) {
                flowOf(null)
            } else {
                eventRepository.observeEventsByPubkeyAndKind(owner, Event.KIND_FAVORITE_RELAYS, 1).map { it.firstOrNull() }
            }
        }
        .distinctUntilChanged()
}
