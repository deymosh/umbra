package com.umbra.app.ui.tor

import androidx.compose.runtime.Immutable
import com.umbra.app.domain.tor.TorRuntimeState
import com.umbra.app.domain.tor.TorRuntimeStatus
import com.umbra.app.domain.tor.TorSource

@Immutable
sealed interface TorState {
    data class Checking(val source: TorSource) : TorState

    /** [percent] is the built-in client's bootstrap progress; Orbot reports none. */
    data class Starting(val source: TorSource, val percent: Int? = null) : TorState

    data object WaitingForNetwork : TorState

    /** Orbot isn't running. */
    data object WaitingForOrbot : TorState

    /** The built-in client stopped or made no progress for too long. */
    data object EmbeddedFailed : TorState

    data object Connected : TorState
}

internal fun TorRuntimeState.toTorState(): TorState = when {
    ready -> TorState.Connected
    status == TorRuntimeStatus.STARTING_TOR -> TorState.Starting(source, bootstrapPercent)
    status == TorRuntimeStatus.WAITING_FOR_NETWORK -> TorState.WaitingForNetwork
    status == TorRuntimeStatus.CHECKING -> TorState.Checking(source)
    source == TorSource.ORBOT -> TorState.WaitingForOrbot
    else -> TorState.EmbeddedFailed
}
