package com.umbra.app.data.tor

import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.bridgeLinesFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrcTest {

    private fun lines(settings: TorSettings, ports: Map<String, Int> = emptyMap(), geoIp: GeoIpFiles? = null) =
        buildTorrc(settings, bridgeLinesFor(settings), ports, geoIp).trim().lines()

    @Test
    fun `given default settings then only the base lines are written`() {
        assertEquals(listOf("SOCKSPort auto", "HTTPTunnelPort 0", "AvoidDiskWrites 1"), lines(TorSettings()))
    }

    @Test
    fun `given GeoIP files then Tor is pointed at both`() {
        val torrc = lines(TorSettings(), geoIp = GeoIpFiles("/data/geoip", "/data/geoip6"))

        assertTrue("GeoIPFile /data/geoip" in torrc)
        assertTrue("GeoIPv6File /data/geoip6" in torrc)
    }

    @Test
    fun `given Snowflake with its transport running then bridges, the plugin and every line are written`() {
        val settings = TorSettings(bridgeMode = BridgeMode.SNOWFLAKE)
        val torrc = lines(settings, ports = mapOf("snowflake" to 40001))

        assertTrue("UseBridges 1" in torrc)
        assertTrue("ClientTransportPlugin snowflake socks5 127.0.0.1:40001" in torrc)
        assertEquals(2, torrc.count { it.startsWith("Bridge snowflake ") })
    }

    @Test
    fun `given a bridge whose transport isn't running then neither it nor UseBridges is written`() {
        val torrc = lines(TorSettings(bridgeMode = BridgeMode.OBFS4), ports = mapOf("snowflake" to 40001))

        assertFalse(torrc.any { it.startsWith("Bridge") || it.startsWith("UseBridges") || it.startsWith("ClientTransportPlugin") })
    }

    @Test
    fun `given mixed custom bridges then one plugin line per transport is written`() {
        val settings = TorSettings(
            bridgeMode = BridgeMode.CUSTOM,
            customBridges = listOf(
                "obfs4 192.0.2.1:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=a iat-mode=0",
                "obfs4 192.0.2.2:443 0123456789ABCDEF0123456789ABCDEF01234568 cert=b iat-mode=0",
                "webtunnel [2001:db8::1]:443 0123456789ABCDEF0123456789ABCDEF01234569 url=https://example.com/p"
            )
        )
        val torrc = lines(settings, ports = mapOf("obfs4" to 40002, "webtunnel" to 40003))

        assertEquals(1, torrc.count { it.startsWith("ClientTransportPlugin obfs4 ") })
        assertEquals(1, torrc.count { it.startsWith("ClientTransportPlugin webtunnel ") })
        assertEquals(3, torrc.count { it.startsWith("Bridge ") })
    }

    @Test
    fun `given relay and network options then each maps to its torrc line`() {
        val torrc = lines(
            TorSettings(
                excludedCountries = setOf("us", "de"),
                exitCountries = setOf("ch"),
                strictNodes = true,
                firewallPortsOnly = true,
                useIpv6 = true,
                reducedPadding = true,
                isolateDestinations = true
            )
        )

        assertEquals("SOCKSPort auto IsolateDestAddr", torrc.first())
        assertTrue("ExcludeNodes {de},{us}" in torrc)
        assertTrue("ExitNodes {ch}" in torrc)
        assertTrue("StrictNodes 1" in torrc)
        assertTrue("ReachableAddresses accept *:80, accept *:443, reject *:*" in torrc)
        assertTrue("ClientUseIPv6 1" in torrc)
        assertTrue("ReducedConnectionPadding 1" in torrc)
    }

    @Test
    fun `given strict without any country rule then StrictNodes is left out`() {
        assertFalse("StrictNodes 1" in lines(TorSettings(strictNodes = true)))
    }
}
