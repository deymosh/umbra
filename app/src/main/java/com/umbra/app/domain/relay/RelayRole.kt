package com.umbra.app.domain.relay

import com.umbra.app.domain.nip01.Event

/** One of the signed-in user's own relay lists a relay can be on. */
enum class RelayRole {
    OUTBOX,
    INBOX,
    DM,
    SEARCH,
    INDEX,
    PRIVATE;

    /** The published list this role is declared in. */
    val list: OwnRelayList get() = OwnRelayList.entries.first { this in it.roles }
}

/**
 * A published relay-list event and the roles it declares. [encrypted] lists carry every relay as
 * a NIP-44 self-encrypted `relay` tag in the content, so only the owner can read them.
 */
enum class OwnRelayList(val eventKind: Int, val roles: Set<RelayRole>, val encrypted: Boolean) {
    /** NIP-65: `r` tags, marked read/write. */
    RELAYS(Event.KIND_RELAY_LIST_METADATA, setOf(RelayRole.OUTBOX, RelayRole.INBOX), encrypted = false),
    /** NIP-17: where the user receives direct messages. */
    DM(Event.KIND_DM_RELAY_LIST, setOf(RelayRole.DM), encrypted = false),
    /** NIP-51: relays for NIP-50 search. */
    SEARCH(Event.KIND_SEARCH_RELAYS, setOf(RelayRole.SEARCH), encrypted = true),
    /** Relays to browse and index content from (same `relay` tag shape as search). */
    INDEX(Event.KIND_INDEX_RELAYS, setOf(RelayRole.INDEX), encrypted = true),
    /** NIP-37: relays that store the user's private events such as drafts. */
    PRIVATE(Event.KIND_PRIVATE_RELAYS, setOf(RelayRole.PRIVATE), encrypted = true)
}
