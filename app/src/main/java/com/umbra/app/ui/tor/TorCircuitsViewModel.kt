package com.umbra.app.ui.tor

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.R
import com.umbra.app.domain.tor.TorNetworkSnapshot
import com.umbra.app.domain.tor.TorRuntimeController
import com.umbra.app.domain.tor.TorSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The built-in Tor's live circuits, refreshed every few seconds while the screen is shown. */
@HiltViewModel
class TorCircuitsViewModel @Inject constructor(
    private val torRuntime: TorRuntimeController
) : ViewModel() {

    private val messages = Channel<Int>(Channel.BUFFERED)
    val message: Flow<Int> = messages.receiveAsFlow()

    val state: StateFlow<TorCircuitsUiState> = combine(torRuntime.state, torRuntime.snapshots()) { runtime, snapshot ->
        TorCircuitsUiState(source = runtime.source, connected = runtime.ready, snapshot = snapshot)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        TorCircuitsUiState(source = torRuntime.state.value.source, connected = torRuntime.state.value.ready)
    )

    fun newIdentity() {
        viewModelScope.launch {
            messages.send(if (torRuntime.newIdentity()) R.string.tor_new_identity_done else R.string.tor_new_identity_failed)
        }
    }
}

@Immutable
data class TorCircuitsUiState(
    val source: TorSource,
    val connected: Boolean,
    val snapshot: TorNetworkSnapshot? = null
)
