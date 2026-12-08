package com.umbra.app.data.tor

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.umbra.app.domain.tor.TorNetworkSnapshot
import com.umbra.app.domain.tor.TorRuntimeState
import kotlinx.coroutines.flow.StateFlow

/**
 * One way of reaching Tor ([OrbotTorRuntime], [EmbeddedTorRuntime]). [TorRuntimeManager] runs
 * exactly one at a time; [stop] must leave [com.umbra.app.TorProxyConfig] not ready so the next
 * backend starts from a clean proxy endpoint.
 */
interface TorBackend {
    val state: StateFlow<TorRuntimeState>

    fun start()

    fun stop()

    /** See [com.umbra.app.domain.tor.TorRuntimeController.inspect]; null where unsupported. */
    suspend fun inspect(): TorNetworkSnapshot? = null

    /** See [com.umbra.app.domain.tor.TorRuntimeController.newIdentity]; false where unsupported. */
    suspend fun newIdentity(): Boolean = false
}

internal fun Context.hasInternetNetwork(): Boolean {
    val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val active = cm.activeNetwork ?: return false
    val capabilities = cm.getNetworkCapabilities(active) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private val BOOTSTRAP_PROGRESS = Regex("""\bPROGRESS=(\d{1,3})\b""")

/**
 * Reads the percentage out of Tor's `status/bootstrap-phase` control reply, e.g.
 * `NOTICE BOOTSTRAP PROGRESS=45 TAG=loading_descriptors SUMMARY="Loading relay descriptors"`.
 */
internal fun parseBootstrapPercent(phase: String?): Int? =
    phase?.let { BOOTSTRAP_PROGRESS.find(it)?.groupValues?.get(1)?.toIntOrNull() }?.coerceIn(0, 100)

// 127.0.0.1 only: that is the address TorProxyConfig.useEmbedded dials.
private val LOOPBACK_LISTENER = Regex(""""?127\.0\.0\.1:(\d{1,5})"?""")

/**
 * The SOCKS port from Tor's `net/listeners/socks` reply, e.g. `"127.0.0.1:43117"`; null when Tor
 * has no listener yet or none on 127.0.0.1.
 */
internal fun parseSocksListenerPort(listeners: String?): Int? =
    listeners?.trim()?.split(' ')?.firstNotNullOfOrNull { entry ->
        LOOPBACK_LISTENER.matchEntire(entry)?.groupValues?.get(1)?.toIntOrNull()
    }?.takeIf { it in 1..65535 }
