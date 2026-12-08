package com.umbra.app.domain.tor

/**
 * Which Tor client carries Umbra's traffic. Both end at a loopback SOCKS proxy behind the single
 * Tor `OkHttpClient`; neither has a plaintext fallback when it is down.
 */
enum class TorSource {
    /** Tor running inside Umbra's own process. Needs no other app. */
    EMBEDDED,

    /** The Orbot app's SOCKS proxy. */
    ORBOT;

    companion object {
        val DEFAULT = EMBEDDED

        fun fromStored(value: String?): TorSource = entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}
