package com.umbra.app.domain.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackwardPagingTest {

    @Test
    fun `given empty pages when paging back then each page continues where the last ended with twice the window`() {
        val from = 1_000_000L
        fun page(n: Int) = nextBackwardPage(fromSecs = from, emptyPagesSoFar = n, baseWindowSecs = 10L, maxPages = 3)

        // The first page starts where what is already covered ends.
        assertEquals(BackwardPage(until = from, windowSeconds = 10L), page(0))
        // Contiguous: each page's `until` is the previous page's `until - window`.
        assertEquals(BackwardPage(until = from - 10L, windowSeconds = 20L), page(1))
        assertEquals(BackwardPage(until = from - 30L, windowSeconds = 40L), page(2))
        assertNull(page(3))
    }
}
