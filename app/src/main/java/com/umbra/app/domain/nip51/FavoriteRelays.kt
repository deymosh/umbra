package com.umbra.app.domain.nip51

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.relay.isBrowsableRelayUrl
import com.umbra.app.domain.relay.normalizeRelayUrl

/** NIP-51 favourite relays (kind 10012) name each relay in a `relay` tag. */
const val FAVORITE_RELAY_TAG = "relay"

/**
 * The relays on the user's favourite-relays [list] (public `relay` tags), normalized, in list
 * order, without duplicates or URLs Umbra wouldn't dial ([isBrowsableRelayUrl]). Relay sets the
 * list points to (`a` tags) aren't read.
 */
fun favoriteRelaysOf(list: Event?): List<String> {
    if (list == null || list.kind != Event.KIND_FAVORITE_RELAYS) return emptyList()
    return list.tags.asSequence()
        .filter { it.size >= 2 && it[0] == FAVORITE_RELAY_TAG }
        .map { normalizeRelayUrl(it[1]) }
        .filter(::isBrowsableRelayUrl)
        .distinct()
        .toList()
}

/**
 * The edit that adds [relayUrl] to the favourites [list] or takes it off. Removal names every
 * spelling of the relay on the list (a trailing slash, a different case), since [applyListEdit]
 * matches values exactly apart from case.
 */
fun favoriteRelayEdit(list: Event?, relayUrl: String, favorite: Boolean): ListEdit {
    val target = normalizeRelayUrl(relayUrl)
    if (favorite) return ListEdit(FAVORITE_RELAY_TAG, add = setOf(target))
    val spellings = list?.tags.orEmpty()
        .filter { it.size >= 2 && it[0] == FAVORITE_RELAY_TAG && normalizeRelayUrl(it[1]) == target }
        .mapTo(HashSet()) { it[1] }
    return ListEdit(FAVORITE_RELAY_TAG, remove = spellings + target)
}
