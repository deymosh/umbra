package com.umbra.app.ui.common

import com.umbra.app.util.logging.UmbraLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * How long a pull-to-refresh spinner waits for the first relay to answer. Over Tor one relay round
 * trip often takes a few seconds; notes from slower relays keep arriving after the spinner hides.
 */
internal const val PULL_REFRESH_TIMEOUT_MS = 6_000L

/**
 * One screen's pull-to-refresh state: a single refresh at a time, [isRefreshing] true until its
 * work returns. A refresh that fails only ends the spinner — the screen's live subscription keeps
 * running, so there is nothing for the user to act on.
 */
class PullRefreshController(private val scope: CoroutineScope) {
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun refresh(work: suspend () -> Unit) {
        if (!_isRefreshing.compareAndSet(expect = false, update = true)) return
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e(e) { "Pull-to-refresh failed" }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    private companion object {
        val logger = UmbraLog.tag("PullRefresh")
    }
}
