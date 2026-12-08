package com.umbra.app.data.tor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import com.umbra.app.TorProxyConfig
import com.umbra.app.domain.tor.TorRuntimeState
import com.umbra.app.domain.tor.TorRuntimeStatus
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.freehaven.tor.control.TorControlConnection
import org.torproject.jni.TorService
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs Tor inside Umbra's process through tor-android's [TorService], bound (never started) so
 * it lives exactly as long as this runtime wants it. Readiness is polled over Tor's own control
 * connection — bootstrap percentage, "circuit established" and the SOCKS port Tor picked — rather
 * than taken from the service's status broadcast, which shares Orbot's action name.
 */
@Singleton
class EmbeddedTorRuntime @Inject constructor(
    @ApplicationContext private val context: Context
) : TorBackend {

    private companion object {
        const val TAG = "UmbraEmbeddedTor"
        const val STARTING_POLL_MS = 500L
        const val READY_POLL_MS = 5_000L
        const val KEY_BOOTSTRAP = "status/bootstrap-phase"
        const val KEY_CIRCUIT = "status/circuit-established"
        // Read from Tor itself, not TorService's static socksPort, which outlives a restart.
        const val KEY_SOCKS = "net/listeners/socks"
        // A bootstrap that hasn't moved for this long is reported as failed (a network that
        // blocks Tor stalls early); polling continues, so late progress still recovers.
        const val STALL_TIMEOUT_MS = 60_000L

        // SOCKSPort auto: a free port, so Orbot running alongside on 9050 never collides.
        // HTTPTunnelPort 0: Umbra only speaks SOCKS, so no second loopback listener is opened.
        // AvoidDiskWrites: fewer writes of Tor's state to flash.
        val TORRC = """
            SOCKSPort auto
            HTTPTunnelPort 0
            AvoidDiskWrites 1
        """.trimIndent() + "\n"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val logger = UmbraLog.tag(TAG)
    private val _state = MutableStateFlow(initialState())
    override val state: StateFlow<TorRuntimeState> = _state.asStateFlow()

    // Serializes start()/stop() and the bind inside the monitor job: stop() cancels the job and
    // unbinds under this lock, and the job only binds under it while still active, so a stop()
    // racing a start() never leaves a bound service behind.
    private val lifecycleLock = Any()
    private var monitorJob: Job? = null
    private var connection: ServiceConnection? = null

    @Volatile
    private var service: TorService? = null

    override fun start(): Unit = synchronized(lifecycleLock) {
        if (monitorJob != null) return
        _state.value = initialState()
        monitorJob = scope.launch {
            writeTorrc()
            val bound = synchronized(lifecycleLock) {
                if (!isActive) return@launch
                bindTorService()
            }
            if (!bound) {
                logger.d { "Could not bind the built-in Tor service" }
                publish(TorRuntimeStatus.WAITING_FOR_TOR, percent = null)
                return@launch
            }
            monitor()
        }
    }

    override fun stop(): Unit = synchronized(lifecycleLock) {
        monitorJob?.cancel()
        monitorJob = null
        // Unbinding destroys the service, which asks Tor to shut down.
        connection?.let { runCatching { context.unbindService(it) } }
        connection = null
        service = null
        TorProxyConfig.reset()
        _state.value = initialState()
    }

    private fun bindTorService(): Boolean {
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = (binder as? TorService.LocalBinder)?.service
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        val bound = runCatching {
            context.bindService(Intent(context, TorService::class.java), conn, Context.BIND_AUTO_CREATE)
        }.onFailure {
            logger.d { "bindService failed: ${scrubThrowableMessageForLogs(it)}" }
        }.getOrDefault(false)
        if (bound) connection = conn
        return bound
    }

    private fun writeTorrc() {
        runCatching {
            val torrc: File = TorService.getTorrc(context)
            torrc.parentFile?.mkdirs()
            torrc.writeText(TORRC)
        }.onFailure {
            logger.d { "Writing torrc failed: ${scrubThrowableMessageForLogs(it)}" }
        }
    }

    private suspend fun CoroutineScope.monitor() {
        var bestPercent = -1
        var progressAtMs = SystemClock.elapsedRealtime()
        while (isActive) {
            val now = SystemClock.elapsedRealtime()
            if (!context.hasInternetNetwork()) {
                // Offline time isn't a stall: Tor can't make progress without a network.
                progressAtMs = now
                publish(TorRuntimeStatus.WAITING_FOR_NETWORK, percent = bestPercent.takeIf { it >= 0 })
                delay(STARTING_POLL_MS)
                continue
            }

            // Null until TorService has opened its control socket (a few seconds after binding).
            val control = service?.torControlConnection
            val poll = control?.let(::poll)
            val percent = poll?.getOrNull()?.percent
            if (percent != null && percent > bestPercent) {
                bestPercent = percent
                progressAtMs = now
            }
            val shownPercent = percent ?: bestPercent.takeIf { it >= 0 }
            val status = poll?.getOrNull()

            val ready = when {
                status != null && status.circuitUp && status.socksPort != null ->
                    publish(TorRuntimeStatus.READY, percent = 100, socksPort = status.socksPort)
                // jtorctl fails every call once Tor has exited; there is nothing left to wait for.
                poll?.isFailure == true -> publish(TorRuntimeStatus.WAITING_FOR_TOR, percent = shownPercent)
                now - progressAtMs >= STALL_TIMEOUT_MS -> publish(TorRuntimeStatus.WAITING_FOR_TOR, percent = shownPercent)
                else -> publish(TorRuntimeStatus.STARTING_TOR, percent = shownPercent)
            }
            delay(if (ready) READY_POLL_MS else STARTING_POLL_MS)
        }
    }

    /**
     * One GETINFO for everything a poll needs. Deliberately blocking with no timeout: jtorctl
     * matches replies to requests by order, so an abandoned request would hand its reply to the
     * next one; when Tor exits, jtorctl fails pending and later calls on its own.
     */
    private fun poll(control: TorControlConnection): Result<TorPoll> = runCatching {
        val info = control.getInfo(listOf(KEY_BOOTSTRAP, KEY_CIRCUIT, KEY_SOCKS))
        TorPoll(
            percent = parseBootstrapPercent(info[KEY_BOOTSTRAP]),
            circuitUp = info[KEY_CIRCUIT]?.trim() == "1",
            socksPort = parseSocksListenerPort(info[KEY_SOCKS])
        )
    }

    private class TorPoll(val percent: Int?, val circuitUp: Boolean, val socksPort: Int?)

    /**
     * Applies one poll's result and returns whether Tor is ready. Runs under [lifecycleLock] and
     * only while the monitor is still active, so a poll that finishes after [stop] can't point
     * [TorProxyConfig] back at a Tor that is shutting down.
     */
    private fun CoroutineScope.publish(status: TorRuntimeStatus, percent: Int?, socksPort: Int = -1): Boolean =
        synchronized(lifecycleLock) {
            if (!isActive) return false
            val ready = status == TorRuntimeStatus.READY && TorProxyConfig.useEmbedded(socksPort)
            if (!ready && TorProxyConfig.isReady) TorProxyConfig.reset()
            publishState(if (status == TorRuntimeStatus.READY && !ready) TorRuntimeStatus.STARTING_TOR else status, ready, percent)
            ready
        }

    private fun publishState(status: TorRuntimeStatus, ready: Boolean, percent: Int?) {
        val next = TorRuntimeState(
            status = status,
            networkAvailable = status != TorRuntimeStatus.WAITING_FOR_NETWORK,
            host = TorProxyConfig.host,
            port = TorProxyConfig.port,
            ready = ready,
            source = TorSource.EMBEDDED,
            bootstrapPercent = percent
        )
        if (_state.value != next) {
            if (_state.value.status != status) logger.d { "Built-in Tor $status" }
            _state.value = next
        }
    }

    private fun initialState() = TorRuntimeState(
        status = TorRuntimeStatus.CHECKING,
        networkAvailable = false,
        host = TorProxyConfig.DEFAULT_HOST,
        port = TorProxyConfig.DEFAULT_PORT,
        ready = false,
        source = TorSource.EMBEDDED
    )
}
