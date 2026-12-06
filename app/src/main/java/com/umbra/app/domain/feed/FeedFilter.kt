package com.umbra.app.domain.feed

import androidx.compose.runtime.Immutable

@Immutable
data class FeedFilter(
    val id: String,
    val name: String,
    val hideNsfw: Boolean = true,
    val mutedPubkeys: Set<String> = emptySet(),
    val excludedTags: Set<String> = emptySet(),
    val excludedHashtags: Set<String> = emptySet(),
    // Note-content prefixes to exclude (e.g. "nlogpost:" — a long-form-post proxy note, not
    // useful as its own client note). Same "default, but fully user-editable" treatment as
    // excludedTags/excludedHashtags — see FilterDefaults.DEFAULT_EXCLUDED_CONTENT_PREFIXES.
    val excludedContentPrefixes: Set<String> = emptySet(),
    val isActive: Boolean = false,
    // When true, this filter restricts the feed to the logged-in user's NIP-02 follows
    // (both the Room-query and the relay REQ authors are scoped) instead of showing
    // notes from every connected relay.
    val scopeToFollows: Boolean = false,
    // NIP-51 follow sets (kind 30000) of the user's, by address: their members are feed authors
    // too, alone or alongside the follow list.
    val followSets: Set<String> = emptySet(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    // Notes must carry one of these hashtags. Only a hashtag feed source sets it (homeFeedFilter);
    // it is never saved with a filter.
    val requiredHashtags: Set<String> = emptySet()
) {
    /** The feed is limited to chosen people (follows and/or follow sets) rather than every relay's notes. */
    val isScoped: Boolean get() = scopeToFollows || followSets.isNotEmpty()
}

/**
 * The filters a new session starts with. Each is an ordinary filter the user can edit, switch off
 * or delete; nothing about them is enforced.
 */
object DefaultFeedFilters {
    /** Every connected relay's notes, with the standard noise-reduction excludes. */
    val DEFAULT = FeedFilter(
        id = "feed_default",
        name = "Global",
        hideNsfw = true,
        mutedPubkeys = emptySet(),
        excludedTags = FilterDefaults.DEFAULT_EXCLUDED_TAG_NAME_PREFIXES,
        excludedHashtags = FilterDefaults.DEFAULT_EXCLUDED_HASHTAGS,
        excludedContentPrefixes = FilterDefaults.DEFAULT_EXCLUDED_CONTENT_PREFIXES,
        isActive = false,
        scopeToFollows = false
    )

    /** The people the user follows (NIP-02) plus posts carrying a hashtag they follow (NIP-51). */
    val FOLLOWING = DEFAULT.copy(id = "feed_following", name = "Following", scopeToFollows = true)

    /**
     * Version of the default set. Each default records the version that introduced it, so an
     * install that already has filters gets a newer default inserted once (and never again after
     * the user deletes it), see FeedRepository.ensureDefaultFiltersSeeded.
     */
    const val VERSION = 2

    /** Each default with the [VERSION] that introduced it, in the order they're listed. */
    val SEEDS: List<Pair<FeedFilter, Int>> = listOf(FOLLOWING to 2, DEFAULT to 1)

    /** Which default is active on a fresh seed: read-only sessions have no follows to show. */
    fun initiallyActive(anonymous: Boolean): FeedFilter = if (anonymous) DEFAULT else FOLLOWING

    fun create(name: String): FeedFilter = FeedFilter(
        id = "filter_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(9999)}",
        name = name,
        hideNsfw = true,
        mutedPubkeys = emptySet(),
        excludedTags = emptySet(),
        excludedHashtags = emptySet(),
        excludedContentPrefixes = emptySet(),
        isActive = false
    )
}

// Zero active filters means nothing to filter *against*, not "hide everything" — DEFAULT is the
// fallback both the relay-side REQ scoping and any UI-side visibility check should use in that
// case, so zero active filters shows the general default feed rather than nothing. Shared by every
// caller that needs one FeedFilter out of the user's current active set (FeedViewModel's own feed
// query/relay scoping, and NostrSessionManager's app-level baseline subscription) so they can't
// drift into computing two different "current feed filter" answers from the same active-filter list.
fun mergeActiveFeedFilters(filters: List<FeedFilter>): FeedFilter {
    if (filters.isEmpty()) return DefaultFeedFilters.DEFAULT

    val combinedMuted = filters.flatMap { it.mutedPubkeys }.toSet()
    val combinedExcludedTags = filters.flatMap { it.excludedTags }.toSet()
    val combinedExcludedHashtags = filters.flatMap { it.excludedHashtags }.toSet()
    val combinedExcludedContentPrefixes = filters.flatMap { it.excludedContentPrefixes }.toSet()

    return FeedFilter(
        id = "merged_active",
        name = if (filters.size == 1) filters.first().name else "Active Filters",
        // Hiding unions like every other hiding field below: one active filter that hides NSFW
        // keeps it hidden, rather than any filter that allows it opening it up for all of them.
        hideNsfw = filters.any { it.hideNsfw },
        mutedPubkeys = combinedMuted,
        excludedTags = combinedExcludedTags,
        excludedHashtags = combinedExcludedHashtags,
        excludedContentPrefixes = combinedExcludedContentPrefixes,
        isActive = true,
        // OR, not AND: any active filter can opt into follows-scoping independently of the
        // others, so requiring every active filter to agree would make a single
        // scopeToFollows filter unreachable whenever it's active alongside an unscoped one.
        scopeToFollows = filters.any { it.scopeToFollows },
        followSets = filters.flatMapTo(HashSet()) { it.followSets },
        // Fixed, not "now": two merges of the same filters must compare equal, or every
        // distinctUntilChanged downstream lets a repeat through and the feed restarts its window.
        createdAtMillis = 0L,
        updatedAtMillis = 0L
    )
}
