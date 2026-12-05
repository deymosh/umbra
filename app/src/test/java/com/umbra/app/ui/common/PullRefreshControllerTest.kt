package com.umbra.app.ui.common

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PullRefreshControllerTest {

    @Test
    fun `given a refresh running when refresh is pulled again then the second pull is ignored`() = runTest {
        val controller = PullRefreshController(backgroundScope)
        val release = CompletableDeferred<Unit>()
        var runs = 0

        controller.refresh { runs++; release.await() }
        runCurrent()
        controller.refresh { runs++ }
        runCurrent()

        assertEquals(1, runs)
        assertTrue(controller.isRefreshing.value)
        release.complete(Unit)
        runCurrent()
        assertFalse(controller.isRefreshing.value)
    }

    @Test
    fun `given a refresh that fails when it ends then the spinner is cleared and a new pull runs`() = runTest {
        val controller = PullRefreshController(backgroundScope)
        var runs = 0

        controller.refresh { runs++; error("relay gone") }
        runCurrent()
        assertFalse(controller.isRefreshing.value)

        controller.refresh { runs++ }
        runCurrent()
        assertEquals(2, runs)
    }
}
