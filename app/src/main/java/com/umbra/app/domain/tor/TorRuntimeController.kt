package com.umbra.app.domain.tor

import kotlinx.coroutines.flow.StateFlow

interface TorRuntimeController {
    val state: StateFlow<TorRuntimeState>

    fun start()

    fun stop()

    /**
     * What the running Tor client reports about itself: version, traffic and its built circuits.
     * Null when it isn't connected or doesn't share it — Orbot keeps its control port to itself.
     */
    suspend fun inspect(): TorNetworkSnapshot? = null

    /**
     * Asks Tor for fresh circuits and closes the current ones, so open connections reconnect
     * through new paths. False when the client can't be told (Orbot, or not connected).
     */
    suspend fun newIdentity(): Boolean = false
}
