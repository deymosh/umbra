package com.umbra.app.domain.feed

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip36.ContentWarning
import com.umbra.app.domain.nip36.extractContentWarning

/** The hashtag that [FeedFilter.hideNsfw] veils. */
const val NSFW_HASHTAG = "nsfw"

/** The reveal card's reason for a note veiled only by its #nsfw hashtag. */
val NSFW_CONTENT_WARNING = ContentWarning(reason = "#$NSFW_HASHTAG")

/**
 * The warning [event] shows behind a reveal card on every surface, or null to show it plainly:
 * its own NIP-36 `content-warning` first, else [NSFW_CONTENT_WARNING] for an #nsfw note while
 * [veilNsfw] — the Home filter's user-owned Hide NSFW switch. The author's own notes are veiled
 * the same way, so a handed-over phone doesn't show them.
 */
fun sensitiveContentWarning(event: Event, veilNsfw: Boolean): ContentWarning? =
    extractContentWarning(event) ?: NSFW_CONTENT_WARNING.takeIf { veilNsfw && event.hasAnyHashtag(setOf(NSFW_HASHTAG)) }
