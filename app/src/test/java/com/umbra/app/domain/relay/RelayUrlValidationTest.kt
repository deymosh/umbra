package com.umbra.app.domain.relay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelayUrlValidationTest {

    @Test
    fun `given websocket urls with a host then any list accepts them`() {
        assertNull(relayUrlProblem("wss://relay.example", RelayRole.OUTBOX))
        assertNull(relayUrlProblem("  WSS://Relay.Example/  ", RelayRole.INBOX))
        assertNull(relayUrlProblem("ws://relay.example", RelayRole.SEARCH))
    }

    @Test
    fun `given something that is not a websocket url then it is invalid`() {
        assertEquals(RelayUrlProblem.INVALID, relayUrlProblem("https://relay.example", RelayRole.OUTBOX))
        assertEquals(RelayUrlProblem.INVALID, relayUrlProblem("relay.example", RelayRole.OUTBOX))
        assertEquals(RelayUrlProblem.INVALID, relayUrlProblem("wss://", RelayRole.OUTBOX))
        assertEquals(RelayUrlProblem.INVALID, relayUrlProblem("", RelayRole.PRIVATE))
    }

    @Test
    fun `given a DM relay then it needs wss or an onion service`() {
        assertNull(relayUrlProblem("wss://dm.example", RelayRole.DM))
        assertNull(relayUrlProblem("ws://abcdefghijklmnop.onion", RelayRole.DM))
        assertNull(relayUrlProblem("wss://abcdefghijklmnop.onion", RelayRole.DM))
        assertEquals(RelayUrlProblem.DM_NEEDS_ENCRYPTED_TRANSPORT, relayUrlProblem("ws://dm.example", RelayRole.DM))
    }
}
