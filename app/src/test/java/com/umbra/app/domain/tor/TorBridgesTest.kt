package com.umbra.app.domain.tor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorBridgesTest {

    private val obfs4 = "obfs4 192.0.2.10:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=abc iat-mode=0"
    private val webtunnel = "webtunnel [2001:db8::1]:443 89ABCDEF0123456789ABCDEF0123456789ABCDEF url=https://example.com/secret-path"

    @Test
    fun `given an obfs4 line with the Bridge prefix when parsed then transport, address and fingerprint are read`() {
        val line = parseBridgeLine("Bridge $obfs4")!!

        assertEquals("obfs4", line.transport)
        assertEquals("192.0.2.10:443", line.address)
        assertEquals("0123456789ABCDEF0123456789ABCDEF01234567", line.fingerprint)
        assertEquals(obfs4, line.raw)
    }

    @Test
    fun `given a webtunnel line with an IPv6 address when parsed then it is accepted`() {
        val line = parseBridgeLine(webtunnel)!!

        assertEquals("webtunnel", line.transport)
        assertEquals("[2001:db8::1]:443", line.address)
    }

    @Test
    fun `given extra whitespace when parsed then the line is normalized to single spaces`() {
        assertEquals(obfs4, parseBridgeLine("  " + obfs4.replace(" ", "   ") + "  ")!!.raw)
    }

    @Test
    fun `given a vanilla bridge, an unknown transport or a bad address when parsed then each is rejected`() {
        assertNull(parseBridgeLine("192.0.2.10:443 0123456789ABCDEF0123456789ABCDEF01234567"))
        assertNull(parseBridgeLine("obfs3 192.0.2.10:443"))
        assertNull(parseBridgeLine("obfs4 example.com:443"))
        assertNull(parseBridgeLine("obfs4 192.0.2.10:70000"))
        assertNull(parseBridgeLine("obfs4"))
    }

    @Test
    fun `given pasted text with blanks, duplicates and junk when parsed then valid and invalid lines are split`() {
        val parsed = parseBridgeLines("$obfs4\n\n$obfs4\nnot a bridge\n$webtunnel\n")

        assertEquals(listOf(obfs4, webtunnel), parsed.valid.map { it.raw })
        assertEquals(listOf("not a bridge"), parsed.invalid)
    }

    @Test
    fun `every built-in bridge line parses`() {
        val all = BuiltInBridges.OBFS4 + BuiltInBridges.SNOWFLAKE + BuiltInBridges.MEEK
        assertTrue(all.all { parseBridgeLine(it) != null })
    }

    @Test
    fun `given each bridge mode when resolved then the matching lines are used`() {
        assertEquals(emptyList<BridgeLine>(), bridgeLinesFor(TorSettings()))
        assertEquals(setOf("snowflake"), bridgeLinesFor(TorSettings(bridgeMode = BridgeMode.SNOWFLAKE)).map { it.transport }.toSet())
        assertEquals(7, bridgeLinesFor(TorSettings(bridgeMode = BridgeMode.OBFS4)).size)
        assertEquals(setOf("meek_lite"), bridgeLinesFor(TorSettings(bridgeMode = BridgeMode.MEEK)).map { it.transport }.toSet())
        assertEquals(
            listOf(webtunnel),
            bridgeLinesFor(TorSettings(bridgeMode = BridgeMode.CUSTOM, customBridges = listOf(webtunnel, "junk"))).map { it.raw }
        )
    }

    @Test
    fun `given custom mode without usable lines then bridges are not in use`() {
        assertEquals(false, TorSettings(bridgeMode = BridgeMode.CUSTOM, customBridges = listOf("junk")).usesBridges)
        assertEquals(true, TorSettings(bridgeMode = BridgeMode.SNOWFLAKE).usesBridges)
    }

    @Test
    fun `given country codes in any case and junk when normalized then only two-letter codes remain, lowercased`() {
        assertEquals(setOf("de", "us"), normalizeCountryCodes(listOf("DE", " us ", "usa", "1a", "")))
    }
}
