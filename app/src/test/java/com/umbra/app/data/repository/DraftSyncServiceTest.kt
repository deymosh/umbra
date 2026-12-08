package com.umbra.app.data.repository

import android.content.Intent
import com.umbra.app.data.nostr.NostrClient
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.EventFilter
import com.umbra.app.domain.nip37.DraftBody
import com.umbra.app.domain.nip37.draftEventJson
import com.umbra.app.domain.nip37.draftIdentifier
import com.umbra.app.domain.nip37.draftKind
import com.umbra.app.domain.nip45.RelayCountResult
import com.umbra.app.domain.nip55.AmberSignerGateway
import com.umbra.app.domain.nip67.EoseSignal
import com.umbra.app.domain.nip77.NegSignal
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayIssue
import com.umbra.app.domain.relay.RelayPublishResult
import com.umbra.app.domain.relay.RelayRequestInfo
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.repository.BlockedRelaysRepository
import com.umbra.app.domain.repository.DraftRepository
import com.umbra.app.domain.repository.RelayRepository
import com.umbra.app.testutil.fakes.FakeDraftDao
import com.umbra.app.testutil.fakes.FakeEventRepository
import com.umbra.app.testutil.fakes.FakeNip44Gateway
import com.umbra.app.testutil.fakes.FakeUserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftSyncServiceTest {

    private val me = "a".repeat(64)
    private val privateUrl = normalizeRelayUrl("wss://private.relay")
    private val publicUrl = normalizeRelayUrl("wss://public.relay")

    @Test
    fun `given a stored own wrap when the session starts then its draft is decrypted and merged`() = runTest {
        val nip44 = FakeNip44Gateway()
        val stored = wrap(hexId(1), "d1", 1, nip44.encode(draftEventJson(DraftBody("hello"), me, 50)), createdAt = 50)
        val harness = harness(events = listOf(stored), nip44 = nip44)

        harness.service.start(backgroundScope)
        runCurrent()

        val draft = harness.drafts.getDraft(me, "d1")!!
        assertEquals("hello", draft.content)
        assertFalse(draft.dirty)
        harness.service.stop()
    }

    @Test
    fun `given the signer will not decrypt silently when syncNow runs then the locked wrap is applied`() = runTest {
        val nip44 = FakeNip44Gateway(allowBackground = false)
        val stored = wrap(hexId(2), "d1", 1, nip44.encode(draftEventJson(DraftBody("hello"), me, 50)), createdAt = 50)
        val harness = harness(events = listOf(stored), nip44 = nip44)

        harness.service.start(backgroundScope)
        runCurrent()

        assertNull(harness.drafts.getDraft(me, "d1"))
        assertEquals(1, harness.service.lockedCount.value)

        val synced = harness.service.syncNow()

        assertTrue(synced)
        assertEquals("hello", harness.drafts.getDraft(me, "d1")?.content)
        assertEquals(0, harness.service.lockedCount.value)
        assertEquals(1, nip44.interactiveDecrypts)
        harness.service.stop()
    }

    @Test
    fun `given a pending draft when syncNow runs then it is published to the private relay only`() = runTest {
        val nip44 = FakeNip44Gateway()
        val harness = harness(
            relays = listOf(privateRelay(privateUrl), publicRelay(publicUrl)),
            connected = setOf(privateUrl, publicUrl),
            nip44 = nip44
        )
        harness.drafts.saveDraft(me, "d1", DraftBody("hello", kind = Event.KIND_TEXT_NOTE))
        harness.service.start(backgroundScope)
        runCurrent()
        assertEquals(listOf(privateUrl), harness.service.privateRelays.value)

        val synced = harness.service.syncNow()

        assertTrue(synced)
        assertEquals(1, harness.client.published.size)
        val (relayUrl, published) = harness.client.published.single()
        assertEquals(privateUrl, relayUrl)
        assertEquals(Event.KIND_DRAFT_WRAP, published.kind)
        assertEquals("d1", published.draftIdentifier())
        assertEquals(Event.KIND_TEXT_NOTE, published.draftKind())
        assertNotNull(published.tags.firstOrNull { it.getOrNull(0) == "expiration" })
        val plaintext = nip44.tryNip44DecryptInBackground(published.content, me, me)!!
        assertEquals("hello", Json.parseToJsonElement(plaintext).jsonObject["content"]?.jsonPrimitive?.content)
        assertFalse(harness.drafts.getDraft(me, "d1")!!.dirty)
        harness.service.stop()
    }

    @Test
    fun `given the only private relay is blocked when syncNow runs then nothing is published and the draft stays dirty`() = runTest {
        val harness = harness(
            relays = listOf(privateRelay(privateUrl)),
            blocked = setOf(privateUrl),
            connected = setOf(privateUrl)
        )
        harness.drafts.saveDraft(me, "d1", DraftBody("hello"))
        harness.service.start(backgroundScope)
        runCurrent()
        assertTrue(harness.service.privateRelays.value.isEmpty())

        val synced = harness.service.syncNow()

        assertTrue(synced)
        assertTrue(harness.client.published.isEmpty())
        assertTrue(harness.drafts.getDraft(me, "d1")!!.dirty)
        harness.service.stop()
    }

    @Test
    fun `given a synced draft deleted here when syncNow runs then a blank wrap goes out and the row is removed`() = runTest {
        val nip44 = FakeNip44Gateway()
        val harness = harness(relays = listOf(privateRelay(privateUrl)), connected = setOf(privateUrl), nip44 = nip44)
        harness.drafts.saveDraft(me, "d1", DraftBody("hello"))
        harness.service.start(backgroundScope)
        runCurrent()

        assertTrue(harness.service.syncNow())
        assertEquals(1, harness.client.published.size)

        harness.drafts.deleteDraft(me, "d1")
        assertNull(harness.drafts.getDraft(me, "d1"))

        val synced = harness.service.syncNow()

        assertTrue(synced)
        assertEquals(2, harness.client.published.size)
        val blank = harness.client.published.last().second
        assertEquals("", blank.content)
        assertEquals("d1", blank.draftIdentifier())
        assertTrue(harness.dao.all.none { it.id == "d1" })
        harness.service.stop()
    }

    @Test
    fun `given no private relay when syncNow runs then nothing is published and the draft stays dirty`() = runTest {
        val harness = harness(relays = emptyList(), connected = setOf(privateUrl))
        harness.drafts.saveDraft(me, "d1", DraftBody("hello"))
        harness.service.start(backgroundScope)
        runCurrent()
        assertTrue(harness.service.privateRelays.value.isEmpty())

        val synced = harness.service.syncNow()

        assertTrue(synced)
        assertTrue(harness.client.published.isEmpty())
        assertTrue(harness.drafts.getDraft(me, "d1")!!.dirty)
        harness.service.stop()
    }

    private class Harness(
        val service: DraftSyncService,
        val drafts: DraftRepository,
        val dao: FakeDraftDao,
        val client: FakeNostrClient
    )

    private fun TestScope.harness(
        relays: List<Relay> = emptyList(),
        blocked: Set<String> = emptySet(),
        connected: Set<String> = emptySet(),
        events: List<Event> = emptyList(),
        nip44: FakeNip44Gateway = FakeNip44Gateway(),
        signer: FakeAmberSignerGateway = FakeAmberSignerGateway()
    ): Harness {
        val dao = FakeDraftDao()
        val drafts = DraftRepositoryImpl(dao, clock = { 1_000L }, ioDispatcher = StandardTestDispatcher(testScheduler))
        val client = FakeNostrClient(connected)
        val blockedRelays = object : BlockedRelaysRepository {
            override val blockedRelays: StateFlow<Set<String>> = MutableStateFlow(blocked)
        }
        val service = DraftSyncService(
            eventRepository = FakeEventRepository(recentEvents = events),
            relayRepository = FakeRelayRepository(relays),
            blockedRelays = blockedRelays,
            nostrClient = client,
            userPreferences = FakeUserPreferences(initialPubkey = me),
            drafts = drafts,
            signer = signer,
            nip44 = nip44
        )
        return Harness(service, drafts, dao, client)
    }

    private fun privateRelay(url: String) = Relay(
        id = "relay-private",
        url = url,
        isReadEnabled = false,
        isWriteEnabled = false,
        isPrivateEnabled = true
    )

    private fun publicRelay(url: String) = Relay(
        id = "relay-public",
        url = url,
        isReadEnabled = true,
        isWriteEnabled = true
    )

    private fun wrap(id: String, identifier: String, draftKind: Int, content: String, createdAt: Long = 50) = Event(
        id = id,
        pubkey = me,
        createdAt = createdAt,
        kind = Event.KIND_DRAFT_WRAP,
        tags = listOf(listOf("d", identifier), listOf("k", draftKind.toString())),
        content = content,
        sig = "s".repeat(128)
    )

    private fun hexId(value: Int): String = value.toString(16).padStart(64, '0')

    private class FakeRelayRepository(relays: List<Relay>) : RelayRepository {
        private val state = MutableStateFlow(relays)

        override fun getAllRelays(): Flow<List<Relay>> = state
        override suspend fun getRelayById(id: String): Relay? = state.value.firstOrNull { it.id == id }
        override suspend fun editRelayByUrl(url: String, transform: (Relay?) -> Relay?) =
            throw UnsupportedOperationException()
        override suspend fun editRelay(id: String, transform: (Relay) -> Relay?) =
            throw UnsupportedOperationException()
        override suspend fun applyPublishedLists(lists: Map<RelayRole, Set<String>>, keepListed: Boolean) =
            throw UnsupportedOperationException()
        override suspend fun discardPendingEdits() = throw UnsupportedOperationException()
        override suspend fun bootstrapDefaultsOnFirstLogin() = throw UnsupportedOperationException()
        override suspend fun clearUserRelayConfig() = throw UnsupportedOperationException()
    }

    private class FakeNostrClient(private val connected: Set<String>) : NostrClient {
        val published = mutableListOf<Pair<String, Event>>()

        override val eventFlow: SharedFlow<Pair<String, Event>> = MutableSharedFlow()
        override val reqFlow: SharedFlow<RelayRequestInfo> = MutableSharedFlow()
        override val subscriptionEventFlow: SharedFlow<Pair<String, String>> = MutableSharedFlow()
        override val eoseFlow: SharedFlow<EoseSignal> = MutableSharedFlow()
        override val countFlow: SharedFlow<RelayCountResult> = MutableSharedFlow()
        override val negMessageFlow: SharedFlow<NegSignal> = MutableSharedFlow()
        override val relayIssueFlow: SharedFlow<RelayIssue> = MutableSharedFlow()
        override val connectedRelayUrlsFlow: StateFlow<Set<String>> = MutableStateFlow(connected)
        override val relayOpenedFlow: SharedFlow<String> = MutableSharedFlow()
        override val publishResultFlow: SharedFlow<RelayPublishResult> = MutableSharedFlow()

        override fun connect(relayUrl: String) = Result.success(Unit)
        override fun subscribe(relayUrl: String, subscriptionId: String, filters: List<EventFilter>) = Unit
        override fun requestCount(relayUrl: String, subscriptionId: String, filters: List<EventFilter>) = Unit
        override fun negOpen(relayUrl: String, subscriptionId: String, filter: EventFilter, initialMessageHex: String) = Unit
        override fun negMsg(relayUrl: String, subscriptionId: String, messageHex: String) = Unit
        override fun negClose(relayUrl: String, subscriptionId: String) = Unit
        override fun publishEvent(relayUrl: String, event: Event) {
            published += relayUrl to event
        }
        override fun publishAuthEvent(relayUrl: String, event: Event) = Unit
        override suspend fun publishEvent(event: Event) = Unit
        override suspend fun publishEventToRelays(event: Event, relayUrls: List<String>) = Unit
        override fun unsubscribe(relayUrl: String, subscriptionId: String) = Unit
        override fun disconnect(relayUrl: String) = Unit
        override fun forgetRelay(relayUrl: String) = Unit
        override fun disconnectAll() = Unit
        override fun isConnected(relayUrl: String) = relayUrl in connected
        override fun hasActiveSocket(relayUrl: String) = relayUrl in connected
        override fun isThrottled(relayUrl: String) = false
        override fun isReqUnsupported(relayUrl: String) = false
        override fun requiresSearchFilter(relayUrl: String) = false
        override fun isSubscriptionLimited(relayUrl: String) = false
        override fun isNegentropyUnsupported(relayUrl: String) = false
        override fun rejectsSubIdReuse(relayUrl: String) = false
        override fun applyChannel(channelId: String, relayUrl: String, filters: List<EventFilter>) = false
        override fun forgetSentFilters(relayUrl: String, channelId: String) = Unit
        override fun currentSubscriptionId(relayUrl: String, channelId: String): String? = null
        override fun subscribedChannelCount(relayUrl: String) = 0
        override fun resolveChannelId(relayUrl: String, subscriptionId: String): String? = null
        override fun subscriptionsForChannel(channelId: String): Set<Pair<String, String>> = emptySet()
        override fun clearChannelSubscription(relayUrl: String, channelId: String): String? = null
        override fun registerTrackedSubscription(relayUrl: String, channelId: String, filters: List<EventFilter>): String = ""
        override fun unregisterTrackedSubscription(relayUrl: String, channelId: String): String? = null
        override fun resetSubscriptionBookkeeping() = Unit
        override fun resetFailureCount(relayUrl: String) = Unit
        override fun resetAllBackoff() = Unit
    }

    private class FakeAmberSignerGateway(
        var refuse: Boolean = false,
        var refuseBackground: Boolean = false
    ) : AmberSignerGateway {
        private var counter = 0

        override fun isAmberInstalled() = true
        override fun createLoginIntent(): Intent = throw UnsupportedOperationException()
        override fun createSignEventIntent(eventJson: String, currentUserHex: String?): Intent =
            throw UnsupportedOperationException()
        override fun createStoreIntent(): Intent = throw UnsupportedOperationException()
        override fun extractPublicKeyFromResult(data: Intent?): String? = null
        override fun extractSignedEventFromResult(data: Intent?): String? = null

        override suspend fun trySignEventInBackground(eventJson: String, currentUserHex: String?): String? =
            if (refuse || refuseBackground) null else sign(eventJson, currentUserHex)

        override suspend fun signEvent(eventJson: String, currentUserHex: String?): String? =
            if (refuse) null else sign(eventJson, currentUserHex)

        override suspend fun requestPublicKey(): String? = null
        override fun openStore() = false

        private fun sign(unsignedJson: String, owner: String?): String {
            val unsigned = Json.parseToJsonElement(unsignedJson).jsonObject
            val signed = unsigned + mapOf(
                "id" to JsonPrimitive((++counter).toString(16).padStart(64, '0')),
                "pubkey" to JsonPrimitive(owner.orEmpty()),
                "sig" to JsonPrimitive("s".repeat(128))
            )
            return JsonObject(signed).toString()
        }
    }
}
