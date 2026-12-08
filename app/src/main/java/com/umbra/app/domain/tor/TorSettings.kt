package com.umbra.app.domain.tor

import kotlinx.serialization.Serializable

/**
 * How the built-in Tor client connects and picks its relays. Install-wide like [TorSource]: it
 * describes the device's network, not the signed-in account. Orbot keeps its own settings.
 * Countries are lowercase ISO 3166-1 alpha-2 codes, as Tor's `{cc}` node selectors spell them.
 */
@Serializable
data class TorSettings(
    val bridgeMode: BridgeMode = BridgeMode.OFF,
    /** The user's own bridge lines, used when [bridgeMode] is [BridgeMode.CUSTOM]. */
    val customBridges: List<String> = emptyList(),
    /** Relays in these countries are never part of a circuit (`ExcludeNodes`). */
    val excludedCountries: Set<String> = emptySet(),
    /** When not empty, the last hop only ever sits in one of these countries (`ExitNodes`). */
    val exitCountries: Set<String> = emptySet(),
    /**
     * Without it Tor may still use an excluded relay when nothing else works, such as for its
     * own directory fetches; with it, Tor fails rather than bend the rule (`StrictNodes`).
     */
    val strictNodes: Boolean = false,
    /** Only connect out on ports 80 and 443, for networks whose firewall allows nothing else. */
    val firewallPortsOnly: Boolean = false,
    /** Lets Tor reach relays and bridges over IPv6 too (`ClientUseIPv6`). */
    val useIpv6: Boolean = false,
    /** Less cover traffic between the phone and its first relay: saves battery and data. */
    val reducedPadding: Boolean = false,
    /** Every relay host gets its own circuit, so no exit sees two of them together (`IsolateDestAddr`). */
    val isolateDestinations: Boolean = false
) {
    /** Bridges are only in play when they are on and there is at least one usable line. */
    val usesBridges: Boolean get() = bridgeLinesFor(this).isNotEmpty()
}

private val COUNTRY_CODE = Regex("^[a-z]{2}$")

/** Keeps only well-formed country codes, lowercased, so a torrc line can't be broken by one. */
fun normalizeCountryCodes(codes: Collection<String>): Set<String> =
    codes.map { it.trim().lowercase() }.filter(COUNTRY_CODE::matches).toSortedSet()
