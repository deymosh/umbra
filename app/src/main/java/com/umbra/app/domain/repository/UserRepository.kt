package com.umbra.app.domain.repository

import com.umbra.app.domain.nip17.DmRelayList
import com.umbra.app.domain.nip51.RelayTagList
import com.umbra.app.domain.relay.OwnRelayList
import com.umbra.app.domain.nip65.RelayListMetadata
import com.umbra.app.domain.nipb7.UserServerList
import com.umbra.app.domain.profile.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Repository contract for managing user profile and relay-list caches.
 */
interface UserRepository {
    suspend fun getProfile(pubkey: String): UserProfile?
    suspend fun getProfiles(pubkeys: List<String>): List<UserProfile>

    /** [getProfiles] pre-keyed by lowercased pubkey — the shape every caller needs it in. */
    suspend fun getProfilesByPubkey(pubkeys: Collection<String>): Map<String, UserProfile> =
        getProfiles(pubkeys.toList()).associateBy { it.pubkey.lowercase() }
    /** True if [pubkey] is the signed-in user's own pubkey. */
    fun isSignedInUser(pubkey: String): Boolean
    /**
     * Local-cache-only prefix search over name/displayName, for @-mention autocomplete while
     * composing — never triggers a relay fetch. [query] is the text typed after "@" (already
     * stripped of the "@" itself).
     */
    suspend fun searchLocalProfiles(query: String, limit: Int = 8): List<UserProfile>

    /**
     * Cached profiles whose name, display name or NIP-05 contains [query], newest first. Live:
     * profiles stored later (e.g. answers to a NIP-50 people search) appear as they land.
     */
    fun observeProfileSearch(query: String, limit: Int): Flow<List<UserProfile>>
    fun saveProfile(profile: UserProfile)
    // Room-backed, so it converges on the latest state (including async NIP-05 verification
    // results) regardless of whether a collector was listening at the moment of the write —
    // unlike profileFlow, which only reaches subscribers who are actively collecting.
    fun observeProfile(pubkey: String): Flow<UserProfile?>
    fun getRelayList(pubkey: String): RelayListMetadata?
    fun saveRelayList(relayList: RelayListMetadata)
    /**
     * Auto-adds any not-yet-configured relay from [relayUrls] as a read-only "discovered" relay
     * — same mechanism [saveRelayList] already uses for a followed author's outbox relays, just
     * fed from relay hints instead (NIP-19 nprofile1/nevent1's TLV type 1, or naddr1's), so a
     * link/mention/quote pointing at content we don't have yet stands a chance of actually being
     * findable instead of only ever checking relays we already happened to have configured.
     * Best-effort and asynchronous — a relay added here isn't connected in time to help whatever
     * fetch triggered this call; it helps subsequent ones.
     */
    fun discoverRelayHints(relayUrls: List<String>)
    fun getDmRelayList(pubkey: String): DmRelayList?
    fun saveDmRelayList(dmRelayList: DmRelayList)
    /** BUD-03 kind:10063 — the Blossom servers [pubkey] uploads their blobs to, priority-ordered. */
    fun getServerList(pubkey: String): UserServerList?
    /** Last-write-wins by [UserServerList.lastUpdated], same staleness guard as [saveRelayList]. */
    fun saveServerList(serverList: UserServerList)
    /**
     * Caches [list] (last-write-wins per list kind and owner by [RelayTagList.updatedAt], same
     * staleness guard as [saveRelayList]). For the current user, its public tags become that
     * list's published relays (an empty public part waits for decryption, see
     * [applyDecryptedRelayTagList]). For anyone else, every URL feeds the discovered-relay pool
     * [discoverRelayHints] uses.
     */
    fun saveRelayTagList(list: RelayTagList)
    /**
     * The cached list of kind [list] for [pubkey], live — the session's decryption coordinator
     * watches it for a fresh [RelayTagList.encryptedContent] to decrypt.
     */
    fun observeRelayTagList(list: OwnRelayList, pubkey: String): Flow<RelayTagList?>
    /**
     * Applies the current user's decrypted [list] — public tags ∪ decrypted private tags — as that
     * list's published relays. No-ops if [pubkey] isn't the current user.
     */
    suspend fun applyDecryptedRelayTagList(list: OwnRelayList, pubkey: String, relayUrls: Set<String>)
    /**
     * True once [encryptedContent] (a NIP-44 ciphertext from one of the user's [RelayTagList]s)
     * has been decrypted and applied this session, so the replayed cached list doesn't ask the
     * signer to decrypt it again.
     */
    fun wasRelayListContentApplied(encryptedContent: String): Boolean
    /** Marks [encryptedContent] as resolved — see [wasRelayListContentApplied]. */
    fun markRelayListContentApplied(encryptedContent: String)
    fun clearAll()
    val profileFlow: SharedFlow<UserProfile>
    suspend fun isProfileFresh(pubkey: String): Boolean

    /**
     * Prunes cached profiles/relay-lists/DM-relay-lists/server-lists for anyone but the signed-in
     * user that haven't been updated in a while. Normally runs on a 24h timer; also invoked
     * on-demand under real OS memory pressure (see `UmbraApp.onTrimMemory`) so a long session
     * doesn't have to wait up to 24h for its first sweep. Default is a no-op.
     */
    suspend fun pruneStaleData() {}

    /** Number of cached profiles — see ResourceUsageRepositoryImpl. */
    fun cachedProfileCount(): Int = 0

    /** Number of cached relay-list/DM-relay-list/server-list entries combined — see ResourceUsageRepositoryImpl. */
    fun cachedRelayListCount(): Int = 0
}

