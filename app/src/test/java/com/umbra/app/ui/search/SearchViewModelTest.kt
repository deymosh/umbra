package com.umbra.app.ui.search

import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.media3.datasource.DataSource
import com.umbra.app.domain.broadcast.BroadcastEvent
import com.umbra.app.domain.logging.NoOpUmbraLogger
import com.umbra.app.domain.media.VideoCacheDataSourceProvider
import com.umbra.app.domain.model.NostrChannels
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.nip21.NostrUriEntity
import com.umbra.app.domain.nip55.AmberSignerGateway
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.BroadcastRepository
import com.umbra.app.domain.usecase.BuildEventShareUrlUseCase
import com.umbra.app.domain.usecase.BuildOwnListEditUseCase
import com.umbra.app.domain.usecase.BuildProfileHydrationFiltersUseCase
import com.umbra.app.domain.usecase.BuildProfileHydrationRequestsUseCase
import com.umbra.app.domain.usecase.DecryptOwnListItemsUseCase
import com.umbra.app.domain.usecase.DeleteNoteUseCase
import com.umbra.app.domain.usecase.DetermineMissingHydrationKindsUseCase
import com.umbra.app.domain.usecase.ObserveFollowedHashtagsUseCase
import com.umbra.app.domain.usecase.PublishSignedEventUseCase
import com.umbra.app.domain.usecase.RemoveDeletedNoteFromCacheUseCase
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import com.umbra.app.testutil.fakes.FakeContactListRepository
import com.umbra.app.testutil.fakes.FakeEventRepository
import com.umbra.app.testutil.fakes.FakeMuteListRepository
import com.umbra.app.testutil.fakes.FakeNip44Gateway
import com.umbra.app.testutil.fakes.FakePinListRepository
import com.umbra.app.testutil.fakes.FakeUserPreferences
import com.umbra.app.testutil.fakes.FakeUserRepository
import com.umbra.app.ui.common.InteractionActionsCoordinator
import com.umbra.app.util.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val eventRepository = FakeEventRepository()
    private val userRepository = FakeUserRepository()
    private val userPreferences = FakeUserPreferences(initialPubkey = "f".repeat(64))
    private val muteListRepository = FakeMuteListRepository()

    private fun createViewModel(): SearchViewModel {
        val hydrationRequests = BuildProfileHydrationRequestsUseCase(BuildProfileHydrationFiltersUseCase())
        val decryptOwnListItems = DecryptOwnListItemsUseCase(FakeNip44Gateway(), userPreferences)
        return SearchViewModel(
            savedStateHandle = SavedStateHandle(),
            eventRepository = eventRepository,
            userRepository = userRepository,
            userPreferences = userPreferences,
            muteListRepository = muteListRepository,
            observeFollowedHashtags = ObserveFollowedHashtagsUseCase(
                eventRepository,
                userPreferences,
                decryptOwnListItems
            ),
            trackReferencedAuthor = TrackReferencedAuthorUseCase(
                eventRepository,
                userRepository,
                hydrationRequests,
                DetermineMissingHydrationKindsUseCase(
                    userRepository,
                    FakeContactListRepository(),
                    muteListRepository
                )
            ),
            videoCacheDataSourceProvider = FakeVideoCacheDataSourceProvider(),
            coordinatorFactory = InteractionActionsCoordinator.Factory(
                userPreferences = userPreferences,
                muteListRepository = muteListRepository,
                contactListRepository = FakeContactListRepository(),
                pinListRepository = FakePinListRepository(),
                amberSignerGateway = FakeAmberSignerGateway(),
                publishSignedEventUseCase = PublishSignedEventUseCase(
                    eventRepository,
                    FakeBroadcastRepository(),
                    NoOpUmbraLogger
                ),
                deleteNoteUseCase = DeleteNoteUseCase(),
                removeDeletedNoteFromCacheUseCase = RemoveDeletedNoteFromCacheUseCase(eventRepository),
                buildEventShareUrlUseCase = BuildEventShareUrlUseCase(),
                buildOwnListEdit = BuildOwnListEditUseCase(
                    eventRepository,
                    userPreferences,
                    decryptOwnListItems,
                    FakeNip44Gateway()
                )
            )
        )
    }

    /** Starts collecting [SearchViewModel.state] so its `WhileSubscribed` sharing stays active. */
    private fun TestScope.observeState(viewModel: SearchViewModel) {
        backgroundScope.launch { viewModel.state.collect { } }
        runCurrent()
    }

    private fun TestScope.settleDebounce() {
        advanceTimeBy(400)
        runCurrent()
    }

    @Test
    fun `given query typed while not on screen when the debounce passes then no relay search opens`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = createViewModel()

            viewModel.setQuery("alice")
            settleDebounce()

            assertTrue(eventRepository.searchedProfileQueries.isEmpty())
            assertTrue(eventRepository.searchedNoteQueries.isEmpty())
        }

    @Test
    fun `given on screen with a query when settled then both searches run and leaving clears both channels`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = createViewModel()

            viewModel.setOnScreen(true)
            viewModel.setQuery("alice")
            settleDebounce()

            assertEquals(listOf("alice"), eventRepository.searchedProfileQueries)
            assertEquals(listOf("alice"), eventRepository.searchedNoteQueries)

            eventRepository.clearedChannels.clear()

            viewModel.setOnScreen(false)
            runCurrent()

            assertTrue(NostrChannels.SEARCH in eventRepository.clearedChannels)
            assertTrue(NostrChannels.PEOPLE_SEARCH in eventRepository.clearedChannels)
        }

    @Test
    fun `given on screen with a one character query when settled then no relay search opens`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = createViewModel()

            viewModel.setOnScreen(true)
            viewModel.setQuery("a")
            settleDebounce()

            assertTrue(eventRepository.searchedProfileQueries.isEmpty())
            assertTrue(eventRepository.searchedNoteQueries.isEmpty())
        }

    @Test
    fun `given an at-prefixed query when settled then people are searched without the at sign`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = createViewModel()

            viewModel.setOnScreen(true)
            viewModel.setQuery("@alice")
            settleDebounce()

            assertEquals(listOf("alice"), eventRepository.searchedProfileQueries)
        }

    @Test
    fun `given a pasted npub when settled then it becomes a direct profile target and no search opens`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = createViewModel()
            observeState(viewModel)
            val pubkey = "a".repeat(64)

            viewModel.setOnScreen(true)
            viewModel.setQuery(Bech32Encoder.encodeNpub(pubkey))
            settleDebounce()

            assertTrue(eventRepository.searchedProfileQueries.isEmpty())
            assertTrue(eventRepository.searchedNoteQueries.isEmpty())
            val target = viewModel.state.value.directTarget
            assertTrue(target is NostrUriEntity.Profile)
            assertEquals(pubkey, (target as NostrUriEntity.Profile).pubkey)
        }

    @Test
    fun `given committed queries when they duplicate case insensitively then recents keep one trimmed newest entry`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = createViewModel()
            observeState(viewModel)

            viewModel.setQuery("nostr")
            viewModel.commitQuery()
            viewModel.setQuery("Nostr ")
            viewModel.commitQuery()
            runCurrent()

            assertEquals(listOf("Nostr"), viewModel.state.value.recent)

            viewModel.removeRecent("Nostr")
            runCurrent()
            assertTrue(viewModel.state.value.recent.isEmpty())

            viewModel.setQuery("relays")
            viewModel.commitQuery()
            runCurrent()
            assertEquals(listOf("relays"), viewModel.state.value.recent)

            viewModel.clearRecent()
            runCurrent()
            assertTrue(viewModel.state.value.recent.isEmpty())
        }

    @Test
    fun `given people results when settled then an exact name match ranks ahead of a suffix match`() =
        runTest(mainDispatcherRule.dispatcher.scheduler) {
            val viewModel = createViewModel()
            observeState(viewModel)
            val suffixPubkey = "b".repeat(64)
            val exactPubkey = "c".repeat(64)
            userRepository.profileSearchResult = flowOf(
                listOf(
                    UserProfile(pubkey = suffixPubkey, name = "xalice"),
                    UserProfile(pubkey = exactPubkey, name = "alice")
                )
            )

            viewModel.setOnScreen(true)
            viewModel.setQuery("alice")
            settleDebounce()

            assertEquals(exactPubkey, viewModel.state.value.people.firstOrNull()?.pubkey)
            assertNull(viewModel.state.value.directTarget)
        }

    private class FakeBroadcastRepository : BroadcastRepository {
        override val activeBroadcasts: StateFlow<List<BroadcastEvent>> = MutableStateFlow(emptyList())
        override fun trackPublish(event: Event, targetRelays: Set<String>) = Unit
        override fun retryFailedRelays(broadcastId: String) = Unit
        override fun dismiss(broadcastId: String) = Unit
    }

    private class FakeAmberSignerGateway : AmberSignerGateway {
        override fun isAmberInstalled(): Boolean = true
        override fun createLoginIntent(): Intent = Intent("umbra.test.login")
        override fun createSignEventIntent(eventJson: String, currentUserHex: String?): Intent = Intent("umbra.test.sign")
        override fun createStoreIntent(): Intent = Intent("umbra.test.store")
        override fun extractPublicKeyFromResult(data: Intent?): String? = null
        override fun extractSignedEventFromResult(data: Intent?): String? = null
        override suspend fun trySignEventInBackground(eventJson: String, currentUserHex: String?): String? = null
        override suspend fun signEvent(eventJson: String, currentUserHex: String?): String? = null
        override suspend fun requestPublicKey(): String? = null
        override fun openStore(): Boolean = false
    }

    private class FakeVideoCacheDataSourceProvider : VideoCacheDataSourceProvider {
        override fun getCacheDataSourceFactory(): DataSource.Factory {
            throw UnsupportedOperationException("Not needed for this test")
        }
    }
}
