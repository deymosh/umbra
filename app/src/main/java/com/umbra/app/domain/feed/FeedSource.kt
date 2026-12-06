package com.umbra.app.domain.feed

import androidx.compose.runtime.Immutable

/**
 * What Home shows, picked from its top-bar switcher. Hiding rules (mutes, NSFW, excluded tags and
 * hashtags) always come from the active filters; a source only decides whose notes, or which
 * hashtag's, fill the feed.
 */
@Immutable
sealed interface FeedSource {
    /** The active filters exactly as saved, scope included. */
    data object Filters : FeedSource

    /** Members of one of the user's own NIP-51 follow sets (kind 30000), by address. */
    data class FollowSet(val address: String) : FeedSource

    /** Notes from anyone carrying one hashtag, stored lowercase. */
    data class Hashtag(val tag: String) : FeedSource

    /** The stored form, or null for [Filters] (nothing to remember). */
    fun encode(): String? = when (this) {
        Filters -> null
        is FollowSet -> FOLLOW_SET_PREFIX + address
        is Hashtag -> HASHTAG_PREFIX + tag
    }

    companion object {
        private const val FOLLOW_SET_PREFIX = "set:"
        private const val HASHTAG_PREFIX = "tag:"

        /** Anything unreadable falls back to [Filters]. */
        fun decode(stored: String?): FeedSource = when {
            stored == null -> Filters
            stored.startsWith(FOLLOW_SET_PREFIX) ->
                stored.removePrefix(FOLLOW_SET_PREFIX).takeIf { it.isNotBlank() }?.let(::FollowSet) ?: Filters
            stored.startsWith(HASHTAG_PREFIX) ->
                stored.removePrefix(HASHTAG_PREFIX).trim().lowercase().takeIf { it.isNotBlank() }?.let(::Hashtag) ?: Filters
            else -> Filters
        }
    }
}

/**
 * The one filter Home's query and relay subscription follow: the active filters merged, with
 * their scope replaced by [source] when it names a follow set or a hashtag.
 */
fun homeFeedFilter(activeFilters: List<FeedFilter>, source: FeedSource): FeedFilter {
    val merged = mergeActiveFeedFilters(activeFilters)
    return when (source) {
        FeedSource.Filters -> merged
        is FeedSource.FollowSet -> merged.copy(scopeToFollows = false, followSets = setOf(source.address))
        is FeedSource.Hashtag -> merged.copy(
            scopeToFollows = false,
            followSets = emptySet(),
            requiredHashtags = setOf(source.tag.lowercase())
        )
    }
}
