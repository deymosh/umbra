package com.umbra.app.domain.tor

import androidx.compose.runtime.Immutable

enum class TorRuntimeStatus {
    CHECKING,
    WAITING_FOR_NETWORK,
    STARTING_TOR,
    /**
     * Tor isn't reachable: Orbot isn't running, or the built-in client stopped or made no
     * bootstrap progress for too long.
     */
    WAITING_FOR_TOR,
    READY
}

@Immutable
data class TorRuntimeState(
    val status: TorRuntimeStatus,
    val networkAvailable: Boolean,
    val host: String,
    val port: Int,
    val ready: Boolean,
    val source: TorSource = TorSource.DEFAULT,
    /** Bootstrap percentage reported by the built-in client while it starts; null for Orbot. */
    val bootstrapPercent: Int? = null,
    /** How the built-in client reaches the Tor network; [BridgeMode.OFF] for Orbot. */
    val bridgeMode: BridgeMode = BridgeMode.OFF
)
