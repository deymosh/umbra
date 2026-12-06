package com.umbra.app.domain.feed

import com.umbra.app.domain.nip01.Event

/**
 * Which half of Home's feed is showing: [NOTES] (posts that start something: top-level notes,
 * pictures, reposts) or [CONVERSATIONS] (NIP-10 kind-1 replies). Both read the same relay REQ and
 * the same feed source; the timeline only decides which events the feed query selects, so one
 * half's replies never use up the other half's render window.
 */
enum class FeedTimeline {
    NOTES,
    CONVERSATIONS;

    /** Structural split only; content filters (mutes, hashtags, NSFW) apply to both alike. */
    fun admits(event: Event): Boolean {
        val isReply = event.kind == Event.KIND_TEXT_NOTE && event.isReply()
        return when (this) {
            NOTES -> !isReply
            CONVERSATIONS -> isReply
        }
    }
}
