package com.umbra.app.domain.nip51

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.relay.OwnRelayList

/**
 * One of the relay lists made of `["relay", <url>]` tags that Umbra keeps private by default:
 * search (NIP-51, kind 10007), index (kind 10086) and private relays (NIP-37, kind 10013).
 * [relayUrls] holds only the public tags. Per NIP-51 the list may also carry NIP-44 self-encrypted
 * tags in [encryptedContent] (Umbra puts the whole list there); only the owner can decrypt it, so
 * for anyone else it is opaque.
 */
data class RelayTagList(
    val list: OwnRelayList,
    val ownerPubkey: String,
    val relayUrls: Set<String>,
    val updatedAt: Long,
    val encryptedContent: String? = null
)

/** The private-by-default relay lists [extractRelayTagList] reads. */
val RELAY_TAG_LISTS: List<OwnRelayList> = OwnRelayList.entries.filter { it.encrypted }

/** Returns null unless [event] is one of [RELAY_TAG_LISTS]. */
fun extractRelayTagList(event: Event): RelayTagList? {
    val list = RELAY_TAG_LISTS.firstOrNull { it.eventKind == event.kind } ?: return null
    return RelayTagList(
        list = list,
        ownerPubkey = event.pubkey.lowercase(),
        relayUrls = parseRelayTagUrls(event),
        updatedAt = event.createdAt,
        encryptedContent = event.content.takeIf { it.isNotBlank() }
    )
}
