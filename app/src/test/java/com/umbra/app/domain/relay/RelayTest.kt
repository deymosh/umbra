package com.umbra.app.domain.relay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayTest {

    private fun ownOutbox() = Relay(id = "r", url = "wss://relay.example", isReadEnabled = false, isWriteEnabled = true)

    @Test
    fun `given a pending edit when reading a role then the edit wins over the published flag`() {
        val relay = ownOutbox().withListed(RelayRole.OUTBOX, false).withListed(RelayRole.SEARCH, true)

        assertFalse(relay.isListed(RelayRole.OUTBOX))
        assertTrue(relay.isPublished(RelayRole.OUTBOX))
        assertTrue(relay.isListed(RelayRole.SEARCH))
        assertFalse(relay.isWriteActive)
        assertTrue(relay.isSearchActive)
    }

    @Test
    fun `given an edit matching the published flag when normalizing then the edit is dropped`() {
        val relay = ownOutbox().withListed(RelayRole.OUTBOX, true).withListed(RelayRole.INBOX, false)

        assertEquals(emptyMap<RelayRole, Boolean>(), relay.normalized()?.pendingRoleEdits)
    }

    @Test
    fun `given a published relay taken off its only list when normalizing then it is kept until published`() {
        val removed = ownOutbox().withListed(RelayRole.OUTBOX, false).normalized()

        assertEquals(mapOf(RelayRole.OUTBOX to false), removed?.pendingRoleEdits)
        assertFalse(removed!!.isConnectable)
    }

    @Test
    fun `given a relay on no list, published or pending, when normalizing then it is deleted unless discovered`() {
        val orphan = Relay(id = "r", url = "wss://relay.example", isReadEnabled = false, isWriteEnabled = false)

        assertNull(orphan.normalized())
        assertEquals(orphan.copy(isDiscovered = true), orphan.copy(isDiscovered = true).normalized())
    }

    @Test
    fun `given a switched-off discovered relay put on a list when normalizing then it is on and stays discovered until published`() {
        val relay = newRelay("wss://relay.example", discovered = true).copy(isEnabled = false)
            .withListed(RelayRole.INBOX, true)
            .normalized()!!

        assertTrue(relay.isEnabled)
        assertTrue(relay.isDiscovered)
        assertTrue(relay.isReadActive)

        val published = relay.withPublished(RelayRole.INBOX, true).normalized()!!
        assertFalse(published.isDiscovered)
        assertEquals(emptyMap<RelayRole, Boolean>(), published.pendingRoleEdits)
    }

    @Test
    fun `given a relay only on the private list then it is the user's own but not dialed`() {
        val relay = newRelay("wss://private.example").withPublished(RelayRole.PRIVATE, true).normalized()!!

        assertTrue(relay.hasAnyAssignedRole())
        assertFalse(relay.hasAnyActiveRole())
        assertFalse(relay.isConnectable)
        assertTrue(isOwnRelay(relay))
    }

    @Test
    fun `given each role then it maps to the list it is published in`() {
        assertEquals(OwnRelayList.RELAYS, RelayRole.OUTBOX.list)
        assertEquals(OwnRelayList.RELAYS, RelayRole.INBOX.list)
        assertEquals(OwnRelayList.DM, RelayRole.DM.list)
        assertEquals(OwnRelayList.SEARCH, RelayRole.SEARCH.list)
        assertEquals(OwnRelayList.INDEX, RelayRole.INDEX.list)
        assertEquals(OwnRelayList.PRIVATE, RelayRole.PRIVATE.list)
    }
}
