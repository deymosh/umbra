package com.umbra.app.data.repository

import com.umbra.app.domain.nip51.BlockedRelaysSnapshot
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.repository.BlockedRelaysRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Holds the blocked relays every connection path checks. It depends on nothing but the encrypted
 * preferences, so the relay client and the event repository can both consult it, and it loads the
 * stored snapshot when it's created: the block holds from the first dial after a restart, before
 * the list is read back from Room or relays. [BlockedRelaysSync] keeps the snapshot current.
 */
@Singleton
class BlockedRelaysRepositoryImpl @Inject constructor(
    private val userPreferences: UserPreferences
) : BlockedRelaysRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val snapshot = MutableStateFlow(userPreferences.getBlockedRelays())

    override val blockedRelays: StateFlow<Set<String>> =
        combine(snapshot, userPreferences.getPublicKeyFlow()) { stored, pubkey -> blockedFor(stored, pubkey) }
            .stateIn(scope, SharingStarted.Eagerly, blockedFor(snapshot.value, userPreferences.getPublicKey()))

    // Read straight from the sources rather than blockedRelays.value, which follows them a moment
    // later: a dial racing a fresh block must already see it.
    override fun isBlocked(relayUrl: String): Boolean =
        normalizeRelayUrl(relayUrl) in blockedFor(snapshot.value, userPreferences.getPublicKeyFlow().value)

    /** The snapshot last stored, whoever it belongs to. */
    fun current(): BlockedRelaysSnapshot? = snapshot.value

    /** Stores [next] and applies it at once. */
    fun update(next: BlockedRelaysSnapshot) {
        userPreferences.setBlockedRelays(next)
        snapshot.value = next
    }

    init {
        // A sign-in, sign-out or wipe re-reads the stored snapshot, so a wiped one doesn't live on
        // in memory for the next sign-in.
        scope.launch {
            userPreferences.getPublicKeyFlow().drop(1).collect { snapshot.value = userPreferences.getBlockedRelays() }
        }
    }

    private fun blockedFor(stored: BlockedRelaysSnapshot?, pubkey: String?): Set<String> =
        stored?.takeIf { pubkey != null && it.ownerPubkey == pubkey.lowercase() }?.relays.orEmpty()
}
