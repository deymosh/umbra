package com.umbra.app.data.repository

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.BlockedRelaysSnapshot
import com.umbra.app.domain.nip51.encodePrivateTags
import com.umbra.app.domain.usecase.DecryptOwnListItemsUseCase
import com.umbra.app.testutil.fakes.FakeEventRepository
import com.umbra.app.testutil.fakes.FakeNip44Gateway
import com.umbra.app.testutil.fakes.FakeUserPreferences
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedRelaysSyncTest {

    private val me = "a".repeat(64)
    private val nip44 = FakeNip44Gateway(allowBackground = false)
    private val prefs = FakeUserPreferences(initialPubkey = me)

    private fun list(content: String, vararg publicRelays: String, createdAt: Long = 10) = Event(
        id = createdAt.toString().padStart(64, '0'),
        pubkey = me,
        createdAt = createdAt,
        kind = Event.KIND_BLOCKED_RELAYS,
        tags = publicRelays.map { listOf("relay", it) },
        content = content,
        sig = "s".repeat(128)
    )

    private fun privately(vararg relays: String): String = nip44.encode(encodePrivateTags(relays.map { listOf("relay", it) }))

    /** One session: a fresh sync (and decrypt cache) reading [stored] against the shared prefs. */
    private fun kotlinx.coroutines.test.TestScope.session(stored: Event, blocked: BlockedRelaysRepositoryImpl) {
        val sync = BlockedRelaysSync(
            eventRepository = FakeEventRepository(recentEvents = listOf(stored)),
            userPreferences = prefs,
            blockedRelays = blocked,
            decryptOwnListItems = DecryptOwnListItemsUseCase(nip44, prefs)
        )
        sync.start(backgroundScope)
        // runCurrent, not advanceUntilIdle: work in backgroundScope alone never counts as pending.
        runCurrent()
        sync.stop()
    }

    @Test
    fun `given public and private blocks when the list is read then both are enforced and stored`() = runTest {
        val blocked = BlockedRelaysRepositoryImpl(prefs)

        session(list(privately("wss://secret.relay"), "wss://Public.Relay/"), blocked)

        assertTrue(blocked.isBlocked("wss://public.relay"))
        assertTrue(blocked.isBlocked("wss://secret.relay/"))
        assertFalse(blocked.isBlocked("wss://fine.relay"))
        assertEquals(setOf("wss://public.relay", "wss://secret.relay"), prefs.storedBlockedRelays?.relays)
        assertEquals(1, nip44.interactiveDecrypts)
    }

    @Test
    fun `given an unchanged list in a later session when it is read again then the signer is not asked`() = runTest {
        val stored = list(privately("wss://secret.relay"))
        session(stored, BlockedRelaysRepositoryImpl(prefs))

        val restarted = BlockedRelaysRepositoryImpl(prefs)
        assertTrue("the stored snapshot holds before any relay or signer answers", restarted.isBlocked("wss://secret.relay"))
        session(stored, restarted)

        assertEquals(1, nip44.interactiveDecrypts)
        assertTrue(restarted.isBlocked("wss://secret.relay"))
    }

    @Test
    fun `given a changed list the signer refuses to read when it is read then the old private blocks stay`() = runTest {
        val blocked = BlockedRelaysRepositoryImpl(prefs)
        session(list(privately("wss://secret.relay")), blocked)

        nip44.refuse = true
        session(list(privately("wss://other.relay"), "wss://public.relay", createdAt = 20), blocked)

        assertTrue(blocked.isBlocked("wss://secret.relay"))
        assertTrue(blocked.isBlocked("wss://public.relay"))
        assertFalse(blocked.isBlocked("wss://other.relay"))
    }

    @Test
    fun `given a snapshot of another account when someone else is signed in then nothing is blocked`() {
        prefs.storedBlockedRelays = BlockedRelaysSnapshot(ownerPubkey = "b".repeat(64), relays = setOf("wss://bad.relay"))

        assertFalse(BlockedRelaysRepositoryImpl(prefs).isBlocked("wss://bad.relay"))
    }
}
