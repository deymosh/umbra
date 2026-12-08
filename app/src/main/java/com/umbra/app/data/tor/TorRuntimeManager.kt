package com.umbra.app.data.tor

import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.TorRuntimeController
import com.umbra.app.domain.tor.TorNetworkSnapshot
import com.umbra.app.domain.tor.TorRuntimeState
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the Tor client the user chose ([TorPreferences]) and nothing else: switching the source
 * stops the old backend (which drops its proxy endpoint) before the new one starts, so traffic
 * never sits on a proxy nobody is watching. [state] is always the active backend's. A change to
 * the built-in client's [TorSettings] restarts it, since Tor reads them from its torrc at start.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class TorRuntimeManager internal constructor(
    private val backendFor: (TorSource) -> TorBackend,
    source: StateFlow<TorSource>,
    scope: CoroutineScope,
    settings: StateFlow<TorSettings> = MutableStateFlow(TorSettings())
) : TorRuntimeController {

    @Inject constructor(
        orbot: OrbotTorRuntime,
        embedded: EmbeddedTorRuntime,
        torPreferences: TorPreferences
    ) : this(
        backendFor = { if (it == TorSource.ORBOT) orbot else embedded },
        source = torPreferences.observeTorSource(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        settings = torPreferences.observeTorSettings()
    )

    // Serializes start()/stop() with source switches: all three read and write started/active.
    private val lock = Any()
    private var started = false
    private val active = MutableStateFlow(source.value)

    override val state: StateFlow<TorRuntimeState> = active
        .flatMapLatest { backendFor(it).state }
        .stateIn(scope, SharingStarted.Eagerly, backendFor(source.value).state.value)

    init {
        scope.launch {
            source.collect { switchTo(it) }
        }
        scope.launch {
            // StateFlow is already distinct; drop the value the first start reads anyway.
            settings.drop(1).collect { restartEmbedded() }
        }
    }

    override fun start(): Unit = synchronized(lock) {
        if (started) return
        started = true
        backendFor(active.value).start()
    }

    override fun stop(): Unit = synchronized(lock) {
        started = false
        backendFor(active.value).stop()
    }

    override suspend fun inspect(): TorNetworkSnapshot? = backendFor(active.value).inspect()

    override suspend fun newIdentity(): Boolean = backendFor(active.value).newIdentity()

    private fun restartEmbedded(): Unit = synchronized(lock) {
        if (!started || active.value != TorSource.EMBEDDED) return
        val backend = backendFor(TorSource.EMBEDDED)
        backend.stop()
        backend.start()
    }

    private fun switchTo(source: TorSource): Unit = synchronized(lock) {
        if (source == active.value) return
        if (started) backendFor(active.value).stop()
        active.value = source
        if (started) backendFor(source).start()
    }
}
