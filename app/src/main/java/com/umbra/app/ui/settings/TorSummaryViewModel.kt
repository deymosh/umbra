package com.umbra.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Settings' Tor row: which client carries the traffic and, for the built-in one, which bridge. */
@HiltViewModel
class TorSummaryViewModel @Inject constructor(
    torPreferences: TorPreferences
) : ViewModel() {

    data class TorSummary(val source: TorSource, val bridgeMode: BridgeMode)

    val summary: StateFlow<TorSummary> = combine(
        torPreferences.observeTorSource(),
        torPreferences.observeTorSettings(),
        ::summarize
    ).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        summarize(torPreferences.observeTorSource().value, torPreferences.observeTorSettings().value)
    )
}

private fun summarize(source: TorSource, settings: TorSettings) = TorSummaryViewModel.TorSummary(
    source = source,
    bridgeMode = if (source == TorSource.EMBEDDED && settings.usesBridges) settings.bridgeMode else BridgeMode.OFF
)
