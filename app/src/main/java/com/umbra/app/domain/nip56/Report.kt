package com.umbra.app.domain.nip56

/**
 * NIP-56 report types, carried as the third entry of the reported `p` or `e` tag. Every client
 * and moderation tool reads the same seven values, so Umbra offers exactly these.
 */
enum class ReportType(val tagValue: String) {
    SPAM("spam"),
    IMPERSONATION("impersonation"),
    NUDITY("nudity"),
    PROFANITY("profanity"),
    ILLEGAL("illegal"),
    MALWARE("malware"),
    OTHER("other")
}

/** What a kind-1984 report points at: a person, or one of their notes. */
sealed interface ReportTarget {
    val pubkey: String

    data class Profile(override val pubkey: String) : ReportTarget

    data class Note(val eventId: String, override val pubkey: String) : ReportTarget

    /** The types that make sense for this target; NIP-56 limits impersonation to profiles. */
    val types: List<ReportType>
        get() = when (this) {
            is Profile -> ReportType.entries
            is Note -> ReportType.entries - ReportType.IMPERSONATION
        }
}

/**
 * The tags of a report on [target]: the type goes on the reported item's tag, so a note report
 * types its `e` tag and names the author in a bare `p` tag, while a profile report types the `p`.
 */
fun reportTags(target: ReportTarget, type: ReportType): List<List<String>> {
    require(type in target.types) { "${type.tagValue} doesn't apply to this report target" }
    val pubkey = target.pubkey.lowercase()
    return when (target) {
        is ReportTarget.Profile -> listOf(listOf("p", pubkey, type.tagValue))
        is ReportTarget.Note -> listOf(
            listOf("e", target.eventId.lowercase(), type.tagValue),
            listOf("p", pubkey)
        )
    }
}
