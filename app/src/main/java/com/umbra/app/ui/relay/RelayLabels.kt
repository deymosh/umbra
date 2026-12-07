package com.umbra.app.ui.relay

import com.umbra.app.domain.nip11.RelayInfo
import com.umbra.app.domain.relay.Relay

/**
 * Format relay URL for display (show first + last chars, ideal for .onion).
 * For onion relays, preserve path suffixes (/outbox, /inbox, /chat) to distinguish roles.
 */
internal fun formatRelayUrl(url: String): String {
    return when {
        url.contains(".onion") -> {
            val parsed = runCatching { java.net.URI(url.trim()) }.getOrNull()
            val protocol = parsed?.scheme ?: url.substringBefore("://", "ws")
            val host = parsed?.host ?: url.substringAfter("://").substringBefore('/').substringBefore(':')
            val pathSuffix = parsed?.rawPath
                ?.takeIf { it.isNotBlank() && it != "/" }
                .orEmpty()

            val beforeOnion = host.removeSuffix(".onion")
            val start = beforeOnion.take(10)
            val end = beforeOnion.takeLast(3)

            "$protocol://$start...$end.onion$pathSuffix"
        }
        url.length > 50 -> url.take(25) + "..." + url.takeLast(20)
        else -> url
    }
}

internal fun relayDisplayName(relay: Relay, relayInfo: RelayInfo?): String {
    return relayInfo?.name?.takeIf { it.isNotBlank() }
        ?: runCatching { java.net.URI(relay.url).host }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: formatRelayUrl(relay.url)
}
