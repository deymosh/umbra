package com.umbra.app.domain.engagement

import androidx.compose.runtime.Immutable
import com.umbra.app.domain.model.EngagementLink
import com.umbra.app.domain.model.EngagementType
import com.umbra.app.domain.model.engagementLinksOf
import com.umbra.app.domain.model.toEngagementLink
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.EventFilter
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.nip30.extractCustomEmojis
import com.umbra.app.domain.nip57.ZapReceiptValidation
import com.umbra.app.domain.nip57.isAnonymousZapRequest
import com.umbra.app.domain.nip57.validateZapReceipt

/** One person's NIP-25 reaction to a note. [content] is "+" for a plain like. */
@Immutable
data class Reactor(
    val pubkey: String,
    val content: String,
    val emoji: CustomEmoji?,
    val createdAt: Long
) {
    val isLike: Boolean get() = content == "+" || content.isEmpty()
}

/** One person's NIP-18 repost of a note. */
@Immutable
data class Reposter(val pubkey: String, val createdAt: Long)

/**
 * One NIP-57 zap on a note. [verified] means the receipt is signed by the recipient's LNURL
 * `nostrPubkey` and pays someone the note pays, so its amount counts toward the note's total. An
 * unverified zap carries no amount: on such a receipt the amount is a tag anyone can write.
 * [receiptId] tells two payments apart. An [anonymous] zap (NIP-57 `anon` tag) is signed by a
 * throwaway key, so [pubkey] is not the payer and must not be shown as a person.
 */
@Immutable
data class Zapper(
    val receiptId: String,
    val pubkey: String,
    val amountSats: Long?,
    val comment: String?,
    val verified: Boolean,
    val createdAt: Long,
    val anonymous: Boolean = false
)

/** Who reacted to, reposted and zapped one note: newest first, largest verified zap first. */
@Immutable
data class NoteEngagers(
    val reactions: List<Reactor> = emptyList(),
    val reposts: List<Reposter> = emptyList(),
    val zaps: List<Zapper> = emptyList()
)

/**
 * The people behind [noteId]'s reactions, reposts and zaps among [events], under the same rule the
 * counts use ([engagementLinksOf]): a dislike is never listed, a reaction counts toward its last
 * `e` tag, and a zap receipt must validate (NIP-57 Appendix F). [zapTrusted] says whether one
 * validated zap's amount counts toward the note (see `zapCountsToward`); it is asked only for
 * zaps on [noteId].
 *
 * Each person is listed once per list — their latest reaction, their latest repost — except
 * zaps, where every payment is its own row.
 */
fun noteEngagersOf(
    noteId: String,
    events: Collection<Event>,
    verifySignature: (Event) -> Boolean,
    zapTrusted: (EngagementLink) -> Boolean
): NoteEngagers {
    val target = noteId.lowercase()
    val reactions = ArrayList<Reactor>()
    val reposts = ArrayList<Reposter>()
    val zaps = ArrayList<Zapper>()
    events.distinctBy { it.id }.forEach { event ->
        // A receipt is validated once here and its link rebuilt from that result, since the
        // comment isn't part of the link and validation verifies a signature.
        val validZap = if (event.kind == Event.KIND_ZAP_RECEIPT) {
            validateZapReceipt(event, verifySignature) as? ZapReceiptValidation.Valid ?: return@forEach
        } else {
            null
        }
        val link = (if (validZap != null) listOfNotNull(validZap.toEngagementLink()) else engagementLinksOf(event, verifySignature))
            .firstOrNull { it.targetId == target } ?: return@forEach
        when (link.type) {
            EngagementType.REACTION -> reactions += Reactor(
                pubkey = event.pubkey.lowercase(),
                content = event.content.trim(),
                emoji = reactionEmojiOf(event),
                createdAt = event.createdAt
            )
            EngagementType.REPOST -> reposts += Reposter(event.pubkey.lowercase(), event.createdAt)
            EngagementType.ZAP -> {
                val sender = link.zapSender ?: return@forEach
                val trusted = zapTrusted(link)
                val comment = validZap?.comment?.trim()?.takeIf { it.isNotEmpty() }
                zaps += Zapper(
                    receiptId = event.id.lowercase(),
                    pubkey = sender,
                    amountSats = link.sats.takeIf { trusted },
                    comment = comment,
                    verified = trusted,
                    createdAt = event.createdAt,
                    anonymous = isAnonymousZapRequest(event)
                )
            }
            EngagementType.REPLY -> Unit
        }
    }
    return NoteEngagers(
        reactions = reactions.sortedByDescending { it.createdAt }.distinctBy { it.pubkey },
        reposts = reposts.sortedByDescending { it.createdAt }.distinctBy { it.pubkey },
        zaps = zaps.sortedWith(
            compareByDescending<Zapper> { it.verified }
                .thenByDescending { it.amountSats ?: 0L }
                .thenByDescending { it.createdAt }
        )
    )
}

