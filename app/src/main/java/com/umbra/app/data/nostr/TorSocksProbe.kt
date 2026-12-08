package com.umbra.app.data.nostr

import com.umbra.app.TorProxyConfig
import com.umbra.app.util.logging.LogScrubber.scrubEndpointForLogs
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Checks that the active Tor client's SOCKS5 proxy (Orbot's or the built-in one, whichever
 * [TorProxyConfig] points at) answers before attempting relay connections, so a stopped or
 * still-starting Tor fails fast instead of through a long WebSocket timeout.
 */
@Singleton
class TorSocksProbe @Inject constructor() {
    companion object {
        private const val TAG = "UmbraTorSocks"
        private const val PING_TIMEOUT_MS = 3000  // 3 second timeout for ping
        // connectToEnabledRelays() calls this once per relay, sequentially, on every reconnect
        // cycle — but it always probes the same proxy endpoint, so a large relay
        // pool (own relays + auto-discovered outbox relays) turned into N serialized blocking
        // Socket probes for one answer that doesn't vary per relay. Cache the result briefly so
        // only the first check in a connect burst pays the real probe; kept well under
        // waitForProxy's 500ms poll interval so that loop still re-probes on every iteration.
        private const val CACHE_TTL_MS = 250L
    }

    private val logger = UmbraLog.tag(TAG)

    @Volatile
    private var cachedResult: Boolean? = null
    @Volatile
    private var cachedAtMillis: Long = 0L

    /**
     * Checks if the Tor SOCKS5 proxy is accepting connections.
     * This is a lightweight connectivity test to avoid long-timeout WebSocket failures.
     *
     * @return true if the SOCKS5 server at [TorProxyConfig]'s endpoint accepts a connection
     */
    fun isProxyReachable(): Boolean {
        val now = System.currentTimeMillis()
        cachedResult?.let { cached ->
            if (now - cachedAtMillis < CACHE_TTL_MS) return cached
        }

        val host = TorProxyConfig.host
        val port = TorProxyConfig.port
        val result = try {
            Socket().use { socket ->
                socket.soTimeout = PING_TIMEOUT_MS
                socket.connect(
                    InetSocketAddress(host, port),
                    PING_TIMEOUT_MS
                )
                logger.d { "Tor SOCKS5 ping successful: ${scrubEndpointForLogs(host, port)}" }
                true
            }
        } catch (e: Exception) {
            logger.d { "Tor SOCKS5 ping failed for ${scrubEndpointForLogs(host, port)} (${e.javaClass.simpleName}: ${scrubThrowableMessageForLogs(e)})" }
            false
        }
        cachedResult = result
        cachedAtMillis = now
        return result
    }

    /**
     * Waits (with polling) for the Tor SOCKS proxy to become available.
     * Used during app startup to ensure TOR network is initialized.
     *
     * @param maxWaitMs Maximum time to wait (default 10 seconds)
     * @param pollIntervalMs Interval between polls (default 500ms)
     * @return true if the proxy became available, false if timeout exceeded
     */
    suspend fun waitForProxy(
        maxWaitMs: Long = 10_000,
        pollIntervalMs: Long = 500
    ): Boolean {
        val startTime = System.currentTimeMillis()
        while (System.currentTimeMillis() - startTime < maxWaitMs) {
            if (isProxyReachable()) {
                logger.d { "Tor SOCKS proxy is now available after ${System.currentTimeMillis() - startTime}ms" }
                return true
            }
            kotlinx.coroutines.delay(pollIntervalMs)
        }
        logger.d { "Timeout waiting for the Tor SOCKS proxy (${maxWaitMs}ms)" }
        return false
    }
}
