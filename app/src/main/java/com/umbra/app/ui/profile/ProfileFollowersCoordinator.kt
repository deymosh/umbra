@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.umbra.app.ui.profile

import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip02.followersFilter
import com.umbra.app.domain.nip02.followerListTimes
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val FOLLOWERS_PAGE_TIMEOUT_MS = 15_000L
// The event cache publishes in short batches: give the last answers time to reach observe().
internal const val FOLLOWERS_PAGE_SETTLE_MS = 1_000L
// Contact lists tagging this profile read back from the event cache; far more than a few pages.
internal const val FOLLOWERS_CACHE_SCAN_LIMIT = 5_000

/**
 * The profile's Followers tab: who has this profile in their NIP-02 contact list. Nothing is asked
 * of the relays until the tab is first shown ([load]). Each page is a one-off kind-3 `#p` REQ,
 * closed as soon as the relays answer, and [loadMore] pages back by `until` from the oldest list
 * seen. The list itself is read back from the event cache, so a list that arrived any other way
 * counts too. People the signed-in user muted are left out.
 *
 * Built and owned by [ProfileViewModel] like [ProfileObserversCoordinator], sharing its [state].
 */
internal class ProfileFollowersCoordinator(
    private val pubkey: String,
    private val eventRepository: EventRepository,
    private val userRepository: UserRepository,
    private val trackReferencedAuthor: TrackReferencedAuthorUseCase,
    private val state: MutableStateFlow<ProfileState>,
    private val scope: CoroutineScope
) {
    private val channelId = NostrChannels.profileFollowers(pubkey)
    private var started = false
    private var observing = false
    private var pageJob: Job? = null
    /** created_at of the oldest contact list seen so far: the next page starts below it. */
    private var oldestListAt: Long? = null
    private val requestedProfiles = HashSet<String>()

    fun load() {
        if (started) return
        started = true
        if (!observing) {
            observing = true
            observe()
        }
        requestPage(until = null)
    }

    fun loadMore() {
        val current = state.value
        if (!started || current.followersLoading || current.followersExhausted) return
        val anchor = oldestListAt ?: return
        // Inclusive: lists sharing the anchor's second may not all have fit in the last page.
        requestPage(until = anchor)
    }

    private fun requestPage(until: Long?) {
        val before = oldestListAt
        state.update { it.copy(followersLoading = true) }
        pageJob = scope.launch {
            eventRepository.subscribeChannel(channelId, listOf(followersFilter(pubkey, until)))
            eventRepository.awaitChannelEoseOrTimeout(channelId, FOLLOWERS_PAGE_TIMEOUT_MS)
            eventRepository.clearChannel(channelId)
            delay(FOLLOWERS_PAGE_SETTLE_MS)
            if (oldestListAt == null) {
                // Nothing at all: no follower, or no relay answered yet (still connecting over
                // Tor). The empty state shows, and opening the tab again asks again.
                started = false
                state.update { it.copy(followersLoading = false) }
                return@launch
            }
            // A page that reached nothing older than the last one means the relays have no more.
            val exhausted = until != null && oldestListAt == before
            state.update { it.copy(followersLoading = false, followersExhausted = exhausted) }
        }
    }

    private fun observe() {
        scope.launch {
            combine(
                eventRepository.observeEventsWithTag("p", pubkey, setOf(Event.KIND_CONTACT_LIST), FOLLOWERS_CACHE_SCAN_LIMIT),
                state.map { it.mutedPubkeys }.distinctUntilChanged()
            ) { lists, muted ->
                // The anchor is the oldest *current* list: a superseded revision still in the
                // cache would page past every follower in between.
                val current = followerListTimes(pubkey, lists)
                current.minOfOrNull { it.second }?.let { oldest ->
                    oldestListAt = oldestListAt?.let { minOf(it, oldest) } ?: oldest
                }
                val mutedSet = muted.toHashSet()
                current.map { it.first }.filterNot { it in mutedSet }
            }
                .distinctUntilChanged()
                .collect { followers ->
                    state.update { it.copy(followers = followers) }
                    loadProfiles(followers)
                }
        }
        // Profiles that arrive later fill their rows in.
        scope.launch {
            userRepository.profileFlow.collect { updated ->
                val pk = updated.pubkey.lowercase()
                if (pk in requestedProfiles) {
                    state.update { it.copy(followerProfiles = it.followerProfiles + (pk to updated)) }
                }
            }
        }
    }

    /** Known profiles straight from storage; the rest are asked for once. */
    private suspend fun loadProfiles(followers: List<String>) {
        val known = state.value.followerProfiles
        val wanted = followers.filter { known[it] == null && it !in requestedProfiles }
        if (wanted.isEmpty()) return
        requestedProfiles += wanted
        val found = userRepository.getProfilesByPubkey(wanted)
        if (found.isNotEmpty()) state.update { it.copy(followerProfiles = it.followerProfiles + found) }
        wanted.filter { it !in found }.forEach { trackReferencedAuthor(it) }
    }

    /** Called from [ProfileViewModel.onCleared]. */
    fun cancel() {
        pageJob?.cancel()
        if (started) eventRepository.clearChannel(channelId)
    }
}
