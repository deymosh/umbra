package com.umbra.app.data.tor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import com.umbra.app.TorProxyConfig
import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.BridgeLine
import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.RouterStatus
import com.umbra.app.domain.tor.TorCircuit
import com.umbra.app.domain.tor.TorCircuitPurpose
import com.umbra.app.domain.tor.TorNetworkSnapshot
import com.umbra.app.domain.tor.TorRelay
import com.umbra.app.domain.tor.TorRuntimeState
import com.umbra.app.domain.tor.TorRuntimeStatus
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.domain.tor.bridgeLinesFor
import com.umbra.app.domain.tor.normalizeGeoIpCountry
import com.umbra.app.domain.tor.parseCircuitStatus
import com.umbra.app.domain.tor.parseRouterStatus
import com.umbra.app.domain.tor.parseStreamTargets
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.freehaven.tor.control.TorControlConnection
import org.torproject.jni.GeoipUtils
import org.torproject.jni.TorService
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs Tor inside Umbra's process through tor-android's [TorService], bound (never started) so
 * it lives exactly as long as this runtime wants it. Readiness is polled over Tor's own control
 * connection — bootstrap percentage, "circuit established" and the SOCKS port Tor picked — rather
 * than taken from the service's status broadcast, which shares Orbot's action name.
 *
 * Each start reads the user's [TorPreferences] settings: bridges start their pluggable transports
 * first, and the torrc is written from the settings before Tor reads it.
 */
