package com.umbra.app.domain.nip51

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.relay.normalizeRelayUrl
import kotlinx.serialization.Serializable

/** NIP-51 blocked relays list (kind 10006): relays clients should never connect to. */
data class BlockedRelaysList(
    val ownerPubkey: String,
    val relayUrls: Set<String>,
    val updatedAt: Long
)

/**
 * What Umbra enforces from the signed-in user's own blocked-relays list, kept encrypted on the
 * device so the block holds from the first dial after a restart, before relays or the signer
 * answer. [relays] is every blocked relay, public and private; [privateContent] is the list
 * ciphertext [privateRelays] were decrypted from, so an unchanged list is never decrypted again.
 */
@Serializable
data class BlockedRelaysSnapshot(
    val ownerPubkey: String,
    val relays: Set<String>,
    val privateContent: String = "",
    val privateRelays: Set<String> = emptySet()
)

/** NIP-51 blocked relays (kind 10006) name each relay in a `relay` tag, public or private. */
const val BLOCKED_RELAY_TAG = "relay"

/** Returns null if [event] is not kind 10006. */
fun extractBlockedRelaysList(event: Event): BlockedRelaysList? {
    if (event.kind != Event.KIND_BLOCKED_RELAYS) return null
    return BlockedRelaysList(
        ownerPubkey = event.pubkey.lowercase(),
        relayUrls = parseRelayTagUrls(event),
        updatedAt = event.createdAt
    )
}

/**
 * The normalized relays [tags] block: every `relay` tag, whether it came from the list's public
 * tags or its decrypted private items. Unlike favourites, nothing is filtered out for being
 * undialable: blocking an address Umbra would never dial anyway costs nothing.
 */
fun blockedRelaysIn(tags: List<List<String>>): Set<String> =
    tags.asSequence()
        .filter { it.size >= 2 && it[0] == BLOCKED_RELAY_TAG }
        .map { normalizeRelayUrl(it[1]) }
        .filter { it.isNotBlank() }
        .toSet()

/** The public relays on a blocked-relays [list]; empty for no list or another kind. */
fun publicBlockedRelaysOf(list: Event?): Set<String> {
    if (list == null || list.kind != Event.KIND_BLOCKED_RELAYS) return emptySet()
    return blockedRelaysIn(list.tags)
}

/**
 * The edit that blocks [relayUrl] or lifts the block. A block adds the normalized URL; lifting it
 * names every spelling of the relay found among the [list]'s public tags and its decrypted
 * [privateTags] (a trailing slash, a different case, wss:// for an onion), since [applyListEdit]
 * matches values exactly apart from case.
 */
fun blockedRelayEdit(list: Event?, privateTags: List<List<String>>?, relayUrl: String, blocked: Boolean): ListEdit {
    val target = normalizeRelayUrl(relayUrl)
    if (blocked) return ListEdit(BLOCKED_RELAY_TAG, add = setOf(target))
    val spellings = (list?.tags.orEmpty() + privateTags.orEmpty())
        .filter { it.size >= 2 && it[0] == BLOCKED_RELAY_TAG && normalizeRelayUrl(it[1]) == target }
        .mapTo(HashSet()) { it[1] }
    return ListEdit(BLOCKED_RELAY_TAG, remove = spellings + target)
}
