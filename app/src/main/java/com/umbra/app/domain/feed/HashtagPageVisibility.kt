package com.umbra.app.domain.feed

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.MuteList

/**
 * Whether [note] shows on an explicit visit to #[tag] (lowercase), or to a relay page when [tag]
 * is null, under the user's home feed [filter] and NIP-51 [muteList]. A hashtag visit overrides
 * only the filter excluding [tag]; every other exclusion and every mute still hides a note. An
 * #nsfw note is shown, not dropped: the note card veils it ([sensitiveContentWarning]) so the
 * user can still choose to see it.
 */
fun explicitPageShows(note: Event, tag: String?, filter: FeedFilter, muteList: MuteList?): Boolean {
    if (filter.mutedPubkeys.any { it.equals(note.pubkey, ignoreCase = true) }) return false
    if (muteList?.hides(note) == true) return false
    return note.passesContentExclusions(filter.excludedHashtags.notExcluding(setOfNotNull(tag)), filter.excludedTags, filter.excludedContentPrefixes)
}

/**
 * These excluded hashtags without the ones that would exclude any of [visitedTags] (lowercase).
 * Hashtag exclusions match by prefix ([Event.hasAnyHashtag]), so excluding "bit" also excludes
 * #bitcoin, and a visit to #bitcoin lifts it.
 */
fun Set<String>.notExcluding(visitedTags: Set<String>): Set<String> =
    if (visitedTags.isEmpty()) this else filterNotTo(HashSet()) { excluded -> visitedTags.any { it.startsWith(excluded.lowercase()) } }
