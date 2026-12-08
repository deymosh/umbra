package com.umbra.app.data.tor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorControlRepliesTest {

    @Test
    fun `given a bootstrap phase reply when parsing then returns its progress`() {
        val reply = "NOTICE BOOTSTRAP PROGRESS=45 TAG=loading_descriptors SUMMARY=\"Loading relay descriptors\""
        assertEquals(45, parseBootstrapPercent(reply))
    }

    @Test
    fun `given a finished bootstrap when parsing then returns 100`() {
        assertEquals(100, parseBootstrapPercent("NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\""))
    }

    @Test
    fun `given no reply or no progress field when parsing then returns null`() {
        assertNull(parseBootstrapPercent(null))
        assertNull(parseBootstrapPercent(""))
        assertNull(parseBootstrapPercent("NOTICE BOOTSTRAP TAG=starting"))
    }

    @Test
    fun `given an out of range progress when parsing then clamps to 100`() {
        assertEquals(100, parseBootstrapPercent("NOTICE BOOTSTRAP PROGRESS=150 TAG=x"))
    }

    @Test
    fun `given a loopback socks listener reply when parsing then returns its port`() {
        assertEquals(43117, parseSocksListenerPort("\"127.0.0.1:43117\""))
        assertEquals(9050, parseSocksListenerPort("127.0.0.1:9050"))
    }

    @Test
    fun `given no listener or a non loopback one when parsing then returns null`() {
        assertNull(parseSocksListenerPort(null))
        assertNull(parseSocksListenerPort(""))
        assertNull(parseSocksListenerPort("\"0.0.0.0:9050\""))
        assertNull(parseSocksListenerPort("\"[::1]:9050\""))
    }
}
