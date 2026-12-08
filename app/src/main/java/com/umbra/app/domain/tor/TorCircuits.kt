package com.umbra.app.domain.tor

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/** One relay (or bridge) on a circuit, as far as Tor knows it. */
data class TorRelay(
    val fingerprint: String,
    val nickname: String?,
    /** IP address; null for a Snowflake/meek bridge, whose real peer Tor never sees. */
    val address: String?,
    /** Lowercase ISO country code from Tor's GeoIP database; null when unknown. */
    val countryCode: String?,
    /** Consensus flags (Guard, Exit, Stable, Fast…); empty for bridges. */
    val flags: List<String> = emptyList(),
    /** Consensus bandwidth weight in kB/s; null for bridges. */
    val bandwidthKbps: Long? = null,
    /** Set when this hop is one of the configured bridges: its pluggable transport. */
    val bridgeTransport: String? = null
)

/** What a circuit is for, from Tor's `PURPOSE=` field. */
enum class TorCircuitPurpose {
    /** Ordinary traffic to a clearnet host: relay sockets, images, NIP-05, NIP-11. */
    GENERAL,

    /** Reaching a .onion relay or server. */
    ONION_SERVICE,

    /** Tor's own housekeeping: measuring timeouts, fetching directory documents. */
    INTERNAL;

    companion object {
        fun fromTor(purpose: String?): TorCircuitPurpose = when {
            purpose == null || purpose == "GENERAL" || purpose == "CONFLUX_LINKED" -> GENERAL
            purpose.startsWith("HS_") -> ONION_SERVICE
            else -> INTERNAL
        }
    }
}

data class TorCircuit(
    val id: String,
    val purpose: TorCircuitPurpose,
    /** First hop (guard or bridge) to last (exit, or the rendezvous side of an onion circuit). */
    val hops: List<TorRelay>,
    /** Epoch seconds the circuit was built; null when Tor didn't say. */
    val createdAt: Long?,
    /** Hosts Umbra currently has streams to over this circuit (relay hosts, media servers). */
    val destinations: List<String>
)

/** Everything the built-in client reports about itself at one moment. */
data class TorNetworkSnapshot(
    val version: String?,
    val bytesRead: Long,
    val bytesWritten: Long,
    val circuits: List<TorCircuit>
)

/** One line of Tor's `circuit-status`, before relay details are looked up. */
data class CircuitStatusLine(
    val id: String,
    val purpose: String?,
    /** Hop fingerprints, uppercase, in path order. */
    val path: List<String>,
    /** Nicknames Tor put in the path (`$FP~nick`), by fingerprint. */
    val nicknames: Map<String, String>,
    val createdAt: Long?
)

/**
 * Parses `GETINFO circuit-status` (control-spec §4.1.1 CIRC syntax), keeping only built
 * circuits: one in progress has no meaningful path yet.
 */
fun parseCircuitStatus(raw: String?): List<CircuitStatusLine> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.lines().mapNotNull { line ->
        val tokens = line.trim().split(' ').filter { it.isNotEmpty() }
        if (tokens.size < 3 || tokens[1] != "BUILT") return@mapNotNull null
        val pathToken = tokens[2].takeIf { it.startsWith("$") }
        val hops = pathToken?.split(',').orEmpty().mapNotNull(::parsePathHop)
        if (hops.isEmpty()) return@mapNotNull null
        val fields = tokens.drop(3).mapNotNull { token ->
            token.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }.toMap()
        CircuitStatusLine(
            id = tokens[0],
            purpose = fields["PURPOSE"],
            path = hops.map { it.first },
            nicknames = hops.mapNotNull { (fp, nick) -> nick?.let { fp to it } }.toMap(),
            createdAt = fields["TIME_CREATED"]?.let(::parseTorTime)
        )
    }
}

private fun parsePathHop(token: String): Pair<String, String?>? {
    val trimmed = token.removePrefix("$")
    val separator = trimmed.indexOfFirst { it == '~' || it == '=' }
    val fingerprint = (if (separator >= 0) trimmed.substring(0, separator) else trimmed).uppercase()
    if (fingerprint.length != 40 || !fingerprint.all { it.isDigit() || it in 'A'..'F' }) return null
    val nickname = if (separator >= 0) trimmed.substring(separator + 1).takeIf { it.isNotEmpty() } else null
    return fingerprint to nickname
}

/** Tor writes times as `2026-12-08T10:15:30.123456`, in UTC. */
private fun parseTorTime(value: String): Long? = try {
    LocalDateTime.parse(value).toEpochSecond(ZoneOffset.UTC)
} catch (_: DateTimeParseException) {
    null
}

/** A relay's consensus entry, from `GETINFO ns/id/<fingerprint>` (dir-spec router status). */
data class RouterStatus(
    val nickname: String,
    val address: String,
    val flags: List<String>,
    val bandwidthKbps: Long?
)

fun parseRouterStatus(raw: String?): RouterStatus? {
    if (raw.isNullOrBlank()) return null
    var nickname: String? = null
    var address: String? = null
    var flags = emptyList<String>()
    var bandwidth: Long? = null
    raw.lines().forEach { line ->
        val tokens = line.trim().split(' ').filter { it.isNotEmpty() }
        when (tokens.firstOrNull()) {
            // r nickname identity [digest] published-date published-time IP ORPort DirPort;
            // the IP sits third from the end whether or not the digest is present.
            "r" -> if (tokens.size >= 7) {
                nickname = tokens[1]
                address = tokens[tokens.size - 3]
            }
            "s" -> flags = tokens.drop(1)
            "w" -> bandwidth = tokens.drop(1)
                .firstOrNull { it.startsWith("Bandwidth=") }
                ?.removePrefix("Bandwidth=")
                ?.toLongOrNull()
        }
    }
    return RouterStatus(nickname ?: return null, address ?: return null, flags, bandwidth)
}

/**
 * Parses `GETINFO stream-status` into the hosts each circuit carries streams to. Lines read
 * `StreamID StreamStatus CircuitID Target`; a stream not yet attached has circuit 0.
 */
fun parseStreamTargets(raw: String?): Map<String, List<String>> {
    if (raw.isNullOrBlank()) return emptyMap()
    return raw.lines()
        .mapNotNull { line ->
            val tokens = line.trim().split(' ').filter { it.isNotEmpty() }
            if (tokens.size < 4 || tokens[2] == "0") return@mapNotNull null
            tokens[2] to tokens[3].substringBeforeLast(':')
        }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, hosts) -> hosts.distinct().sorted() }
}

/** Tor answers `ip-to-country/<ip>` with `??` (or an empty string) when GeoIP has no entry. */
fun normalizeGeoIpCountry(raw: String?): String? =
    raw?.trim()?.lowercase()?.takeIf { it.length == 2 && it.all(Char::isLetter) && it != "??" }
