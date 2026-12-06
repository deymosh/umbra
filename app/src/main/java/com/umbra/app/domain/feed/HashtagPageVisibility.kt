package com.umbra.app.domain.feed

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip51.MuteList

/** How a note shows on a page the user opened on purpose: a hashtag page or a relay page. */
enum class HashtagNoteVisibility { SHOWN, VEILED, HIDDEN }

/** The hashtag that [FeedFilter.hideNsfw] veils. */
const val NSFW_HASHTAG = "nsfw"

/**
 * How [note] shows on an explicit visit to #[tag] (lowercase), or to a relay page when [tag] is
 * null, under the user's home feed [filter] and NIP-51 [muteList]. A hashtag visit overrides only
 * the filter excluding [tag]; every other exclusion and every mute still hides a note. Under
 * [FeedFilter.hideNsfw] an #nsfw note is veiled behind a reveal card rather than dropped, so the
 * user can still choose to see it.
 */
fun hashtagNoteVisibility(note: Event, tag: String?, filter: FeedFilter, muteList: MuteList?): HashtagNoteVisibility {
    if (filter.mutedPubkeys.any { it.equals(note.pubkey, ignoreCase = true) }) return HashtagNoteVisibility.HIDDEN
    if (muteList?.hides(note) == true) return HashtagNoteVisibility.HIDDEN
    if (!note.passesContentExclusions(filter.excludedHashtags.notExcluding(setOfNotNull(tag)), filter.excludedTags, filter.excludedContentPrefixes)) {
        return HashtagNoteVisibility.HIDDEN
    }
    if (filter.hideNsfw && note.hasAnyHashtag(setOf(NSFW_HASHTAG))) return HashtagNoteVisibility.VEILED
    return HashtagNoteVisibility.SHOWN
}

/**
 * These excluded hashtags without the ones that would exclude any of [visitedTags] (lowercase).
 * Hashtag exclusions match by prefix ([Event.hasAnyHashtag]), so excluding "bit" also excludes
 * #bitcoin, and a visit to #bitcoin lifts it.
 */
fun Set<String>.notExcluding(visitedTags: Set<String>): Set<String> =
    if (visitedTags.isEmpty()) this else filterNotTo(HashSet()) { excluded -> visitedTags.any { it.startsWith(excluded.lowercase()) } }
