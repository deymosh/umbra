package com.umbra.app.domain.feed

/** One backward history page: the REQ window of [windowSeconds] ending at [until]. */
data class BackwardPage(val until: Long, val windowSeconds: Long)

/**
 * The [emptyPagesSoFar]-th backward page searched from [fromSecs] (the end of what is already
 * covered: the live REQ's window for an empty feed, the oldest shown note for a quiet hashtag).
 * Pages are contiguous and each page that comes back empty doubles the next window, so a sparse
 * feed reaches far back in a few REQs instead of a fixed step at a time. Null once [maxPages]
 * pages have come back empty — nothing exists in the span searched.
 */
fun nextBackwardPage(
    fromSecs: Long,
    emptyPagesSoFar: Int,
    baseWindowSecs: Long,
    maxPages: Int
): BackwardPage? {
    if (emptyPagesSoFar >= maxPages) return null
    val searchedBefore = baseWindowSecs * ((1L shl emptyPagesSoFar) - 1)
    return BackwardPage(
        until = fromSecs - searchedBefore,
        windowSeconds = baseWindowSecs shl emptyPagesSoFar
    )
}
