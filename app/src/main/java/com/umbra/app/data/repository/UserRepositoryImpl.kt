package com.umbra.app.data.repository

import com.umbra.app.data.db.dao.UserProfileDao
import com.umbra.app.data.db.mapper.toDomain
import com.umbra.app.data.db.mapper.toEntity
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.nip17.DmRelayList
import com.umbra.app.domain.nip51.RelayTagList
import com.umbra.app.domain.nip65.RelayListMetadata
import com.umbra.app.domain.nipb7.UserServerList
import com.umbra.app.domain.relay.OwnRelayList
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.newRelay
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.nip05.Nip05VerificationState
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.domain.relay.selectNewDiscoverableRelayUrls
import com.umbra.app.domain.repository.RelayRepository
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.repository.Nip05Repository
import com.umbra.app.domain.util.thresholdMillisBefore
import com.umbra.app.util.AvatarPrefetcher
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

internal fun missingProfilePubkeys(
    requestedPubkeys: List<String>,
    cachedPubkeys: Set<String>
): List<String> = requestedPubkeys.asSequence()
    .map { it.lowercase() }
    .distinct()
    .filterNot { it in cachedPubkeys }
    .toList()

/**
 * In-memory implementation for profile and relay-list caches.
 * Auto-verifies NIP-05 identifiers when profiles are saved/obtained to ensure SSOT.
 */
