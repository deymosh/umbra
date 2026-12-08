package com.umbra.app

import java.net.InetSocketAddress

/**
 * The loopback SOCKS endpoint of the Tor client in use — Orbot's (from its STATUS broadcast or a
 * probe of its default port) or the built-in client's (read from its own control connection).
 * All code that needs to route traffic through Tor reads from here — nothing is hardcoded.
 */
object TorProxyConfig {
    const val DEFAULT_HOST = "127.0.0.1"
    const val DEFAULT_PORT = 9050
    private val ALLOWED_LOOPBACK_HOSTS = setOf(DEFAULT_HOST, "localhost", "::1", "[::1]")
    // Orbot's STATUS broadcast can be sent by any app, so only its known SOCKS ports are trusted.
    private val ALLOWED_SOCKS_PORTS = setOf(9050, 9150)
    // The built-in client asks Tor for a free port, so any unprivileged port is valid for it.
    private val EMBEDDED_PORT_RANGE = 1024..65535
    // A privileged port: Android apps can't bind below 1024, so nothing can answer here and a
    // connection attempted while no Tor client is ready is refused instead of reaching whatever
    // happens to listen on 9050 (another Tor client, or an app posing as one).
    internal const val CLOSED_PORT = 1

    @Volatile var host: String = DEFAULT_HOST
        private set
    @Volatile var port: Int = DEFAULT_PORT
        private set
    @Volatile var isReady: Boolean = false
        private set

    fun isValidSocksEndpoint(host: String, port: Int): Boolean {
        val normalizedHost = normalizeHost(host)
        return normalizedHost in ALLOWED_LOOPBACK_HOSTS && port in ALLOWED_SOCKS_PORTS
    }

    /** Uses an Orbot SOCKS endpoint; refuses anything but loopback on Orbot's known ports. */
    fun update(host: String, port: Int): Boolean {
        if (!isValidSocksEndpoint(host, port)) {
            return false
        }
        this.host = normalizeHost(host)
        this.port = port
        this.isReady = true
        return true
    }

    /**
     * Uses the built-in client's SOCKS port on 127.0.0.1. The port comes from Tor inside this
     * process, never from another app.
     */
    fun useEmbedded(port: Int): Boolean {
        if (port !in EMBEDDED_PORT_RANGE) return false
        this.host = DEFAULT_HOST
        this.port = port
        this.isReady = true
        return true
    }

    /**
     * The SOCKS proxy every request uses: the ready client's endpoint, or [CLOSED_PORT] on
     * loopback while none is ready. [host]/[port] keep the Orbot default for its detection probe.
     */
    fun socksAddress(): InetSocketAddress =
        if (isReady) InetSocketAddress(host, port) else InetSocketAddress(DEFAULT_HOST, CLOSED_PORT)

    fun reset() {
        host = DEFAULT_HOST
        port = DEFAULT_PORT
        isReady = false
    }

    private fun normalizeHost(raw: String): String = raw.trim().lowercase()
}
