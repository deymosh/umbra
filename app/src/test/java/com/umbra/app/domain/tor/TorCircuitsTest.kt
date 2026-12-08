package com.umbra.app.domain.tor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorCircuitsTest {

    private val guard = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
    private val middle = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"
    private val exit = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC"

    @Test
    fun `given circuit-status lines when parsed then only built circuits are kept with path, nicknames and purpose`() {
        val raw = """
            12 BUILT ${'$'}$guard~GuardNick,${'$'}$middle~MiddleNick,${'$'}$exit BUILD_FLAGS=NEED_CAPACITY PURPOSE=GENERAL TIME_CREATED=2026-12-08T10:00:00.000000
            13 EXTENDED ${'$'}$guard~GuardNick PURPOSE=GENERAL
            14 BUILT ${'$'}$guard=GuardNick,${'$'}$middle PURPOSE=HS_CLIENT_REND
        """.trimIndent()

        val circuits = parseCircuitStatus(raw)

        assertEquals(listOf("12", "14"), circuits.map { it.id })
        assertEquals(listOf(guard, middle, exit), circuits[0].path)
        assertEquals(mapOf(guard to "GuardNick", middle to "MiddleNick"), circuits[0].nicknames)
        assertEquals("GENERAL", circuits[0].purpose)
        assertEquals(1_796_724_000L, circuits[0].createdAt)
        assertEquals(mapOf(guard to "GuardNick"), circuits[1].nicknames)
        assertEquals(TorCircuitPurpose.ONION_SERVICE, TorCircuitPurpose.fromTor(circuits[1].purpose))
    }

    @Test
    fun `given empty or malformed status when parsed then nothing is returned`() {
        assertEquals(emptyList<CircuitStatusLine>(), parseCircuitStatus(null))
        assertEquals(emptyList<CircuitStatusLine>(), parseCircuitStatus("5 BUILT notapath PURPOSE=GENERAL"))
    }

    @Test
    fun `given purposes when mapped then general, onion and housekeeping are told apart`() {
        assertEquals(TorCircuitPurpose.GENERAL, TorCircuitPurpose.fromTor("GENERAL"))
        assertEquals(TorCircuitPurpose.GENERAL, TorCircuitPurpose.fromTor(null))
        assertEquals(TorCircuitPurpose.ONION_SERVICE, TorCircuitPurpose.fromTor("HS_CLIENT_INTRO"))
        assertEquals(TorCircuitPurpose.INTERNAL, TorCircuitPurpose.fromTor("MEASURE_TIMEOUT"))
    }

    @Test
    fun `given a router status entry when parsed then nickname, address, flags and bandwidth are read`() {
        val raw = """
            r niceRelay AAAAAAAAAAAAAAAAAAAAAAAAAAA BBBBBBBBBBBBBBBBBBBBBBBBBBB 2026-12-08 09:12:03 185.220.101.4 9001 0
            a [2001:db8::4]:9001
            s Exit Fast Guard Running Stable V2Dir Valid
            w Bandwidth=12400
        """.trimIndent()

        val status = parseRouterStatus(raw)!!

        assertEquals("niceRelay", status.nickname)
        assertEquals("185.220.101.4", status.address)
        assertEquals(listOf("Exit", "Fast", "Guard", "Running", "Stable", "V2Dir", "Valid"), status.flags)
        assertEquals(12_400L, status.bandwidthKbps)
    }

    @Test
    fun `given a microdescriptor-style entry without digest when parsed then the address is still found`() {
        val raw = "r small AAAAAAAAAAAAAAAAAAAAAAAAAAA 2026-12-08 09:12:03 10.1.2.3 443 0"

        assertEquals("10.1.2.3", parseRouterStatus(raw)!!.address)
        assertNull(parseRouterStatus(""))
    }

    @Test
    fun `given stream-status when parsed then hosts are grouped by circuit, unattached streams dropped`() {
        val raw = """
            1 SUCCEEDED 12 relay.example.com:443
            2 SUCCEEDED 12 nos.example:443
            3 SUCCEEDED 12 relay.example.com:443
            4 NEW 0 pending.example:443
            5 SUCCEEDED 14 abcdefghijklmnop.onion:443
        """.trimIndent()

        assertEquals(
            mapOf("12" to listOf("nos.example", "relay.example.com"), "14" to listOf("abcdefghijklmnop.onion")),
            parseStreamTargets(raw)
        )
    }

    @Test
    fun `given GeoIP answers when normalized then unknown ones are null`() {
        assertEquals("de", normalizeGeoIpCountry("DE"))
        assertNull(normalizeGeoIpCountry("??"))
        assertNull(normalizeGeoIpCountry(""))
        assertNull(normalizeGeoIpCountry(null))
    }
}
