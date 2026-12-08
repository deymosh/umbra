package com.umbra.app.ui.tor

import com.umbra.app.domain.tor.TorRuntimeState
import com.umbra.app.domain.tor.TorRuntimeStatus
import com.umbra.app.domain.tor.TorSource
import org.junit.Assert.assertEquals
import org.junit.Test

class TorStateMappingTest {

    private fun runtime(status: TorRuntimeStatus, source: TorSource, ready: Boolean = false, percent: Int? = null) =
        TorRuntimeState(status, networkAvailable = true, host = "127.0.0.1", port = 9050, ready = ready, source = source, bootstrapPercent = percent)

    @Test
    fun `given the built-in client bootstrapping then the gate shows its progress`() {
        assertEquals(
            TorState.Starting(TorSource.EMBEDDED, 45),
            runtime(TorRuntimeStatus.STARTING_TOR, TorSource.EMBEDDED, percent = 45).toTorState()
        )
    }

    @Test
    fun `given Tor unreachable then the gate names the failure of the chosen client`() {
        assertEquals(TorState.WaitingForOrbot, runtime(TorRuntimeStatus.WAITING_FOR_TOR, TorSource.ORBOT).toTorState())
        assertEquals(TorState.EmbeddedFailed, runtime(TorRuntimeStatus.WAITING_FOR_TOR, TorSource.EMBEDDED).toTorState())
    }

    @Test
    fun `given a ready runtime then the gate is connected whatever the source`() {
        assertEquals(TorState.Connected, runtime(TorRuntimeStatus.READY, TorSource.EMBEDDED, ready = true).toTorState())
        assertEquals(TorState.Connected, runtime(TorRuntimeStatus.READY, TorSource.ORBOT, ready = true).toTorState())
    }

    @Test
    fun `given an unknown stored source then the built-in client is used`() {
        assertEquals(TorSource.EMBEDDED, TorSource.fromStored(null))
        assertEquals(TorSource.EMBEDDED, TorSource.fromStored("SOMETHING_ELSE"))
        assertEquals(TorSource.ORBOT, TorSource.fromStored("ORBOT"))
    }
}
