package com.umbra.app.domain.nip02

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.EventFilter

/** How many contact lists one followers page asks a relay for. */
const val FOLLOWERS_PAGE_SIZE = 100

/**
 * The REQ for people following [targetPubkey]: their NIP-02 contact lists (kind 3) that tag the
 * target with `p`. Kind 3 is replaceable, so a relay answers with each person's current list and
 * paging back by [until] walks them by when they last changed their follows.
 */
fun followersFilter(targetPubkey: String, until: Long? = null, limit: Int = FOLLOWERS_PAGE_SIZE): EventFilter =
    EventFilter(
        kinds = setOf(Event.KIND_CONTACT_LIST),
        tagFilters = mapOf("p" to setOf(targetPubkey.lowercase())),
        until = until,
        limit = limit
    )

/**
 * Who follows [targetPubkey], from contact lists that tag it: one entry per author, kept only when
 * that author's newest list among [contactLists] still tags the target, ordered by when the list
 * last changed (newest first). The target's own list never counts.
 */
fun followersOf(targetPubkey: String, contactLists: List<Event>): List<String> =
    followerListTimes(targetPubkey, contactLists).map { it.first }

/** [followersOf] with the created_at of each follower's current list, in the same order. */
fun followerListTimes(targetPubkey: String, contactLists: List<Event>): List<Pair<String, Long>> {
    val target = targetPubkey.lowercase()
    return contactLists.asSequence()
        .filter { it.kind == Event.KIND_CONTACT_LIST && it.pubkey.length == 64 }
        .groupBy { it.pubkey.lowercase() }
        .asSequence()
        .filter { (author, _) -> author != target }
        // NIP-01 replaceable order: the newest list wins, an exact tie goes to the lowest id.
        .mapNotNull { (author, lists) ->
            lists.maxWithOrNull(compareBy<Event> { it.createdAt }.thenByDescending { it.id })
                ?.takeIf { newest -> newest.tags.any { it.size >= 2 && it[0] == "p" && it[1].equals(target, ignoreCase = true) } }
                ?.let { author to it.createdAt }
        }
        .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
        .toList()
}
