package com.umbra.app.domain.usecase

import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.repository.RelayRepository
import kotlinx.coroutines.flow.Flow

/**
 * Get all relays as a reactive flow
 */
class GetAllRelaysUseCase(
    private val relayRepository: RelayRepository
) {
    operator fun invoke(): Flow<List<Relay>> = relayRepository.getAllRelays()
}