@Singleton
class EmbeddedTorRuntime @Inject constructor(
    @ApplicationContext private val context: Context,
    private val torPreferences: TorPreferences,
    private val transports: PluggableTransports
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
        const val GEOIP_MARKER = "geoip.version"
    }

    // Tor, IPtProxy and GeoIP setup run foreign code: whatever escapes them fails this run
    // closed (proxy dropped, "not connected") rather than ending the whole app.
    private val failClosed = CoroutineExceptionHandler { context, error ->
        logger.d { "Built-in Tor failed: ${scrubThrowableMessageForLogs(error)}" }
        synchronized(lifecycleLock) {
            if (monitorJob === context[Job]) {
                TorProxyConfig.reset()
                publishState(TorRuntimeStatus.WAITING_FOR_TOR, ready = false, percent = null)
            }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + failClosed)
    private val logger = UmbraLog.tag(TAG)
    private val _state = MutableStateFlow(initialState(BridgeMode.OFF))
    override val state: StateFlow<TorRuntimeState> = _state.asStateFlow()

    // Serializes start()/stop() and the bind inside the monitor job: stop() cancels the job and
    // unbinds under this lock, and the job only binds under it while still active, so a stop()
    // racing a start() never leaves a bound service behind.
    private val lifecycleLock = Any()
    private var monitorJob: Job? = null
    private var connection: ServiceConnection? = null

    @Volatile
    private var service: TorService? = null

    // The bridges this run was started with, for labelling a circuit's first hop.
    @Volatile
    private var activeBridges: List<BridgeLine> = emptyList()

    @Volatile
    private var activeBridgeMode: BridgeMode = BridgeMode.OFF

    // Consensus entries and GeoIP answers by fingerprint/IP; they don't change within a run.
    private val relayCache = HashMap<String, RouterStatus?>()
    private val countryCache = HashMap<String, String?>()

    override fun start(): Unit = synchronized(lifecycleLock) {
        if (monitorJob != null) return
        val settings = torPreferences.observeTorSettings().value
        val bridges = bridgeLinesFor(settings)
        activeBridges = bridges
        activeBridgeMode = settings.bridgeMode
        _state.value = initialState(activeBridgeMode)
        monitorJob = scope.launch {
            // Fail closed: bridges chosen but no line usable must not become a direct connection.
            if (settings.bridgeMode != BridgeMode.OFF && bridges.isEmpty()) {
                logger.d { "Bridges chosen but none usable" }
                publish(TorRuntimeStatus.WAITING_FOR_TOR, percent = null)
                return@launch
            }
            // Under the lock, like the bind below: a stop() racing this start can't leave
            // transports running, nor stop the ones a later start() just brought up.
            val ports = synchronized(lifecycleLock) {
                if (!isActive) return@launch
                if (bridges.isEmpty()) {
                    transports.stopAll()
                    emptyMap()
                } else {
                    transports.start(bridges.map { it.transport }.toSet())
                }
            }
            // Fail closed: with bridges chosen but none of their transports running, a torrc
            // without them would have Tor connect directly — exactly what the user avoided.
            if (bridges.isNotEmpty() && bridges.none { ports[it.transport] in 1..65535 }) {
                logger.d { "No pluggable transport could start" }
                publish(TorRuntimeStatus.WAITING_FOR_TOR, percent = null)
                return@launch
            }
            // TorService starts Tor with --ignore-missing-torrc: a torrc that wasn't written would
            // drop the bridges and relay rules silently, so a failed write stops here.
            // A stop() (or a wipe erasing Tor's files) may have come in meanwhile: nothing more
            // is written to disk for a run that was cancelled.
            ensureActive()
            if (!writeTorrc(buildTorrc(settings, bridges, ports, installGeoIp()))) {
                publish(TorRuntimeStatus.WAITING_FOR_TOR, percent = null)
                return@launch
            }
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
        transports.stopAll()
        TorProxyConfig.reset()
        synchronized(relayCache) {
            relayCache.clear()
            countryCache.clear()
        }
        _state.value = initialState(activeBridgeMode)
    }

    override suspend fun inspect(): TorNetworkSnapshot? = withContext(Dispatchers.IO) {
        val control = readyControl() ?: return@withContext null
        runCatching {
            val info = control.getInfo(listOf("version", "traffic/read", "traffic/written", "circuit-status", "stream-status"))
            val streams = parseStreamTargets(info["stream-status"])
            val bridges = activeBridges
            val bridgesByFingerprint = bridges.filter { it.fingerprint != null }.associateBy { it.fingerprint }
            val circuits = parseCircuitStatus(info["circuit-status"]).map { line ->
                TorCircuit(
                    id = line.id,
                    purpose = TorCircuitPurpose.fromTor(line.purpose),
                    hops = line.path.mapIndexed { index, fingerprint ->
                        // With bridges on, every first hop is one; a line without a fingerprint
                        // (meek) can only be recognised by position.
                        val bridge = bridgesByFingerprint[fingerprint]
                            ?: if (index == 0) bridges.firstOrNull { it.fingerprint == null } ?: bridges.firstOrNull() else null
                        relayOf(control, fingerprint, line.nicknames[fingerprint], bridge)
                    },
                    createdAt = line.createdAt,
                    destinations = streams[line.id].orEmpty()
                )
            }
            TorNetworkSnapshot(
                version = info["version"]?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() },
                bytesRead = info["traffic/read"]?.trim()?.toLongOrNull() ?: 0L,
                bytesWritten = info["traffic/written"]?.trim()?.toLongOrNull() ?: 0L,
                circuits = circuits
            )
        }.onFailure {
            logger.d { "Inspecting Tor failed: ${scrubThrowableMessageForLogs(it)}" }
        }.getOrNull()
    }

    override suspend fun newIdentity(): Boolean = withContext(Dispatchers.IO) {
        val control = readyControl() ?: return@withContext false
        runCatching {
            control.signal("NEWNYM")
            // NEWNYM only steers new connections; closing the circuits makes the open ones
            // (relay sockets) drop and reconnect through fresh paths too.
            parseCircuitStatus(control.getInfo("circuit-status"))
                .filter { TorCircuitPurpose.fromTor(it.purpose) != TorCircuitPurpose.INTERNAL }
                .forEach { runCatching { control.closeCircuit(it.id, false) } }
        }.onFailure {
            logger.d { "New identity failed: ${scrubThrowableMessageForLogs(it)}" }
        }.isSuccess
    }

    private fun readyControl(): TorControlConnection? =
        if (_state.value.ready) service?.torControlConnection else null

    private fun relayOf(
        control: TorControlConnection,
        fingerprint: String,
        pathNickname: String?,
        bridge: BridgeLine?
    ): TorRelay {
        // Bridges aren't in the consensus, so ns/id fails for them; that answer is cached too.
        val status = cached(relayCache, fingerprint) {
            runCatching { parseRouterStatus(control.getInfo("ns/id/$fingerprint")) }.getOrNull()
        }
        val address = status?.address ?: bridge?.address
            ?.substringBeforeLast(':')
            ?.removeSurrounding("[", "]")
            // Snowflake's and meek's placeholder address (TEST-NET-1) says nothing about the peer.
            ?.takeUnless { it.startsWith("192.0.2.") }
        val country = address?.let { ip ->
            cached(countryCache, ip) {
                runCatching { normalizeGeoIpCountry(control.getInfo("ip-to-country/$ip")) }.getOrNull()
            }
        }
        return TorRelay(
            fingerprint = fingerprint,
            nickname = status?.nickname ?: pathNickname,
            address = address,
            countryCode = country,
            flags = status?.flags.orEmpty(),
            bandwidthKbps = status?.bandwidthKbps,
            bridgeTransport = bridge?.transport
        )
    }

    private fun <T> cached(cache: HashMap<String, T?>, key: String, load: () -> T?): T? {
        synchronized(relayCache) { if (cache.containsKey(key)) return cache[key] }
        val value = load()
        synchronized(relayCache) { cache[key] = value }
        return value
    }

    private fun bindTorService(): Boolean {
        val conn = object : ServiceConnection {
            // A callback from a connection stop() already unbound must not revive its service.
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) = synchronized(lifecycleLock) {
                if (connection === this) service = (binder as? TorService.LocalBinder)?.service
            }

            override fun onServiceDisconnected(name: ComponentName?) = synchronized(lifecycleLock) {
                if (connection === this) service = null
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

    private fun writeTorrc(torrc: String): Boolean = runCatching {
        val file: File = TorService.getTorrc(context)
        file.parentFile?.mkdirs()
        file.writeText(torrc)
        file.readText() == torrc
    }.onFailure {
        logger.d { "Writing torrc failed: ${scrubThrowableMessageForLogs(it)}" }
    }.getOrDefault(false)

    /**
     * Copies tor-android's GeoIP databases out of its resources once per tor-android version, so
     * Tor can place relays in countries (hop countries, country exclusions). Null if that failed:
     * Tor then runs without GeoIP rather than not at all.
     */
    private fun installGeoIp(): GeoIpFiles? = runCatching {
        val ipv4 = GeoipUtils.getGeoIPFile(context)
        val ipv6 = GeoipUtils.getGeoIP6File(context)
        val marker = File(context.filesDir, GEOIP_MARKER)
        val current = ipv4.exists() && ipv6.exists() &&
            marker.exists() && marker.readText() == TorService.VERSION_NAME
        if (!current) {
            GeoipUtils.overwriteGeoIPFiles(context)
            marker.writeText(TorService.VERSION_NAME)
        }
        GeoIpFiles(ipv4 = ipv4.absolutePath, ipv6 = ipv6.absolutePath)
    }.onFailure {
        logger.d { "Installing GeoIP failed: ${scrubThrowableMessageForLogs(it)}" }
    }.getOrNull()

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
                status != null && status.circuitUp && status.socksPort != null -> {
                    // Time spent ready isn't a stall: a later circuit loss gets the full minute.
                    progressAtMs = now
                    publish(TorRuntimeStatus.READY, percent = 100, socksPort = status.socksPort)
                }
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
            bootstrapPercent = percent,
            bridgeMode = activeBridgeMode
        )
        if (_state.value != next) {
            if (_state.value.status != status) logger.d { "Built-in Tor $status" }
            _state.value = next
        }
    }

    private fun initialState(bridgeMode: BridgeMode) = TorRuntimeState(
        status = TorRuntimeStatus.CHECKING,
        networkAvailable = false,
        host = TorProxyConfig.DEFAULT_HOST,
        port = TorProxyConfig.DEFAULT_PORT,
        ready = false,
        source = TorSource.EMBEDDED,
        bridgeMode = bridgeMode
    )
}
