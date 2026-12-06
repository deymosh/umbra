package com.umbra.app.domain.engagement

import com.umbra.app.domain.crypto.EventCrypto
import com.umbra.app.domain.model.EngagementLink
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip57.TestInvoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteEngagersTest {

    private val note = "n".repeat(64)
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)
    private val recipient = "0".repeat(64)
    private val walletServer = "w".repeat(64)
    private val verify: (Event) -> Boolean = { it.sig == "s".repeat(128) }
    private val trustAll: (EngagementLink) -> Boolean = { true }
    private val trustNone: (EngagementLink) -> Boolean = { false }

    private fun event(id: Char, pubkey: String, kind: Int, tags: List<List<String>>, content: String = "", createdAt: Long = 10) = Event(
        id = id.toString().repeat(64),
        pubkey = pubkey,
        createdAt = createdAt,
        kind = kind,
        tags = tags,
        content = content,
        sig = "s".repeat(128)
    )

    private fun zapReceipt(id: Char, payer: String, msat: Long, comment: String = "", createdAt: Long = 50, anon: Boolean = false): Event {
        val unsigned = Event(
            id = "",
            pubkey = payer,
            createdAt = 40L,
            kind = Event.KIND_ZAP_REQUEST,
            tags = listOf(listOf("p", recipient), listOf("e", note), listOf("amount", msat.toString())) +
                if (anon) listOf(listOf("anon")) else emptyList(),
            content = comment,
            sig = "s".repeat(128)
        )
        val request = unsigned.copy(id = EventCrypto.computeEventId(unsigned))
        val tagsJson = request.tags.joinToString(",", "[", "]") { tag -> tag.joinToString(",", "[", "]") { "\"$it\"" } }
        val json = """{"id":"${request.id}","pubkey":"${request.pubkey}","created_at":${request.createdAt},""" +
            """"kind":${request.kind},"tags":$tagsJson,"content":"${request.content}","sig":"${request.sig}"}"""
        return Event(
            id = id.toString().repeat(64),
            pubkey = walletServer,
            createdAt = createdAt,
            kind = Event.KIND_ZAP_RECEIPT,
            tags = listOf(
                listOf("p", recipient),
                listOf("e", note),
                listOf("bolt11", TestInvoice.invoiceForMsat(msat)),
                listOf("description", json)
            ),
            sig = "s".repeat(128)
        )
    }

    @Test
    fun `given reactions when listing then each person shows once with their latest reaction and dislikes are left out`() {
        val events = listOf(
            event('1', alice, Event.KIND_REACTION, listOf(listOf("e", note)), "+", createdAt = 10),
            event('2', alice, Event.KIND_REACTION, listOf(listOf("e", note)), "🔥", createdAt = 20),
            event('3', bob, Event.KIND_REACTION, listOf(listOf("e", note)), "-")
        )

        val engagers = noteEngagersOf(note, events, verify, trustAll)

        assertEquals(listOf(alice), engagers.reactions.map { it.pubkey })
        assertEquals("🔥", engagers.reactions.single().content)
    }

    @Test
    fun `given a reaction to another note in the thread when listing then it is not listed`() {
        val other = "o".repeat(64)
        val reaction = event('1', alice, Event.KIND_REACTION, listOf(listOf("e", note), listOf("e", other)), "+")

        assertTrue(noteEngagersOf(note, listOf(reaction), verify, trustAll).reactions.isEmpty())
    }

    @Test
    fun `given a custom emoji reaction when listing then its image comes from the emoji tag`() {
        val reaction = event(
            '1', alice, Event.KIND_REACTION,
            listOf(listOf("e", note), listOf("emoji", "soapbox", "https://example.com/soapbox.png")),
            ":soapbox:"
        )

        val reactor = noteEngagersOf(note, listOf(reaction), verify, trustAll).reactions.single()

        assertEquals("https://example.com/soapbox.png", reactor.emoji?.url)
        assertFalse(reactor.isLike)
    }

    @Test
    fun `given reposts of both kinds when listing then each reposter is listed`() {
        val events = listOf(
            event('1', alice, Event.KIND_REPOST, listOf(listOf("e", note))),
            event('2', bob, Event.KIND_GENERIC_REPOST, listOf(listOf("e", note), listOf("k", "20")))
        )

        assertEquals(setOf(alice, bob), noteEngagersOf(note, events, verify, trustAll).reposts.map { it.pubkey }.toSet())
    }

    @Test
    fun `given a trusted zap when listing then it shows the payer, amount and comment`() {
        val zapper = noteEngagersOf(note, listOf(zapReceipt('z', alice, 2_100_000, "nice")), verify, trustAll).zaps.single()

        assertEquals(alice, zapper.pubkey)
        assertEquals(2_100L, zapper.amountSats)
        assertEquals("nice", zapper.comment)
        assertTrue(zapper.verified)
    }

    @Test
    fun `given an untrusted zap when listing then it is listed without an amount`() {
        val zapper = noteEngagersOf(note, listOf(zapReceipt('z', alice, 2_100_000)), verify, trustNone).zaps.single()

        assertFalse(zapper.verified)
        assertNull(zapper.amountSats)
    }

    @Test
    fun `given verified and unverified zaps when listing then verified come first by amount`() {
        val receipts = listOf(
            zapReceipt('x', alice, 100_000),
            zapReceipt('y', bob, 500_000),
            zapReceipt('z', recipient, 1_000_000)
        )
        val trustBig: (EngagementLink) -> Boolean = { it.sats >= 500 }

        val zaps = noteEngagersOf(note, receipts, verify, trustBig).zaps

        assertEquals(listOf(recipient, bob, alice), zaps.map { it.pubkey })
    }

    @Test
    fun `given an anonymous zap when listing then it is marked anonymous`() {
        val zapper = noteEngagersOf(note, listOf(zapReceipt('z', alice, 100_000, anon = true)), verify, trustAll).zaps.single()

        assertTrue(zapper.anonymous)
    }

    @Test
    fun `given two zaps from one payer at the same second when listing then both are separate rows`() {
        val zaps = noteEngagersOf(note, listOf(zapReceipt('x', alice, 100_000), zapReceipt('y', alice, 100_000)), verify, trustAll).zaps

        assertEquals(2, zaps.map { it.receiptId }.distinct().size)
    }

    @Test
    fun `given a receipt that does not validate when listing then it is not listed at all`() {
        val forged = event('f', walletServer, Event.KIND_ZAP_RECEIPT, listOf(listOf("e", note), listOf("bolt11", "lnbc1")))

        assertTrue(noteEngagersOf(note, listOf(forged), verify, trustAll).zaps.isEmpty())
    }

    @Test
    fun `given own reactions reposts and zaps when folding then each note is marked`() {
        val own = listOf(
            event('1', alice, Event.KIND_REACTION, listOf(listOf("e", note)), "+"),
            event('2', alice, Event.KIND_REPOST, listOf(listOf("e", note))),
            event('3', alice, Event.KIND_REACTION, listOf(listOf("e", "d".repeat(64))), "-")
        )

        val engagement = ownEngagementOf(alice, own, listOf(zapReceipt('z', alice, 2_100_000)), verify, trustAll)

        assertTrue(engagement.hasReacted(note))
        assertTrue(engagement.hasReposted(note))
        assertTrue(engagement.hasZapped(note))
        assertFalse(engagement.hasReacted("d".repeat(64)))
    }

    @Test
    fun `given someone else's or an untrusted zap when folding then the note is not marked zapped`() {
        assertFalse(ownEngagementOf(alice, emptyList(), listOf(zapReceipt('z', bob, 2_100_000)), verify, trustAll).hasZapped(note))
        assertFalse(ownEngagementOf(alice, emptyList(), listOf(zapReceipt('z', alice, 2_100_000)), verify, trustNone).hasZapped(note))
    }

    @Test
    fun `given a note id when building the sheet request then it asks for every engagement kind on that note`() {
        val filter = engagerFilters(note.uppercase()).single()

        assertEquals(ENGAGER_KINDS, filter.kinds)
        assertEquals(mapOf("e" to setOf(note)), filter.tagFilters)
        assertNull(filter.since)
    }
}
