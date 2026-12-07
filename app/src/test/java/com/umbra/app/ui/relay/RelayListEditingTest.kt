package com.umbra.app.ui.relay

import com.umbra.app.data.db.mapper.toDomain
import com.umbra.app.data.repository.RelayRepositoryImpl
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.OwnRelayList
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.newRelay
import com.umbra.app.testutil.fakes.FakeEventRepository
import com.umbra.app.testutil.fakes.FakeRelayDao
import com.umbra.app.testutil.fakes.FakeUserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [RelayListEditCoordinator] against the real repository, plus the publish snapshot helpers. */
class RelayListEditingTest {

    private val dao = FakeRelayDao()
    private val repository = RelayRepositoryImpl(dao)
    private val state = MutableStateFlow(RelayConfigState())

    private fun editor(scope: CoroutineScope, pubkey: String = "a".repeat(64)) = RelayListEditCoordinator(
        relayRepository = repository,
        eventRepository = FakeEventRepository(),
        userPreferences = FakeUserPreferences(initialPubkey = pubkey),
        state = state,
        scope = scope
    )

    // Straight from the table: getAllRelays() is a shared, replayed flow that can trail a write.
    private fun stored(url: String): Relay? = dao.all.firstOrNull { it.url == url }?.toDomain()

    @Test
    fun `given a typed url when adding it to a list then it is stored as an unpublished addition`() = runTest {
        val error = editor(this).addRelay(RelayRole.SEARCH, " WSS://Search.Example/ ")
        advanceUntilIdle()

        assertNull(error)
        assertEquals(mapOf(RelayRole.SEARCH to true), stored("wss://search.example")?.pendingRoleEdits)
    }

    @Test
    fun `given bad input when adding then the field gets the reason and nothing is stored`() = runTest {
        val editor = editor(this)

        assertEquals(RelayAddError.INVALID_URL, editor.addRelay(RelayRole.OUTBOX, "relay.example"))
        assertEquals(RelayAddError.DM_NEEDS_ENCRYPTED_TRANSPORT, editor.addRelay(RelayRole.DM, "ws://dm.example"))
        advanceUntilIdle()
        assertTrue(dao.all.isEmpty())

        state.value = state.value.copy(relays = listOf(newRelay("wss://listed.example").withPublished(RelayRole.INBOX, true)))
        assertEquals(RelayAddError.ALREADY_LISTED, editor.addRelay(RelayRole.INBOX, "wss://listed.example/"))
    }

    @Test
    fun `given a removed relay when undoing then it is back to its published state`() = runTest {
        repository.applyPublishedLists(mapOf(RelayRole.OUTBOX to setOf("wss://relay.example")))
        val editor = editor(this)

        editor.setListed("wss://relay.example", RelayRole.OUTBOX, listed = false)
        advanceUntilIdle()
        assertEquals(mapOf(RelayRole.OUTBOX to false), stored("wss://relay.example")?.pendingRoleEdits)

        editor.setListed("wss://relay.example", RelayRole.OUTBOX, listed = true)
        advanceUntilIdle()
        assertEquals(emptyMap<RelayRole, Boolean>(), stored("wss://relay.example")?.pendingRoleEdits)
    }

    @Test
    fun `given an anonymous session when editing then outbox edits apply directly and inbox is refused`() = runTest {
        val editor = editor(this, pubkey = UserPreferences.ANONYMOUS_PUBKEY)

        assertNull(editor.addRelay(RelayRole.OUTBOX, "wss://relay.example"))
        assertEquals(RelayAddError.NOT_ALLOWED_ANONYMOUS, editor.addRelay(RelayRole.INBOX, "wss://inbox.example"))
        advanceUntilIdle()

        val relay = stored("wss://relay.example")!!
        assertTrue(relay.isWriteEnabled)
        assertTrue(relay.pendingRoleEdits.isEmpty())
        assertNull(stored("wss://inbox.example"))
    }

    @Test
    fun `given a discovered relay when switching it off then only discovered relays obey`() = runTest {
        repository.editRelayByUrl("wss://discovered.example") { newRelay("wss://discovered.example", discovered = true) }
        repository.applyPublishedLists(mapOf(RelayRole.OUTBOX to setOf("wss://own.example")))
        val editor = editor(this)

        editor.setDiscoveredRelayEnabled("wss://discovered.example", enabled = false)
        editor.setDiscoveredRelayEnabled("wss://own.example", enabled = false)
        advanceUntilIdle()

        assertFalse(stored("wss://discovered.example")!!.isEnabled)
        assertTrue(stored("wss://own.example")!!.isEnabled)
    }

    @Test
    fun `given edits across lists when snapshotting for publish then each list carries its listed relays in order`() {
        val relays = listOf(
            newRelay("wss://out.example").withPublished(RelayRole.OUTBOX, true).withListed(RelayRole.INBOX, true),
            newRelay("wss://gone.example").withPublished(RelayRole.OUTBOX, true).withListed(RelayRole.OUTBOX, false),
            newRelay("wss://private.example").withListed(RelayRole.PRIVATE, true)
        )

        assertEquals(listOf(OwnRelayList.RELAYS, OwnRelayList.PRIVATE), listsWithPendingEdits(relays))
        assertEquals(
            mapOf(RelayRole.OUTBOX to setOf("wss://out.example"), RelayRole.INBOX to setOf("wss://out.example")),
            listedUrls(relays, OwnRelayList.RELAYS)
        )
        assertEquals(mapOf(RelayRole.PRIVATE to setOf("wss://private.example")), listedUrls(relays, OwnRelayList.PRIVATE))
    }
}
