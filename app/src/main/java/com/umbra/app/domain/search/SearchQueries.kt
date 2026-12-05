package com.umbra.app.domain.search

import com.umbra.app.domain.nip21.NostrUriEntity
import com.umbra.app.domain.nip21.resolveNostrUri
import com.umbra.app.domain.profile.UserProfile

/** Shorter queries aren't sent to relays: one character matches nearly everything. */
const val MIN_SEARCH_QUERY_LENGTH = 2

/**
 * A pasted NIP-19 identifier the Search tab opens directly: npub/nprofile as a profile,
 * note/nevent as a note. Other input (including naddr) is searched as text.
 */
fun directSearchTarget(query: String): NostrUriEntity? =
    when (val entity = resolveNostrUri(query)) {
        is NostrUriEntity.Profile, is NostrUriEntity.Note -> entity
        else -> null
    }

/** The hashtag [query] names on its own ("#Nostr" or "nostr" → "nostr"), or null when it can't be one. */
fun hashtagForQuery(query: String): String? {
    val tag = query.trim().removePrefix("#").lowercase()
    if (tag.isEmpty() || tag.length > MAX_HASHTAG_LENGTH) return null
    return tag.takeIf { candidate -> candidate.all { it.isLetterOrDigit() || it == '_' || it == '-' } }
}

data class HashtagSuggestion(val tag: String, val followed: Boolean)

/**
 * Hashtags for the Search tab's Hashtags section: the query itself as a tag first, then the
 * user's followed hashtags that contain it, then tags on matching notes, most used first.
 */
fun hashtagSuggestions(
    query: String,
    followed: Set<String>,
    noteTags: List<String>,
    limit: Int = 20
): List<HashtagSuggestion> {
    val needle = query.trim().removePrefix("#").lowercase()
    if (needle.isEmpty()) return emptyList()
    val tags = LinkedHashSet<String>()
    hashtagForQuery(query)?.let(tags::add)
    followed.map { it.lowercase() }.filter { needle in it }.sorted().forEach(tags::add)
    noteTags.map { it.lowercase() }
        .filter { needle in it }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .forEach { tags.add(it.key) }
    val followedLower = followed.mapTo(HashSet()) { it.lowercase() }
    return tags.take(limit).map { HashtagSuggestion(it, followed = it in followedLower) }
}

/**
 * Orders people matches for [query]: exact name first, then names starting with it, then a
 * NIP-05 starting with it, then everything else. Ties keep their incoming order.
 */
fun rankProfileMatches(query: String, profiles: List<UserProfile>): List<UserProfile> {
    val needle = query.trim().removePrefix("@").lowercase()
    if (needle.isEmpty()) return profiles
    fun rank(profile: UserProfile): Int {
        val names = listOfNotNull(profile.name, profile.displayName).map { it.trim().lowercase() }
        return when {
            names.any { it == needle } -> 0
            names.any { it.startsWith(needle) } -> 1
            profile.nip05?.lowercase()?.startsWith(needle) == true -> 2
            else -> 3
        }
    }
    return profiles.sortedBy(::rank)
}

/** The Search tab's recent queries: newest first, no case-insensitive duplicates, at most [MAX]. */
object RecentSearches {
    const val MAX = 10

    fun add(recent: List<String>, query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return recent
        return (listOf(trimmed) + recent.filterNot { it.equals(trimmed, ignoreCase = true) }).take(MAX)
    }

    fun remove(recent: List<String>, query: String): List<String> = recent.filterNot { it == query }
}

private const val MAX_HASHTAG_LENGTH = 64
