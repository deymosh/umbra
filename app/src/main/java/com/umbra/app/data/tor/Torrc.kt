package com.umbra.app.data.tor

import com.umbra.app.domain.tor.BridgeLine
import com.umbra.app.domain.tor.TorSettings

/** Where Tor reads its GeoIP databases from, once installed out of tor-android's resources. */
internal data class GeoIpFiles(val ipv4: String, val ipv6: String)

/**
 * Builds the built-in client's torrc from the user's [settings].
 *
 * [bridges] are the lines to use and [transportPorts] the loopback SOCKS port each running
 * pluggable transport listens on. A bridge whose transport isn't running is left out rather than
 * handed to Tor, which would refuse to start over a `Bridge` line it has no plugin for.
 */
internal fun buildTorrc(
    settings: TorSettings,
    bridges: List<BridgeLine>,
    transportPorts: Map<String, Int>,
    geoIp: GeoIpFiles?
): String = buildList {
    // SOCKSPort auto: a free port, so Orbot running alongside on 9050 never collides.
    // IsolateDestAddr: a separate circuit per destination host.
    add(if (settings.isolateDestinations) "SOCKSPort auto IsolateDestAddr" else "SOCKSPort auto")
    // Umbra only speaks SOCKS, so no second loopback listener is opened.
    add("HTTPTunnelPort 0")
    // Fewer writes of Tor's state to flash.
    add("AvoidDiskWrites 1")
    geoIp?.let {
        add("GeoIPFile ${it.ipv4}")
        add("GeoIPv6File ${it.ipv6}")
    }

    val usable = bridges.filter { transportPorts[it.transport] in 1..65535 }
    if (usable.isNotEmpty()) {
        add("UseBridges 1")
        usable.map { it.transport }.distinct().forEach { transport ->
            add("ClientTransportPlugin $transport socks5 127.0.0.1:${transportPorts.getValue(transport)}")
        }
        usable.forEach { add("Bridge ${it.raw}") }
    }

    if (settings.excludedCountries.isNotEmpty()) add("ExcludeNodes ${countrySelector(settings.excludedCountries)}")
    if (settings.exitCountries.isNotEmpty()) add("ExitNodes ${countrySelector(settings.exitCountries)}")
    if (settings.strictNodes && (settings.excludedCountries.isNotEmpty() || settings.exitCountries.isNotEmpty())) {
        add("StrictNodes 1")
    }
    if (settings.firewallPortsOnly) add("ReachableAddresses accept *:80, accept *:443, reject *:*")
    if (settings.useIpv6) add("ClientUseIPv6 1")
    if (settings.reducedPadding) add("ReducedConnectionPadding 1")
}.joinToString(separator = "\n", postfix = "\n")

private fun countrySelector(codes: Set<String>): String = codes.sorted().joinToString(",") { "{$it}" }
