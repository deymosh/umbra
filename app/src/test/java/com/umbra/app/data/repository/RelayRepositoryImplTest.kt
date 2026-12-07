package com.umbra.app.data.repository

import com.umbra.app.data.db.mapper.toDomain
import com.umbra.app.data.db.mapper.toEntity
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.newRelay
import com.umbra.app.testutil.fakes.FakeRelayDao
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayRepositoryImplTest {

    private lateinit var dao: FakeRelayDao

    private fun repository(vararg relays: Relay): RelayRepositoryImpl {
        dao = FakeRelayDao(relays.map { it.toEntity() })
        return RelayRepositoryImpl(dao)
    }

    // Straight from the table: getAllRelays() is a shared, replayed flow that can trail a write.
    private fun byUrl(url: String): Relay? = dao.all.firstOrNull { it.url == url }?.toDomain()

    private fun own(id: String, url: String, read: Boolean = false, write: Boolean = false) =
        Relay(id = id, url = url, isReadEnabled = read, isWriteEnabled = write)

    @Test
    fun `given an unknown url when editing it then a normalized row is created`() = runTest {
        val repo = repository()

        repo.editRelayByUrl("WSS://Relay.Example/") { it ?: newRelay("wss://relay.example").withListed(RelayRole.OUTBOX, true) }

        val stored = byUrl("wss://relay.example")!!
        assertEquals(mapOf(RelayRole.OUTBOX to true), stored.pendingRoleEdits)
        assertTrue(stored.isWriteActive)
    }

    @Test
    fun `given an edit leaving a relay on no list when storing then the row is deleted`() = runTest {
        val repo = repository(newRelay("wss://added.example").withListed(RelayRole.INBOX, true))

        repo.editRelayByUrl("wss://added.example") { it?.withListed(RelayRole.INBOX, false) }

        assertNull(byUrl("wss://added.example"))
    }

    @Test
    fun `given an own list from a relay when applying it then only that list's roles change`() = runTest {
        // A relay on the user's outbox and DM lists: applying a DM list that keeps it must not
        // touch its outbox role, and applying one that drops it must not delete the row.
        val repo = repository(own("1", "wss://both.example", write = true).copy(isDmEnabled = true))

        repo.applyPublishedLists(mapOf(RelayRole.DM to setOf("wss://both.example", "wss://dm.example")))
        assertTrue(byUrl("wss://both.example")!!.isWriteEnabled)
        assertTrue(byUrl("wss://dm.example")!!.isDmEnabled)
        assertFalse(byUrl("wss://dm.example")!!.isWriteEnabled)

        repo.applyPublishedLists(mapOf(RelayRole.DM to setOf("wss://dm.example")))
        val both = byUrl("wss://both.example")!!
        assertFalse(both.isDmEnabled)
        assertTrue(both.isWriteEnabled)
    }

    @Test
    fun `given the last published role dropped when applying a list then the relay is removed`() = runTest {
        val repo = repository(own("1", "wss://old.example", read = true), own("2", "wss://kept.example", read = true))

        repo.applyPublishedLists(mapOf(RelayRole.INBOX to setOf("wss://kept.example"), RelayRole.OUTBOX to emptySet()))

        assertNull(byUrl("wss://old.example"))
        assertTrue(byUrl("wss://kept.example")!!.isReadEnabled)
    }

    @Test
    fun `given pending edits when a newer list arrives then differing edits stay and matching ones clear`() = runTest {
        val repo = repository(
            own("1", "wss://removing.example", write = true).withListed(RelayRole.OUTBOX, false),
            newRelay("wss://adding.example").withListed(RelayRole.OUTBOX, true),
            newRelay("wss://other-client.example").withListed(RelayRole.OUTBOX, true)
        )

        // Another client published an outbox list that already contains one of the additions.
        repo.applyPublishedLists(mapOf(RelayRole.OUTBOX to setOf("wss://removing.example", "wss://other-client.example")))

        assertEquals(mapOf(RelayRole.OUTBOX to false), byUrl("wss://removing.example")!!.pendingRoleEdits)
        assertEquals(mapOf(RelayRole.OUTBOX to true), byUrl("wss://adding.example")!!.pendingRoleEdits)
        val matched = byUrl("wss://other-client.example")!!
        assertTrue(matched.pendingRoleEdits.isEmpty())
        assertTrue(matched.isWriteEnabled)
    }

    @Test
    fun `given a published list when committing it then removed relays go and added relays become published`() = runTest {
        val repo = repository(
            own("1", "wss://removing.example", write = true).withListed(RelayRole.OUTBOX, false),
            newRelay("wss://adding.example", discovered = true).withListed(RelayRole.OUTBOX, true)
        )

        repo.applyPublishedLists(mapOf(RelayRole.OUTBOX to setOf("wss://adding.example")))

        assertNull(byUrl("wss://removing.example"))
        val added = byUrl("wss://adding.example")!!
        assertTrue(added.isWriteEnabled)
        assertFalse(added.isDiscovered)
        assertTrue(added.pendingRoleEdits.isEmpty())
    }

    @Test
    fun `given edits made while the signer was open when committing a publish then they stay pending`() = runTest {
        // Published: removing (outbox). The user removed it and published; while the signer was
        // open they pressed Undo (edit gone) and added late.example.
        val repo = repository(
            own("1", "wss://removing.example", write = true),
            newRelay("wss://late.example").withListed(RelayRole.OUTBOX, true)
        )

        repo.applyPublishedLists(mapOf(RelayRole.OUTBOX to emptySet()), keepListed = true)

        val undone = byUrl("wss://removing.example")!!
        assertFalse(undone.isWriteEnabled)
        assertEquals(mapOf(RelayRole.OUTBOX to true), undone.pendingRoleEdits)
        assertTrue(undone.isWriteActive)
        assertEquals(mapOf(RelayRole.OUTBOX to true), byUrl("wss://late.example")!!.pendingRoleEdits)
    }

    @Test
    fun `given pending edits when discarding then removals are restored, typed additions dropped and discovered ones return`() = runTest {
        val repo = repository(
            own("1", "wss://removing.example", write = true).withListed(RelayRole.OUTBOX, false),
            newRelay("wss://typed.example").withListed(RelayRole.OUTBOX, true),
            newRelay("wss://discovered.example", discovered = true).withListed(RelayRole.INBOX, true)
        )

        repo.discardPendingEdits()

        val restored = byUrl("wss://removing.example")!!
        assertTrue(restored.isWriteActive)
        assertTrue(restored.pendingRoleEdits.isEmpty())
        assertNull(byUrl("wss://typed.example"))
        val discovered = byUrl("wss://discovered.example")!!
        assertTrue(discovered.isDiscovered)
        assertFalse(discovered.hasAnyAssignedRole())
    }
}
