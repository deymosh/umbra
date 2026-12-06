package com.umbra.app.ui.engagement

import androidx.compose.runtime.compositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.engagement.OwnEngagement
import com.umbra.app.domain.repository.EventRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * The notes the signed-in user has reacted to, reposted or zapped, read from their own stored
 * events and the zap receipts for their payments. One app-wide instance fills every note's like,
 * repost and zap chip through [LocalOwnEngagement], so a like made yesterday still shows.
 */
@HiltViewModel
class OwnEngagementViewModel @Inject constructor(
    eventRepository: EventRepository
) : ViewModel() {
    val ownEngagement: StateFlow<OwnEngagement> = eventRepository.observeOwnEngagement()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OwnEngagement())
}

/** What the signed-in user has already done to each note; empty outside the signed-in shell. */
val LocalOwnEngagement = compositionLocalOf { OwnEngagement() }
