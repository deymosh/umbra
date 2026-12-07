@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.umbra.app.ui.profile

import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.usecase.BuildProfileHydrationFiltersUseCase
import com.umbra.app.domain.usecase.BuildProfileHydrationRequestsUseCase
import com.umbra.app.domain.usecase.DetermineMissingHydrationKindsUseCase
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import com.umbra.app.testutil.fakes.FakeContactListRepository
import com.umbra.app.testutil.fakes.FakeEventRepository
import com.umbra.app.testutil.fakes.FakeMuteListRepository
import com.umbra.app.testutil.fakes.FakeUserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileFollowersCoordinatorTest {

    private val target = "a".repeat(64)
    private val alice = "b".repeat(64)
    private val bob = "c".repeat(64)
    private val carol = "d".repeat(64)
    private val channel = NostrChannels.profileFollowers(target)

    private fun contactList(author: String, createdAt: Long) = Event(
        id = "$author-$createdAt",
        pubkey = author,
        createdAt = createdAt,
        kind = Event.KIND_CONTACT_LIST,
        tags = listOf(listOf("p", target)),
        content = "",
        sig = "e".repeat(128)
    )

    private fun subject(
        scope: CoroutineScope,
        events: MutableStateFlow<List<Event>>,
        state: MutableStateFlow<ProfileState>
    ): Pair<ProfileFollowersCoordinator, FakeEventRepository> {
        val eventRepository = FakeEventRepository(recentEventsFlow = events)
        val userRepository = FakeUserRepository()
        val coordinator = ProfileFollowersCoordinator(
            pubkey = target,
            eventRepository = eventRepository,
            userRepository = userRepository,
            trackReferencedAuthor = TrackReferencedAuthorUseCase(
                eventRepository,
                userRepository,
                BuildProfileHydrationRequestsUseCase(BuildProfileHydrationFiltersUseCase()),
                DetermineMissingHydrationKindsUseCase(userRepository, FakeContactListRepository(), FakeMuteListRepository())
            ),
            state = state,
            scope = scope
        )
        return coordinator to eventRepository
    }

    @Test
    fun `given the tab opens when followers arrive then muted people are left out and the page closes`() = runTest {
        val events = MutableStateFlow(listOf(contactList(alice, 200), contactList(bob, 300), contactList(carol, 100)))
        val state = MutableStateFlow(ProfileState(mutedPubkeys = listOf(carol)))
        val (coordinator, repository) = subject(this, events, state)

        coordinator.load()
        coordinator.load()
        advanceUntilIdle()

        val request = repository.subscriptions.single()
        assertEquals(channel, request.first)
        assertNull(request.second.single().until)
        assertEquals(listOf(bob, alice), state.value.followers)
        assertTrue(channel in repository.clearedChannels)
        assertFalse(state.value.followersLoading)
        assertFalse(state.value.followersExhausted)

        coroutineContext.cancelChildren()
    }

    @Test
    fun `given a further page brings nothing older when paging then the list is exhausted`() = runTest {
        val events = MutableStateFlow(listOf(contactList(alice, 200), contactList(bob, 300)))
        val state = MutableStateFlow(ProfileState())
        val (coordinator, repository) = subject(this, events, state)

        coordinator.load()
        advanceUntilIdle()
        coordinator.loadMore()
        advanceUntilIdle()

        assertEquals(200L, repository.subscriptions.last().second.single().until)
        assertTrue(state.value.followersExhausted)

        coordinator.loadMore()
        advanceUntilIdle()
        assertEquals(2, repository.subscriptions.size)

        coroutineContext.cancelChildren()
    }

    @Test
    fun `given no answer on the first page when the tab opens again then it asks again`() = runTest {
        val state = MutableStateFlow(ProfileState())
        val (coordinator, repository) = subject(this, MutableStateFlow(emptyList()), state)

        coordinator.load()
        advanceUntilIdle()

        assertEquals(emptyList<String>(), state.value.followers)
        assertFalse(state.value.followersLoading)
        assertFalse(state.value.followersExhausted)

        coordinator.load()
        advanceUntilIdle()
        assertEquals(2, repository.subscriptions.size)

        coroutineContext.cancelChildren()
    }

    @Test
    fun `given a superseded list still cached when paging then the anchor is the oldest current list`() = runTest {
        val events = MutableStateFlow(listOf(contactList(alice, 50), contactList(alice, 400), contactList(bob, 300)))
        val state = MutableStateFlow(ProfileState())
        val (coordinator, repository) = subject(this, events, state)

        coordinator.load()
        advanceUntilIdle()
        coordinator.loadMore()
        advanceUntilIdle()

        assertEquals(listOf(alice, bob), state.value.followers)
        assertEquals(300L, repository.subscriptions.last().second.single().until)

        coroutineContext.cancelChildren()
    }
}
