package com.umbra.app.ui.settings

import androidx.lifecycle.ViewModel
import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.TorSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Settings' Tor row: which client carries the traffic. Switching restarts Tor on the new one. */
@HiltViewModel
class TorSettingsViewModel @Inject constructor(
    private val torPreferences: TorPreferences
) : ViewModel() {
    val source: StateFlow<TorSource> = torPreferences.observeTorSource()

    fun select(source: TorSource) = torPreferences.setTorSource(source)
}
