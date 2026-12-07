package com.umbra.app.domain.nip51

import com.umbra.app.domain.nip01.Event

data class PinList(
    val ownerPubkey: String,
    val pinnedEventIds: Set<String>,
    val updatedAt: Long
)

/** How many pinned notes a profile shows above its notes. */
const val PROFILE_PINNED_NOTES_SHOWN = 3

/** The event ids a NIP-51 pin list (kind 10001) names, in tag order, valid and distinct. */
fun pinnedEventIdsOf(event: Event): List<String> =
    if (event.kind != Event.KIND_PINNED_EVENTS) {
        emptyList()
    } else {
        event.getTagValues("e").map { it.lowercase() }.filter { it.length == 64 }.distinct()
    }

/**
 * The pins a profile shows, newest first. A pin list grows by appending, so the last tags are the
 * most recent pins.
 */
fun newestPins(pinnedIds: Collection<String>, max: Int = PROFILE_PINNED_NOTES_SHOWN): List<String> =
    pinnedIds.toList().asReversed().take(max)
