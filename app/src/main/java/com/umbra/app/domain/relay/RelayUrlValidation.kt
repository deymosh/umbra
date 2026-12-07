package com.umbra.app.domain.relay

import java.net.URI

/** Why a relay URL the user typed can't go on one of their lists. */
enum class RelayUrlProblem {
    /** Not a ws:// or wss:// URL with a host. */
    INVALID,
    /**
     * DM relays carry gift-wrapped messages and NIP-42 AUTH, so they must be wss:// or an onion
     * service (whose Tor circuit already encrypts end to end).
     */
    DM_NEEDS_ENCRYPTED_TRANSPORT
}

/** The problem with putting [url] on [role]'s list, or null when it can go there. */
fun relayUrlProblem(url: String, role: RelayRole): RelayUrlProblem? {
    val normalized = normalizeRelayUrl(url)
    val isWss = normalized.startsWith("wss://")
    if (!isWss && !normalized.startsWith("ws://")) return RelayUrlProblem.INVALID
    val host = runCatching { URI(normalized).host }.getOrNull()
    if (host.isNullOrBlank()) return RelayUrlProblem.INVALID
    if (role == RelayRole.DM && !isWss && !host.endsWith(".onion")) {
        return RelayUrlProblem.DM_NEEDS_ENCRYPTED_TRANSPORT
    }
    return null
}
