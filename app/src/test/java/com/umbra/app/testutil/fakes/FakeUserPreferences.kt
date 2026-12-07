package com.umbra.app.testutil.fakes

import com.umbra.app.domain.feed.FeedSource
import com.umbra.app.domain.nip51.BlockedRelaysSnapshot
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.RelayAuthMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Shared across every test that needs a [UserPreferences] fake — previously hand-rolled with
 * slightly different constructor shapes (and one stale no-op `logout()`) in each of
 * BackfillDeleteLogoutUseCaseTest, ProfileNip05VerificationStateTest, MuteListRepositoryImplTest,
 * and PinListRepositoryImplTest, so a real interface change (e.g. adding a method) meant fixing
 * the same boilerplate in four places. [throwOnClearAll] and [clearAllCalls] only matter to tests
 * that exercise logout; everything else defaults to sensible no-ops.
 */
internal class FakeUserPreferences(
    initialPubkey: String? = null,
    private val throwOnClearAll: Boolean = false,
    initialRelayAuthMode: RelayAuthMode = RelayAuthMode.THROWAWAY_KEY
) : UserPreferences {
    private val flow = MutableStateFlow(initialPubkey)
    var clearAllCalls: Int = 0
    private val relayAuthMode = MutableStateFlow(initialRelayAuthMode)
    private val privateMutes = MutableStateFlow(true)
    private val recentSearches = MutableStateFlow<List<String>>(emptyList())
    private val feedSource = MutableStateFlow<FeedSource>(FeedSource.Filters)
    var seededFeedDefaults: Int? = null

    override fun getPrivateMutesFlow(): StateFlow<Boolean> = privateMutes

    override fun setPrivateMutes(private: Boolean) {
        privateMutes.value = private
    }

    override fun savePublicKey(pubkey: String) {
        flow.value = pubkey
    }

    override fun getPublicKey(): String? = flow.value
    override fun isLoggedIn(): Boolean = flow.value != null
    override fun isAnonymousSession(): Boolean = flow.value == UserPreferences.ANONYMOUS_PUBKEY
    override fun canSignWithAmber(): Boolean = flow.value != null && flow.value != UserPreferences.ANONYMOUS_PUBKEY

    override fun logout() {
        flow.value = null
    }

    override fun clearAll() {
        clearAllCalls += 1
        if (throwOnClearAll) throw IllegalStateException("prefs")
        flow.value = null
        feedSource.value = FeedSource.Filters
        seededFeedDefaults = null
    }

    override fun getPublicKeyFlow(): StateFlow<String?> = flow


    override fun getRelayAuthModeFlow(): StateFlow<RelayAuthMode> = relayAuthMode

    override fun setRelayAuthMode(mode: RelayAuthMode) {
        relayAuthMode.value = mode
    }

    override fun getRecentSearchesFlow(): StateFlow<List<String>> = recentSearches

    override fun setRecentSearches(queries: List<String>) {
        recentSearches.value = queries
    }

    override fun getFeedSourceFlow(): StateFlow<FeedSource> = feedSource

    override fun setFeedSource(source: FeedSource) {
        feedSource.value = source
    }

    override fun getFeedDefaultsVersion(): Int? = seededFeedDefaults

    override fun setFeedDefaultsVersion(version: Int) {
        seededFeedDefaults = version
    }

    var storedBlockedRelays: BlockedRelaysSnapshot? = null

    override fun getBlockedRelays(): BlockedRelaysSnapshot? = storedBlockedRelays

    override fun setBlockedRelays(snapshot: BlockedRelaysSnapshot) {
        storedBlockedRelays = snapshot
    }
}
