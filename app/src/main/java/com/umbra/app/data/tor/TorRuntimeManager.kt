package com.umbra.app.data.tor

import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.repository.WipeableStore
import com.umbra.app.domain.tor.TorRuntimeController
import com.umbra.app.domain.tor.TorNetworkSnapshot
import com.umbra.app.domain.tor.TorRuntimeState
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import kotlinx.coroutines.CoroutineExceptionHandler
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
import kotlinx.coroutines.withContext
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
    private val source: StateFlow<TorSource>,
    scope: CoroutineScope,
    private val settings: StateFlow<TorSettings> = MutableStateFlow(TorSettings()),
    private val eraseLocalData: () -> Unit = {}
) : TorRuntimeController, WipeableStore {

    @Inject constructor(
        orbot: OrbotTorRuntime,
        embedded: EmbeddedTorRuntime,
        torPreferences: TorPreferences,
        localData: TorLocalData
    ) : this(
        backendFor = { if (it == TorSource.ORBOT) orbot else embedded },
        source = torPreferences.observeTorSource(),
        scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error ->
                UmbraLog.tag("UmbraTorRuntime").d { "Tor client switch failed: ${scrubThrowableMessageForLogs(error)}" }
            }
        ),
        settings = torPreferences.observeTorSettings(),
        eraseLocalData = localData::erase
    )

    // Serializes start()/stop() with source switches: all three read and write started/active.
    private val lock = Any()
    private var started = false
    private val active = MutableStateFlow(source.value)

    // The settings the built-in client last started with: a change restarts it, the same value
    // arriving again (after a wipe already restarted it) doesn't.
    private var startedSettings = settings.value

    override val state: StateFlow<TorRuntimeState> = active
        .flatMapLatest { backendFor(it).state }
        .stateIn(scope, SharingStarted.Eagerly, backendFor(source.value).state.value)

    init {
        scope.launch {
            source.collect { switchTo(it) }
        }
        scope.launch {
            // StateFlow is already distinct; drop the value the first start reads anyway.
            settings.drop(1).collect { restartEmbedded(it) }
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

    private fun restartEmbedded(next: TorSettings): Unit = synchronized(lock) {
        if (next == startedSettings) return
        startedSettings = next
        if (!started || active.value != TorSource.EMBEDDED) return
        val backend = backendFor(TorSource.EMBEDDED)
        backend.stop()
        backend.start()
    }

    /**
     * Logout and panic wipe: stops Tor, erases its settings and on-disk state while nothing holds
     * them, and starts it again (built-in, no bridges) if it was running.
     */
    override suspend fun wipe() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val wasStarted = started
            backendFor(active.value).stop()
            started = false
            eraseLocalData()
            active.value = source.value
            startedSettings = settings.value
            if (wasStarted) {
                started = true
                backendFor(active.value).start()
            }
        }
    }

    private fun switchTo(source: TorSource): Unit = synchronized(lock) {
        if (source == active.value) return
        // The old client failing to stop must not leave the user with no Tor at all: the new
        // one starts either way (each drops the shared proxy endpoint until it is itself ready).
        if (started) runCatching { backendFor(active.value).stop() }.onFailure(::logFailure)
        active.value = source
        if (started) runCatching { backendFor(source).start() }.onFailure(::logFailure)
    }

    private fun logFailure(error: Throwable) {
        UmbraLog.tag("UmbraTorRuntime").d { "Tor client switch step failed: ${scrubThrowableMessageForLogs(error)}" }
    }
}
