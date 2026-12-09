package com.umbra.app.data.preferences

import android.content.Context
import com.umbra.app.data.security.SecurePreferences
import com.umbra.app.domain.crypto.normalizePubkey
import com.umbra.app.domain.feed.FeedSource
import com.umbra.app.domain.nip51.BlockedRelaysSnapshot
import com.umbra.app.domain.nip57.DEFAULT_ZAP_AMOUNTS_SATS
import com.umbra.app.domain.nip57.normalizeZapPresets
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.RelayAuthMode
import com.umbra.app.domain.util.JsonUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

@Singleton
class UserPreferencesImpl @Inject constructor(
    @ApplicationContext context: Context
) : UserPreferences {

    private val encryptedPreferences = SecurePreferences(context, "user_prefs")
    private val pubkeyFlow = MutableStateFlow(readStoredPublicKey())
    private val relayAuthModeFlow = MutableStateFlow(
        RelayAuthMode.fromStored(encryptedPreferences.getString(KEY_RELAY_AUTH_MODE))
    )
    private val panicWipeEnabled = MutableStateFlow(encryptedPreferences.getString(KEY_PANIC_WIPE) == "1")
    private val privateBookmarks = MutableStateFlow(encryptedPreferences.getString(KEY_PRIVATE_BOOKMARKS) != "0")
    private val privateMutes = MutableStateFlow(encryptedPreferences.getString(KEY_PRIVATE_MUTES) != "0")
    private val notificationsSeenAt = MutableStateFlow(
        encryptedPreferences.getString(KEY_NOTIFICATIONS_SEEN_AT)?.toLongOrNull() ?: 0L
    )
    private val recentSearches = MutableStateFlow(
        encryptedPreferences.getString(KEY_RECENT_SEARCHES)
            ?.let { json -> runCatching { JsonUtils.CompactJson.decodeFromString<List<String>>(json) }.getOrNull() }
            .orEmpty()
    )
    private val feedSource = MutableStateFlow(FeedSource.decode(encryptedPreferences.getString(KEY_FEED_SOURCE)))
    private val zapPresets = MutableStateFlow(
        normalizeZapPresets(
            encryptedPreferences.getString(KEY_ZAP_PRESETS)
                ?.let { json -> runCatching { JsonUtils.CompactJson.decodeFromString<List<Long>>(json) }.getOrNull() }
                .orEmpty()
        )
    )

    override fun savePublicKey(pubkey: String) {
        val normalized = normalizePubkey(pubkey)
        encryptedPreferences.putString("pubkey", normalized)
        pubkeyFlow.value = normalized
    }

    // Read per relay event on the ingest path: served from memory, which every write keeps in step.
    override fun getPublicKey(): String? = pubkeyFlow.value

    private fun readStoredPublicKey(): String? {
        val stored = encryptedPreferences.getString("pubkey") ?: return null
        val normalized = normalizePubkey(stored)
        if (normalized != stored) {
            encryptedPreferences.putString("pubkey", normalized)
        }
        return normalized
    }

    override fun isLoggedIn(): Boolean = getPublicKey() != null

    override fun isAnonymousSession(): Boolean = getPublicKey() == UserPreferences.ANONYMOUS_PUBKEY

    override fun canSignWithAmber(): Boolean {
        val pubkey = getPublicKey()
        return !pubkey.isNullOrBlank() && pubkey != UserPreferences.ANONYMOUS_PUBKEY
    }

    override fun logout() {
        encryptedPreferences.remove("pubkey")
        pubkeyFlow.value = null
    }

    override fun clearAll() {
        encryptedPreferences.clear()
        pubkeyFlow.value = null
        notificationsSeenAt.value = 0L
        panicWipeEnabled.value = false
        privateBookmarks.value = true
        privateMutes.value = true
        relayAuthModeFlow.value = RelayAuthMode.THROWAWAY_KEY
        recentSearches.value = emptyList()
        feedSource.value = FeedSource.Filters
        zapPresets.value = DEFAULT_ZAP_AMOUNTS_SATS
    }

    override fun getPublicKeyFlow(): StateFlow<String?> = pubkeyFlow.asStateFlow()

    override fun getNotificationsSeenAtFlow(): StateFlow<Long> = notificationsSeenAt.asStateFlow()

    override fun markNotificationsSeen(epochSeconds: Long) {
        // updateAndGet{}, NOT update{}: update() returns Unit, so reading its "returned" value
        // persisted the literal string "kotlin.Unit" in place of the watermark — which then
        // parsed back as 0 on the next cold start, making every notification look unseen again.
        // It is also not a read-check-write on the value: two concurrent callers could otherwise
        // both read the same older value, both pass the check, and have the earlier timestamp land
        // last, un-seeing what the other caller's newer watermark covered. Whether THIS call's
        // timestamp won is read from the value updateAndGet returned — a flag latched inside the
        // lambda would be set by an attempt that then loses the compare-and-set, since the
        // operator re-runs the lambda.
        val updated = notificationsSeenAt.updateAndGet { current ->
            if (epochSeconds <= current) current else epochSeconds
        }
        if (updated != epochSeconds) return
        // Persist the value that actually won, not this call's argument.
        encryptedPreferences.putString(KEY_NOTIFICATIONS_SEEN_AT, updated.toString())
    }

    override fun getPanicWipeEnabledFlow(): StateFlow<Boolean> = panicWipeEnabled.asStateFlow()

    override fun setPanicWipeEnabled(enabled: Boolean) {
        encryptedPreferences.putString(KEY_PANIC_WIPE, if (enabled) "1" else "0")
        panicWipeEnabled.value = enabled
    }

    override fun getPrivateBookmarksFlow(): StateFlow<Boolean> = privateBookmarks.asStateFlow()

    override fun setPrivateBookmarks(private: Boolean) {
        encryptedPreferences.putString(KEY_PRIVATE_BOOKMARKS, if (private) "1" else "0")
        privateBookmarks.value = private
    }

    override fun getPrivateMutesFlow(): StateFlow<Boolean> = privateMutes.asStateFlow()

    override fun setPrivateMutes(private: Boolean) {
        encryptedPreferences.putString(KEY_PRIVATE_MUTES, if (private) "1" else "0")
        privateMutes.value = private
    }

    override fun getRelayAuthModeFlow(): StateFlow<RelayAuthMode> = relayAuthModeFlow.asStateFlow()

    override fun setRelayAuthMode(mode: RelayAuthMode) {
        encryptedPreferences.putString(KEY_RELAY_AUTH_MODE, mode.name)
        relayAuthModeFlow.value = mode
    }

    override fun getRecentSearchesFlow(): StateFlow<List<String>> = recentSearches.asStateFlow()

    override fun setRecentSearches(queries: List<String>) {
        if (queries.isEmpty()) {
            encryptedPreferences.remove(KEY_RECENT_SEARCHES)
        } else {
            encryptedPreferences.putString(KEY_RECENT_SEARCHES, JsonUtils.CompactJson.encodeToString(queries))
        }
        recentSearches.value = queries
    }

    override fun getFeedSourceFlow(): StateFlow<FeedSource> = feedSource.asStateFlow()

    override fun setFeedSource(source: FeedSource) {
        val encoded = source.encode()
        if (encoded == null) {
            encryptedPreferences.remove(KEY_FEED_SOURCE)
        } else {
            encryptedPreferences.putString(KEY_FEED_SOURCE, encoded)
        }
        feedSource.value = source
    }

    override fun getFeedDefaultsVersion(): Int? = encryptedPreferences.getString(KEY_FEED_DEFAULTS_VERSION)?.toIntOrNull()

    override fun setFeedDefaultsVersion(version: Int) {
        encryptedPreferences.putString(KEY_FEED_DEFAULTS_VERSION, version.toString())
    }

    override fun getZapPresetsFlow(): StateFlow<List<Long>> = zapPresets.asStateFlow()

    override fun setZapPresets(amounts: List<Long>) {
        val normalized = normalizeZapPresets(amounts)
        if (normalized == DEFAULT_ZAP_AMOUNTS_SATS) {
            encryptedPreferences.remove(KEY_ZAP_PRESETS)
        } else {
            encryptedPreferences.putString(KEY_ZAP_PRESETS, JsonUtils.CompactJson.encodeToString(normalized))
        }
        zapPresets.value = normalized
    }

    override fun getBlockedRelays(): BlockedRelaysSnapshot? =
        encryptedPreferences.getString(KEY_BLOCKED_RELAYS)
            ?.let { json -> runCatching { JsonUtils.CompactJson.decodeFromString<BlockedRelaysSnapshot>(json) }.getOrNull() }

    override fun setBlockedRelays(snapshot: BlockedRelaysSnapshot) {
        encryptedPreferences.putString(KEY_BLOCKED_RELAYS, JsonUtils.CompactJson.encodeToString(snapshot))
    }

    private companion object {
        const val KEY_BLOCKED_RELAYS = "blocked_relays"
        const val KEY_ZAP_PRESETS = "zap_presets"
        const val KEY_FEED_SOURCE = "feed_source"
        const val KEY_FEED_DEFAULTS_VERSION = "feed_defaults_version"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val KEY_RELAY_AUTH_MODE = "relay_auth_mode"
        const val KEY_PANIC_WIPE = "panic_wipe_enabled"
        const val KEY_NOTIFICATIONS_SEEN_AT = "notifications_seen_at"
        const val KEY_PRIVATE_BOOKMARKS = "private_bookmarks"
        const val KEY_PRIVATE_MUTES = "private_mutes"
    }
}