@Singleton
class UserRepositoryImpl @Inject constructor(
    @Named("encrypted") private val userProfileDao: UserProfileDao,
    private val userPreferences: UserPreferences,
    private val relayRepository: RelayRepository,
    private val nip05Repository: Nip05Repository,
    private val imagePrefetcher: AvatarPrefetcher
) : UserRepository {
    companion object {
        private const val TAG = "UmbraUserRepo"
        private const val PROFILE_FRESH_TTL_MS = 24 * 60 * 60 * 1000L
        private const val STALE_PROFILE_TTL_MS = 7 * 24 * 60 * 60 * 1000L

        // Total isDiscovered=true relays allowed to accumulate across the whole session. Not a
        // real-world usage limit — a follow list large enough to actually reach this would be
        // extraordinary — purely a sanity ceiling against a single malformed/malicious kind:10002
        // (thousands of fake relay tags) freezing the pool. Sized in the same ballpark as a
        // production OkHttp dispatcher's own request ceiling for the same reason, not derived
        // from any expected relay count.
        const val MAX_TOTAL_DISCOVERED_RELAYS = 1000
    }

    private val logger = UmbraLog.tag(TAG)

    private val relayLists = ConcurrentHashMap<String, RelayListMetadata>()
    private val dmRelayLists = ConcurrentHashMap<String, DmRelayList>()
    private val serverLists = ConcurrentHashMap<String, UserServerList>()
    // StateFlow rather than a plain map (unlike relayLists/dmRelayLists above) — the decryption
    // coordinator reacts to a fresh RelayTagList.encryptedContent as soon as it arrives. Keyed by
    // list kind and owner.
    private val _relayTagLists = MutableStateFlow<Map<Pair<OwnRelayList, String>, RelayTagList>>(emptyMap())
    // See wasRelayListContentApplied's doc comment — session-lifetime only (not persisted): the
    // decrypted lists themselves are stored as relay roles; this set only avoids asking the
    // signer again for a ciphertext already resolved this session.
    private val appliedRelayListContent: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val profiles = ConcurrentHashMap<String, UserProfile>()
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Orders the own-list applies (and the discovered-relay budget check) so a list that lost the
    // newer-wins race in its save method can't land after the winner. Row-level atomicity is the
    // relay repository's job: its single lock keeps concurrent writers from overwriting each
    // other's change to the same relay.
    private val relayConfigMutex = Mutex()

    private val _profileFlow = MutableSharedFlow<UserProfile>(replay = 0)
    override val profileFlow: SharedFlow<UserProfile> = _profileFlow.asSharedFlow()

    init {
        scheduleStaleProfileCleanup()
    }

    override suspend fun getProfile(pubkey: String): UserProfile? =
        withContext(Dispatchers.IO) {
            val normalizedPubkey = pubkey.lowercase()
            val profile = profiles[normalizedPubkey] ?: userProfileDao.getProfile(normalizedPubkey)?.toDomain()
            profile?.let { profiles[normalizedPubkey] = it }

            // Trigger NIP-05 verification in background if needed (SSOT)
            profile?.let { triggerNip05VerificationIfNeeded(it) }

            profile
        }
    override suspend fun getProfiles(pubkeys: List<String>): List<UserProfile> {
        if (pubkeys.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            val normalizedRequested = pubkeys.map { it.lowercase() }
            val missingPubkeys = missingProfilePubkeys(normalizedRequested, profiles.keys)

            if (missingPubkeys.isNotEmpty()) {
                userProfileDao.getProfiles(missingPubkeys)
                    .map { it.toDomain() }
                    .forEach {
                        profiles[it.pubkey.lowercase()] = it
                        // Trigger NIP-05 verification in background if needed (SSOT) — mirrors
                        // getProfile(); without this, batch-loaded profiles (e.g. follow lists)
                        // never kick off verification at all.
                        triggerNip05VerificationIfNeeded(it)
                    }
            }

            normalizedRequested.mapNotNull(profiles::get)
        }
    }

    override suspend fun searchLocalProfiles(query: String, limit: Int): List<UserProfile> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            userProfileDao.searchProfilesByName(trimmed, limit).map { it.toDomain() }
        }
    }

    override fun observeProfileSearch(query: String, limit: Int): Flow<List<UserProfile>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return flowOf(emptyList())
        val escaped = trimmed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return userProfileDao.observeProfilesMatching(escaped, limit).map { rows -> rows.map { it.toDomain() } }
    }

    override fun saveProfile(profile: UserProfile) {
        repoScope.launch {
            val existing = userProfileDao.getProfile(profile.pubkey)?.toDomain()
            if (existing != null) {
                // Ignore stale or identical metadata updates to avoid useless recompositions/log spam.
                val hasNewerData = profile.lastUpdated >= existing.lastUpdated
                val changed = profile.name != existing.name ||
                    profile.displayName != existing.displayName ||
                    profile.picture != existing.picture ||
                    profile.about != existing.about ||
                    profile.nip05 != existing.nip05 ||
                    profile.website != existing.website ||
                    profile.banner != existing.banner ||
                    profile.lud06 != existing.lud06 ||
                    profile.lud16 != existing.lud16 ||
                    // NIP-30 emoji tags live in the event, not the content, and can change on
                    // their own even when every content field matches — keep the newer copy.
                    profile.customEmojis != existing.customEmojis

                if (!hasNewerData || !changed) {
                    return@launch
                }
            }

            userProfileDao.insertProfile(profile.toEntity())
            profiles[profile.pubkey.lowercase()] = profile
            _profileFlow.tryEmit(profile)

            // Auto-verify NIP-05 if profile has nip05 identifier and not yet verified (SSOT pattern)
            triggerNip05VerificationIfNeeded(profile)

            // Prefetch avatar image to reduce UI jank on first render (concurrency-limited, Tor-guarded)
            val pictureUrl = profile.picture?.takeIf { it.isNotBlank() }
            if (pictureUrl != null) {
                try {
                    // Fire-and-forget prefetch; ImagePrefetcher handles Tor readiness and concurrency
                    imagePrefetcher.prefetchAsync(pictureUrl, scopeTag = "profile")
                } catch (e: Exception) {
                    logger.d { "Avatar prefetch scheduling failed: ${scrubThrowableMessageForLogs(e)}" }
                }
            }
            logger.d { "Profile updated" }
        }
    }

    override fun getRelayList(pubkey: String): RelayListMetadata? {
        // Defensive lowercase — relayLists is only ever written with an already-lowercased key
        // (RelayListMetadata.fromEvent normalizes event.pubkey), but this read side trusted every
        // caller to do the same. Every current call site happens to already normalize, but a
        // future caller passing a raw/mixed-case pubkey would silently get null — the exact same
        // shape of bug as the relay-URL comparisons fixed elsewhere.
        return relayLists[pubkey.lowercase()]
    }

    override fun getDmRelayList(pubkey: String): DmRelayList? {
        return dmRelayLists[pubkey.lowercase()]
    }

    override fun saveDmRelayList(dmRelayList: DmRelayList) {
        // compute() (not read-then-write) so the staleness check and the map write are one atomic
        // step per pubkey — same reasoning as saveRelayList below. Only the value that wins the
        // compute ever triggers side effects.
        val accepted = dmRelayLists.compute(dmRelayList.pubkey) { _, existing ->
            if (existing != null && existing.lastUpdated >= dmRelayList.lastUpdated) existing else dmRelayList
        } === dmRelayList
        if (!accepted) return
        if (isCurrentUser(dmRelayList.pubkey)) {
            repoScope.launch(Dispatchers.IO) {
                runCatching { applyDmRelayListToLocalConfig(dmRelayList) }
                    .onFailure { e ->
                        logger.d { "Failed to apply DM relay list automatically: ${scrubThrowableMessageForLogs(e)}" }
                    }
            }
        }
        logger.d { "DM relay list updated (${dmRelayList.relays.size} relays)" }
    }

    override fun getServerList(pubkey: String): UserServerList? {
        return serverLists[pubkey.lowercase()]
    }

    override fun saveServerList(serverList: UserServerList) {
        // compute() (not read-then-write) so the staleness check and the map write are one atomic
        // step per pubkey — same reasoning as saveRelayList below. Only the value that wins the
        // compute ever logs.
        val accepted = serverLists.compute(serverList.pubkey) { _, existing ->
            if (existing != null && existing.lastUpdated >= serverList.lastUpdated) existing else serverList
        } === serverList
        if (!accepted) return
        logger.d { "Blossom server list updated (${serverList.servers.size} servers)" }
    }

    override fun saveRelayList(relayList: RelayListMetadata) {
        // Same staleness guard as saveDmRelayList: relays don't all answer at once, so an older
        // kind:10002 from a slow relay can arrive after a newer one from a fast relay. Applying
        // it anyway would regress the cached list — for a followed author that's just stale
        // data, but for the current user it would also (see applyRelayListToLocalConfig) undo
        // the outbox/inbox roles the newer event just set.
        //
        // compute() (not a plain read-then-write) so the staleness check and the map write are
        // one atomic step per pubkey: two concurrent deliveries of the same pubkey's kind:10002
        // (e.g. from a fast relay and a slow relay during post-login hydration) can otherwise both
        // read the same "existing" value before either writes, both pass the check, and both
        // schedule their own applyRelayListToLocalConfig — with only launch/mutex-acquisition
        // order, not recency, deciding which one's DB write lands last. Only the value that wins
        // this compute() is ever scheduled; see the `relayLists[relayList.pubkey] != relayList`
        // guard in applyRelayListToLocalConfig for why this alone isn't sufficient.
        val accepted = relayLists.compute(relayList.pubkey) { _, existing ->
            if (existing != null && existing.lastUpdated >= relayList.lastUpdated) existing else relayList
        } === relayList
        if (!accepted) return
        if (isCurrentUser(relayList.pubkey)) {
            repoScope.launch(Dispatchers.IO) {
                runCatching { applyRelayListToLocalConfig(relayList) }
                    .onFailure { e ->
                        logger.d { "Failed to apply relay list automatically: ${scrubThrowableMessageForLogs(e)}" }
                    }
            }
        } else {
            // Any other tracked author's (follow, quoted/mentioned/thread author, viewed
            // profile — whoever this relay list was fetched for) declared relays — write, read,
            // AND unmarked — are candidates to auto-add as read-only "discovered" relays. Not
            // just getOutboxRelays(): a read-only (inbox) relay is a real relay too, and skipping
            // it here meant "discover every relay we can" silently missed a third of what a
            // kind:10002 can actually declare. Done directly here, on arrival, rather than as a
            // separate periodic/batch pass over the whole follow list: this is the single choke
            // point every kind:10002 already flows through, so there is nothing left to
            // "discover" by revisiting it later.
            repoScope.launch(Dispatchers.IO) {
                runCatching { addDiscoveredRelays(relayList.getAllDeclaredRelays()) }
                    .onFailure { e ->
                        logger.d { "Failed to add discovered relays automatically: ${scrubThrowableMessageForLogs(e)}" }
                    }
            }
        }
        logger.d { "Relay list updated" }
    }

    override fun observeRelayTagList(list: OwnRelayList, pubkey: String): Flow<RelayTagList?> {
        val key = list to pubkey.lowercase()
        return _relayTagLists.map { it[key] }.distinctUntilChanged()
    }

    override suspend fun applyDecryptedRelayTagList(list: OwnRelayList, pubkey: String, relayUrls: Set<String>) {
        if (!isCurrentUser(pubkey)) return
        // A decrypted list is the owner's own signed state, so an empty one (every relay removed
        // in another client) applies too.
        runCatching { applyOwnListToLocalConfig(list, relayUrls, allowEmpty = true) }
            .onFailure { e ->
                logger.d { "Failed to apply decrypted relay list: ${scrubThrowableMessageForLogs(e)}" }
            }
    }

    override fun saveRelayTagList(list: RelayTagList) {
        // Same staleness guard as saveRelayList/saveDmRelayList. updateAndGet() (not
        // read-then-write) so the staleness check and the map write are one atomic step; only the
        // value that wins ever triggers side effects. "Did mine win" is read back from the value
        // it RETURNED, not latched by a flag inside the lambda — the operator re-runs the lambda
        // when another thread wins the compare-and-set, so a flag set by a losing attempt would
        // survive into the winning one and let a rejected (stale) list apply its side effects.
        val key = list.list to list.ownerPubkey
        val updated = _relayTagLists.updateAndGet { current ->
            val existing = current[key]
            if (existing != null && existing.updatedAt >= list.updatedAt) {
                current
            } else {
                current + (key to list)
            }
        }
        if (updated[key] !== list) return
        if (isCurrentUser(list.ownerPubkey)) {
            // A list with an encrypted part applies once RelayListDecryptionCoordinator has
            // decrypted it (public ∪ private tags); applying the public tags here as well could
            // land after that and drop the private ones.
            if (list.encryptedContent != null || list.relayUrls.isEmpty()) return
            repoScope.launch(Dispatchers.IO) {
                runCatching { applyOwnListToLocalConfig(list.list, list.relayUrls) }
                    .onFailure { e ->
                        logger.d { "Failed to apply relay list automatically: ${scrubThrowableMessageForLogs(e)}" }
                    }
            }
        } else {
            // Any other tracked author's declared relays are candidates to auto-add, same as an
            // outbox relay — informational discovery only, not a role on their relay rows.
            repoScope.launch(Dispatchers.IO) {
                runCatching { addDiscoveredRelays(list.relayUrls.toList()) }
                    .onFailure { e ->
                        logger.d { "Failed to add discovered relays automatically: ${scrubThrowableMessageForLogs(e)}" }
                    }
            }
        }
        logger.d { "Relay tag list updated (${list.relayUrls.size} public relays)" }
    }

    override fun discoverRelayHints(relayUrls: List<String>) {
        if (relayUrls.isEmpty()) return
        repoScope.launch(Dispatchers.IO) {
            runCatching { addDiscoveredRelays(relayUrls) }
                .onFailure { e ->
                    logger.d { "Failed to add discovered relays from hints: ${scrubThrowableMessageForLogs(e)}" }
                }
        }
    }

    /**
     * Auto-adds any of [candidateUrls] not already configured as a discovered relay — shared by
     * [saveRelayList] (a tracked author's relays) and [discoverRelayHints] (NIP-19 relay hints), so
     * both agree on what's safe to add. Bounded by [MAX_TOTAL_DISCOVERED_RELAYS] across the whole
     * session (neither a malformed relay list nor a malicious relay hint can run away the pool),
     * and never adds a relay whose host is a loopback/private/link-local address — see
     * [isLocalNetworkRelayUrl]. Each insert re-checks the URL under the relay table's lock, so a
     * relay the user adds at the same moment is never replaced.
     */
    private suspend fun addDiscoveredRelays(candidateUrls: List<String>) = relayConfigMutex.withLock {
        val allRelays = relayRepository.getAllRelays().first()
        val existingUrls = allRelays.mapTo(HashSet()) { normalizeRelayUrl(it.url) }
        val discoveredCount = allRelays.count { it.isDiscovered }
        val budget = (MAX_TOTAL_DISCOVERED_RELAYS - discoveredCount).coerceAtLeast(0)

        val toAdd = selectNewDiscoverableRelayUrls(
            outboxRelayUrls = candidateUrls,
            existingUrls = existingUrls,
            budget = budget
        )

        toAdd.forEach { url ->
            relayRepository.editRelayByUrl(url) { current -> current ?: newRelay(url, discovered = true) }
        }
    }

    override fun wasRelayListContentApplied(encryptedContent: String): Boolean =
        encryptedContent in appliedRelayListContent

    override fun markRelayListContentApplied(encryptedContent: String) {
        appliedRelayListContent.add(encryptedContent)
    }

    override fun clearAll() {
        relayLists.clear()
        dmRelayLists.clear()
        serverLists.clear()
        _relayTagLists.value = emptyMap()
        appliedRelayListContent.clear()
        profiles.clear()
        repoScope.launch(Dispatchers.IO) {
            userProfileDao.deleteAll()
        }
        logger.d { "Cleared in-memory user cache" }
    }

    override fun cachedProfileCount(): Int = profiles.size

    override fun cachedRelayListCount(): Int = relayLists.size + dmRelayLists.size + serverLists.size

    override fun observeProfile(pubkey: String): Flow<UserProfile?> {
        val normalizedPubkey = pubkey.lowercase()
        return userProfileDao.observeProfile(normalizedPubkey).map { it?.toDomain() }
    }

    override suspend fun isProfileFresh(pubkey: String): Boolean {
        val freshThreshold = thresholdMillisBefore(PROFILE_FRESH_TTL_MS)
        return withContext(Dispatchers.IO) {
            userProfileDao.isFresh(pubkey, freshThreshold) > 0
        }
    }

    override fun isSignedInUser(pubkey: String): Boolean = isCurrentUser(pubkey)

    private fun isCurrentUser(pubkey: String): Boolean {
        return normalizeCurrentUserPubkey(userPreferences.getPublicKey()) == pubkey.lowercase()
    }

    private fun normalizedCurrentUserPubkey(): String? {
        return normalizeCurrentUserPubkey(userPreferences.getPublicKey())
    }

    private fun scheduleStaleProfileCleanup() {
        repoScope.launch {
            while (true) {
                delay(24 * 60 * 60 * 1000L) // every 24 hours
                pruneStaleData()
            }
        }
    }

    /**
     * Sweeps [profiles] (Room-backed) plus the pure in-memory [relayLists]/[dmRelayLists]/
     * [serverLists] maps of anyone but the signed-in user, dropping entries older than
     * [STALE_PROFILE_TTL_MS]. Extracted from [scheduleStaleProfileCleanup]'s loop body so a
     * real-memory-pressure trim (see `TrimMemoryCachesUseCase`) can trigger the same sweep
     * on demand instead of waiting up to 24h for it.
     */
    override suspend fun pruneStaleData() = withContext(Dispatchers.IO) {
        val threshold = thresholdMillisBefore(STALE_PROFILE_TTL_MS)
        val currentUserPubkey = normalizedCurrentUserPubkey()
        val deleted = userProfileDao.deleteStaleProfiles(threshold, currentUserPubkey)
        if (deleted > 0) {
            profiles.keys.removeIf { it != currentUserPubkey }
        }
        if (deleted > 0) {
            logger.d { "Cleaned up $deleted stale profiles" }
        }
        // relayLists/dmRelayLists are pure in-memory (unlike profiles, which is
        // Room-backed) — populated by every NIP-65/NIP-17 relay-list event ever seen
        // this session and otherwise only cleared by full logout. Prune the same way,
        // using each entry's own event timestamp (lastUpdated, Unix seconds) against
        // the same 7-day threshold.
        val thresholdSeconds = threshold / 1000
        relayLists.entries.removeIf { (pubkey, list) ->
            pubkey != currentUserPubkey && list.lastUpdated < thresholdSeconds
        }
        dmRelayLists.entries.removeIf { (pubkey, list) ->
            pubkey != currentUserPubkey && list.lastUpdated < thresholdSeconds
        }
        serverLists.entries.removeIf { (pubkey, list) ->
            pubkey != currentUserPubkey && list.lastUpdated < thresholdSeconds
        }
        Unit
    }

    /**
     * The user's own kind 10002 from a relay: its write and read markers become the published
     * Outbox and Inbox lists. Other lists' roles on the same relays are untouched, and the user's
     * unpublished edits stay on top (see [RelayRepository.applyPublishedLists]).
     */
    private suspend fun applyRelayListToLocalConfig(relayList: RelayListMetadata): Unit = relayConfigMutex.withLock {
        // saveRelayList's compute() guarantees relayLists[pubkey] always holds the most recently
        // accepted list, but not that this coroutine runs before one scheduled for a newer list —
        // mutex acquisition order isn't recency order. If a newer list has since won the map slot,
        // this call is provably stale (superseded before it got the lock) and must not touch the
        // relay table, or it would strip relays the newer list just declared.
        if (relayLists[relayList.pubkey] != relayList) return@withLock
        val outbox = relayList.getOutboxRelays().toSet()
        val inbox = relayList.getInboxRelays().toSet()
        // An empty list is never applied: it would wipe every own relay, and a relay answering
        // with an empty or broken event is likelier than a user who deliberately has none.
        if (outbox.isEmpty() && inbox.isEmpty()) return@withLock
        relayRepository.applyPublishedLists(mapOf(RelayRole.OUTBOX to outbox, RelayRole.INBOX to inbox))
    }

    /** The user's own kind 10050 from a relay; same rules as [applyRelayListToLocalConfig]. */
    private suspend fun applyDmRelayListToLocalConfig(dmRelayList: DmRelayList): Unit = relayConfigMutex.withLock {
        if (dmRelayLists[dmRelayList.pubkey] != dmRelayList) return@withLock
        val urls = dmRelayList.relays.toSet()
        if (urls.isEmpty()) return@withLock
        relayRepository.applyPublishedLists(mapOf(RelayRole.DM to urls))
    }

    /** One of the user's own [RelayTagList]s (public tags, or public ∪ decrypted private tags). */
    private suspend fun applyOwnListToLocalConfig(list: OwnRelayList, relayUrls: Set<String>, allowEmpty: Boolean = false): Unit =
        relayConfigMutex.withLock {
            if (relayUrls.isEmpty() && !allowEmpty) return@withLock
            relayRepository.applyPublishedLists(list.roles.associateWith { relayUrls })
        }

    /**
     * Auto-verify NIP-05 identifier for the profile if not yet verified.
     * Runs asynchronously in background to avoid blocking saveProfile().
     * SSOT: verification result is persisted back to UserRepository when complete.
     */
    private fun triggerNip05VerificationIfNeeded(profile: UserProfile) {
        val nip05 = profile.nip05?.takeIf { it.isNotBlank() } ?: return

        // Only verify if NotAvailable or Pending (avoid re-verifying Verified/Failed)
        if (profile.nip05VerificationState != Nip05VerificationState.NotAvailable &&
            profile.nip05VerificationState != Nip05VerificationState.Pending) {
            return
        }

        repoScope.launch {
            try {
                // Set state to Pending while verifying
                val pendingProfile = profile.copy(nip05VerificationState = Nip05VerificationState.Pending)
                userProfileDao.insertProfile(pendingProfile.toEntity())
                // Keep the in-memory cache (checked first by getProfile/getProfiles) in sync,
                // otherwise every later lookup keeps returning the stale NotAvailable snapshot
                // even after Room and profileFlow have moved on.
                profiles[profile.pubkey.lowercase()] = pendingProfile
                _profileFlow.tryEmit(pendingProfile)

                // Verify NIP-05 via Nip05Repository
                val verificationState = nip05Repository.verifyNip05(nip05, profile.pubkey)
                    .getOrNull() ?: Nip05VerificationState.Failed

                // Save the verified profile
                val verifiedProfile = profile.copy(nip05VerificationState = verificationState)
                userProfileDao.insertProfile(verifiedProfile.toEntity())
                profiles[profile.pubkey.lowercase()] = verifiedProfile
                _profileFlow.tryEmit(verifiedProfile)

                logger.d { "NIP-05 verification completed: $verificationState for nip05" }
            } catch (e: Exception) {
                logger.d { "NIP-05 verification failed: ${scrubThrowableMessageForLogs(e)}" }
            }
        }
    }
}

internal fun normalizeCurrentUserPubkey(rawPubkey: String?): String? {
    return rawPubkey
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.isNotBlank() && it.length == 64 && it != "0".repeat(64) }
}