/** Kinds that list someone under a note: reactions, both repost kinds and zap receipts. */
val ENGAGER_KINDS: Set<Int> = setOf(
    Event.KIND_REACTION,
    Event.KIND_REPOST,
    Event.KIND_GENERIC_REPOST,
    Event.KIND_ZAP_RECEIPT
)

/** How many engagement events one sheet asks each relay for. */
const val ENGAGERS_LIMIT = 500

/** The REQ behind an open engagers sheet: everything of [ENGAGER_KINDS] pointing at [noteId], any age. */
fun engagerFilters(noteId: String): List<EventFilter> =
    listOf(EventFilter(kinds = ENGAGER_KINDS, tagFilters = mapOf("e" to setOf(noteId.lowercase())), limit = ENGAGERS_LIMIT))

/** The NIP-30 image behind a `:shortcode:` reaction, when the reaction carries its `emoji` tag. */
private fun reactionEmojiOf(event: Event): CustomEmoji? {
    val content = event.content.trim()
    if (content.length < 3 || !content.startsWith(':') || !content.endsWith(':')) return null
    return extractCustomEmojis(event.tags)[content.substring(1, content.length - 1)]
}

/**
 * Notes the signed-in user has already engaged with: reacted to (not with a dislike), reposted,
 * or zapped with a receipt whose amount counts. Drives the filled like, repost and zap chips.
 */
@Immutable
data class OwnEngagement(
    val reacted: Set<String> = emptySet(),
    val reposted: Set<String> = emptySet(),
    val zapped: Set<String> = emptySet()
) {
    fun hasReacted(noteId: String) = noteId.lowercase() in reacted
    fun hasReposted(noteId: String) = noteId.lowercase() in reposted
    fun hasZapped(noteId: String) = noteId.lowercase() in zapped
}

/**
 * [OwnEngagement] from the user's own reactions and reposts ([ownEvents]) and the zap receipts for
 * payments they sent ([zapReceipts]). A receipt counts only when the user signed the zap request it
 * wraps ([selfPubkey]) and [zapTrusted] accepts it, so a forged receipt never marks a note zapped.
 */
fun ownEngagementOf(
    selfPubkey: String,
    ownEvents: Collection<Event>,
    zapReceipts: Collection<Event>,
    verifySignature: (Event) -> Boolean,
    zapTrusted: (EngagementLink) -> Boolean
): OwnEngagement {
    val self = selfPubkey.lowercase()
    val reacted = HashSet<String>()
    val reposted = HashSet<String>()
    ownEvents.forEach { event ->
        if (!event.pubkey.equals(self, ignoreCase = true)) return@forEach
        engagementLinksOf(event, verifySignature).forEach { link ->
            when (link.type) {
                EngagementType.REACTION -> reacted += link.targetId
                EngagementType.REPOST -> reposted += link.targetId
                else -> Unit
            }
        }
    }
    val zapped = HashSet<String>()
    zapReceipts.forEach { receipt ->
        engagementLinksOf(receipt, verifySignature).forEach { link ->
            if (link.type == EngagementType.ZAP && link.zapSender == self && zapTrusted(link)) zapped += link.targetId
        }
    }
    return OwnEngagement(reacted, reposted, zapped)
}
