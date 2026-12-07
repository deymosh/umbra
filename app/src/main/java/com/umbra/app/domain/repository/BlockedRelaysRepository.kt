package com.umbra.app.domain.repository

import com.umbra.app.domain.relay.normalizeRelayUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The relays the signed-in user blocked (NIP-51 kind 10006, public and private items). Umbra never
 * contacts a blocked relay: no WebSocket, no NIP-11 or NIP-86 request, whether the relay comes from
 * the user's own lists, a relay page, a relay hint or someone else's relay list.
 */
interface BlockedRelaysRepository {
    /** Normalized URLs of the blocked relays; empty when nobody is signed in. */
    val blockedRelays: StateFlow<Set<String>>

    fun isBlocked(relayUrl: String): Boolean = normalizeRelayUrl(relayUrl) in blockedRelays.value

    companion object {
        /** Blocks nothing; for tests and callers built without a session. */
        val NONE: BlockedRelaysRepository = object : BlockedRelaysRepository {
            override val blockedRelays: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        }
    }
}
