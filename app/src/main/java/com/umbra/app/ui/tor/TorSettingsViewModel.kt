package com.umbra.app.ui.tor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.R
import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.ParsedBridgeLines
import com.umbra.app.domain.tor.TorNetworkSnapshot
import com.umbra.app.domain.tor.TorRuntimeController
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.domain.tor.parseBridgeLines
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Tor screen: which client carries traffic and, for the built-in one, its bridges and relay
 * rules. Edits collect in a draft that "Apply" saves, which restarts the built-in Tor once
 * instead of once per switch; the client choice applies at once, as it always has.
 */
@HiltViewModel
class TorSettingsViewModel @Inject constructor(
    private val torPreferences: TorPreferences,
    private val torRuntime: TorRuntimeController
) : ViewModel() {

    private val applied = torPreferences.observeTorSettings()
    private val draft = MutableStateFlow(applied.value)

    /** The custom bridge lines box; read into [TorSettingsUiState.parsedCustomBridges]. */
    val customBridgesField = TextFieldState(applied.value.customBridgeText())
    private val bridgesText = snapshotFlow { customBridgesField.text.toString() }
    private val messages = Channel<Int>(Channel.BUFFERED)

    /** One-off confirmations (string resources) the screen shows as a toast. */
    val message: Flow<Int> = messages.receiveAsFlow()

    val state: StateFlow<TorSettingsUiState> = combine(
        combine(torPreferences.observeTorSource(), applied, draft, bridgesText, ::Edits),
        torRuntime.state,
        torRuntime.snapshots()
    ) { edits, runtime, snapshot ->
        TorSettingsUiState(
            source = edits.source,
            applied = edits.applied,
            draft = edits.draft,
            customBridgesText = edits.bridgesText,
            torState = runtime.toTorState(),
            connectedBridgeMode = runtime.bridgeMode,
            snapshot = snapshot
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TorSettingsUiState(
        source = torPreferences.observeTorSource().value,
        applied = applied.value,
        draft = draft.value,
        customBridgesText = customBridgesField.text.toString(),
        torState = torRuntime.state.value.toTorState()
    ))

    private data class Edits(val source: TorSource, val applied: TorSettings, val draft: TorSettings, val bridgesText: String)

    fun selectSource(source: TorSource) = torPreferences.setTorSource(source)

    fun edit(transform: (TorSettings) -> TorSettings) = draft.update(transform)

    fun discard() = resetDraft()

    fun apply() {
        // Read the field itself, not [state]: its text reaches the state a frame later.
        val current = TorSettingsUiState(
            source = torPreferences.observeTorSource().value,
            applied = applied.value,
            draft = draft.value,
            customBridgesText = customBridgesField.text.toString(),
            torState = TorState.Connected
        )
        if (!current.canApply) return
        torPreferences.setTorSettings(current.effectiveDraft)
        resetDraft()
    }

    private fun resetDraft() {
        draft.value = applied.value
        customBridgesField.setTextAndPlaceCursorAtEnd(applied.value.customBridgeText())
    }

    private fun TorSettings.customBridgeText() = customBridges.joinToString("\n")

    fun newIdentity() {
        viewModelScope.launch {
            messages.send(if (torRuntime.newIdentity()) R.string.tor_new_identity_done else R.string.tor_new_identity_failed)
        }
    }
}

@Immutable
data class TorSettingsUiState(
    val source: TorSource,
    val applied: TorSettings,
    val draft: TorSettings,
    val customBridgesText: String,
    val torState: TorState,
    val connectedBridgeMode: BridgeMode = BridgeMode.OFF,
    val snapshot: TorNetworkSnapshot? = null
) {
    val parsedCustomBridges: ParsedBridgeLines = parseBridgeLines(customBridgesText)

    /** The draft as it would be saved: custom bridges taken from the text box's valid lines. */
    val effectiveDraft: TorSettings = draft.copy(customBridges = parsedCustomBridges.valid.map { it.raw })

    val pendingChanges: Int = countChanges(applied, effectiveDraft)

    /** Custom bridges chosen but none usable, or some lines unreadable: nothing to apply yet. */
    val customBridgesBlocking: Boolean = draft.bridgeMode == BridgeMode.CUSTOM &&
        (parsedCustomBridges.valid.isEmpty() || parsedCustomBridges.invalid.isNotEmpty())

    val canApply: Boolean = pendingChanges > 0 && !customBridgesBlocking
}

private fun countChanges(a: TorSettings, b: TorSettings): Int = listOf(
    a.bridgeMode != b.bridgeMode,
    a.customBridges != b.customBridges,
    a.excludedCountries != b.excludedCountries,
    a.exitCountries != b.exitCountries,
    a.strictNodes != b.strictNodes,
    a.firewallPortsOnly != b.firewallPortsOnly,
    a.useIpv6 != b.useIpv6,
    a.reducedPadding != b.reducedPadding,
    a.isolateDestinations != b.isolateDestinations
).count { it }

private const val SNAPSHOT_POLL_MS = 3_000L

/**
 * Polls [TorRuntimeController.inspect] while the built-in client is connected, for screens that
 * show live circuits and traffic; collected through `WhileSubscribed`, so it stops off screen.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TorRuntimeController.snapshots(): Flow<TorNetworkSnapshot?> = state
    .map { it.ready && it.source == TorSource.EMBEDDED }
    .distinctUntilChanged()
    .flatMapLatest { connected ->
        if (!connected) {
            flowOf(null)
        } else {
            flow {
                while (true) {
                    emit(inspect())
                    delay(SNAPSHOT_POLL_MS)
                }
            }
        }
    }
