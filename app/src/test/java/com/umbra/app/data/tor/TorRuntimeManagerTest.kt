package com.umbra.app.data.tor

import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.TorRuntimeState
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorRuntimeStatus
import com.umbra.app.domain.tor.TorSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TorRuntimeManagerTest {

    private class FakeBackend(source: TorSource) : TorBackend {
        val events = mutableListOf<String>()
        var failStop = false
        override val state = MutableStateFlow(
            TorRuntimeState(TorRuntimeStatus.CHECKING, networkAvailable = true, host = "127.0.0.1", port = 9050, ready = false, source = source)
        )
        override fun start() { events += "start" }
        override fun stop() {
            events += "stop"
            if (failStop) error("stop failed")
        }
    }

    private val embedded = FakeBackend(TorSource.EMBEDDED)
    private val orbot = FakeBackend(TorSource.ORBOT)
    private val source = MutableStateFlow(TorSource.EMBEDDED)
    private val settings = MutableStateFlow(TorSettings())

    private fun kotlinx.coroutines.test.TestScope.manager() = TorRuntimeManager(
        backendFor = { if (it == TorSource.ORBOT) orbot else embedded },
        source = source as StateFlow<TorSource>,
        scope = backgroundScope,
        settings = settings,
        eraseLocalData = {
            embedded.events += "erase"
            source.value = TorSource.EMBEDDED
            settings.value = TorSettings()
        }
    )

    @Test
    fun `given the embedded source when started then only the embedded backend runs`() = runTest {
        val manager = manager()
        manager.start()
        runCurrent()

        assertEquals(listOf("start"), embedded.events)
        assertEquals(emptyList<String>(), orbot.events)
        assertEquals(TorSource.EMBEDDED, manager.state.value.source)
    }

    @Test
    fun `given a running runtime when the source switches then the old backend stops before the new one starts`() = runTest {
        val manager = manager()
        manager.start()
        runCurrent()

        source.value = TorSource.ORBOT
        runCurrent()

        assertEquals(listOf("start", "stop"), embedded.events)
        assertEquals(listOf("start"), orbot.events)
        assertEquals(TorSource.ORBOT, manager.state.value.source)
    }

    @Test
    fun `given the old client failing to stop when the source switches then the new one still starts`() = runTest {
        val manager = manager()
        manager.start()
        runCurrent()
        embedded.failStop = true

        source.value = TorSource.ORBOT
        runCurrent()

        assertEquals(listOf("start"), orbot.events)
        assertEquals(TorSource.ORBOT, manager.state.value.source)
    }

    @Test
    fun `given a stopped runtime when the source switches then nothing starts until start`() = runTest {
        val manager = manager()
        runCurrent()

        source.value = TorSource.ORBOT
        runCurrent()
        assertEquals(emptyList<String>(), orbot.events)

        manager.start()
        assertEquals(listOf("start"), orbot.events)
        assertEquals(emptyList<String>(), embedded.events)
    }

    @Test
    fun `given the active backend changes state then the runtime state follows it`() = runTest {
        val manager = manager()
        manager.start()
        runCurrent()

        embedded.state.value = embedded.state.value.copy(status = TorRuntimeStatus.READY, ready = true)
        runCurrent()

        assertEquals(true, manager.state.value.ready)
    }

    @Test
    fun `given the embedded client running when its settings change then it restarts once`() = runTest {
        val manager = manager()
        manager.start()
        runCurrent()

        settings.value = TorSettings(bridgeMode = BridgeMode.SNOWFLAKE)
        runCurrent()

        assertEquals(listOf("start", "stop", "start"), embedded.events)
    }

    @Test
    fun `given Orbot running when the built-in settings change then nothing restarts`() = runTest {
        source.value = TorSource.ORBOT
        val manager = manager()
        manager.start()
        runCurrent()

        settings.value = TorSettings(useIpv6 = true)
        runCurrent()

        assertEquals(listOf("start"), orbot.events)
        assertEquals(emptyList<String>(), embedded.events)
    }

    @Test
    fun `given a stopped runtime when settings change then nothing starts`() = runTest {
        manager()
        runCurrent()

        settings.value = TorSettings(reducedPadding = true)
        runCurrent()

        assertEquals(emptyList<String>(), embedded.events)
    }

    @Test
    fun `given Tor running with bridges when wiped then it stops, erases, and starts again once`() = runTest {
        settings.value = TorSettings(bridgeMode = BridgeMode.SNOWFLAKE)
        val manager = manager()
        manager.start()
        runCurrent()

        manager.wipe()
        runCurrent()

        // The reset settings arriving afterwards must not restart it a second time.
        assertEquals(listOf("start", "stop", "erase", "start"), embedded.events)
    }

    @Test
    fun `given Orbot running when wiped then the built-in client takes over`() = runTest {
        source.value = TorSource.ORBOT
        val manager = manager()
        manager.start()
        runCurrent()

        manager.wipe()
        runCurrent()

        assertEquals(listOf("start", "stop"), orbot.events)
        assertEquals(listOf("erase", "start"), embedded.events)
        assertEquals(TorSource.EMBEDDED, manager.state.value.source)
    }

    @Test
    fun `given a stopped runtime when wiped then data is erased and nothing starts`() = runTest {
        val manager = manager()
        runCurrent()

        manager.wipe()
        runCurrent()

        assertEquals(listOf("stop", "erase"), embedded.events)
    }
}
