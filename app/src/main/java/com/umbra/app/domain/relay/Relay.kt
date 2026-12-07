package com.umbra.app.domain.relay

import com.umbra.app.domain.nip11.RelayInfo
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * One relay Umbra knows about: either on the signed-in user's own lists (a [RelayRole] declared
 * in a published list, or added/removed locally and not published yet) or discovered from other
 * people's relay lists and hints ([isDiscovered]).
 *
 * The `is…Enabled` flags are what the user's **published** lists declare. [pendingRoleEdits]
 * holds local edits not published yet: `true` puts the relay on that list, `false` takes it off.
 * An edit always differs from the published flag ([normalized] drops one that doesn't), so the
 * number of unpublished changes is the number of entries. What Umbra actually uses is the edited
 * state, [isListed]; the `is…Active` properties derive from it.
 */
@Serializable
data class Relay(
    val id: String,

    /** Normalized WebSocket URL (ws:// or wss://). */
    val url: String,

    /**
     * Whether Umbra connects to this relay at all. Only a discovered relay can be off (switched
     * off by the user, or auto-disabled after failing too often); a relay on one of the user's own
     * lists is always on — [normalized] enforces it.
     */
    val isEnabled: Boolean = true,

    /** Published NIP-65 read (inbox) marker. */
    val isReadEnabled: Boolean = true,
    /** Published NIP-65 write (outbox) marker. */
    val isWriteEnabled: Boolean = true,
    /** On the published NIP-17 DM relay list (kind 10050). */
    val isDmEnabled: Boolean = false,
    /** On the published search relay list (kind 10007). */
    val isSearchEnabled: Boolean = false,
    /** On the published index relay list (kind 10086). */
    val isIndexEnabled: Boolean = false,
    /** On the published private relay list (NIP-37, kind 10013). */
    val isPrivateEnabled: Boolean = false,

    /** Unpublished list edits: `true` adds the relay to that role's list, `false` removes it. */
    val pendingRoleEdits: Map<RelayRole, Boolean> = emptyMap(),

    val isOnion: Boolean = false,

    /**
     * Auto-added from other people's relay lists or relay hints (or seeded on first login), never
     * one of the user's own. Cleared once the relay is on a published list of the user's.
     */
    val isDiscovered: Boolean = false,

    val connectionTimeoutMs: Long = 5000,

    val addedAtMillis: Long = System.currentTimeMillis(),

    /** NIP-11 relay information document. */
    val relayInfo: RelayInfo? = null,

    /** Epoch millis when NIP-11 was last fetched from the network (null = never). */
    val nip11FetchedAtMillis: Long? = null
) {
    fun isPublished(role: RelayRole): Boolean = when (role) {
        RelayRole.OUTBOX -> isWriteEnabled
        RelayRole.INBOX -> isReadEnabled
        RelayRole.DM -> isDmEnabled
        RelayRole.SEARCH -> isSearchEnabled
        RelayRole.INDEX -> isIndexEnabled
        RelayRole.PRIVATE -> isPrivateEnabled
    }

    fun withPublished(role: RelayRole, published: Boolean): Relay = when (role) {
        RelayRole.OUTBOX -> copy(isWriteEnabled = published)
        RelayRole.INBOX -> copy(isReadEnabled = published)
        RelayRole.DM -> copy(isDmEnabled = published)
        RelayRole.SEARCH -> copy(isSearchEnabled = published)
        RelayRole.INDEX -> copy(isIndexEnabled = published)
        RelayRole.PRIVATE -> copy(isPrivateEnabled = published)
    }

    /** Whether the relay is on [role]'s list once the pending edits are applied. */
    fun isListed(role: RelayRole): Boolean = pendingRoleEdits[role] ?: isPublished(role)

    /** Records a local edit putting the relay on (or taking it off) [role]'s list. */
    fun withListed(role: RelayRole, listed: Boolean): Relay =
        copy(pendingRoleEdits = pendingRoleEdits + (role to listed))

    val isReadActive: Boolean get() = isEnabled && isListed(RelayRole.INBOX)
    val isWriteActive: Boolean get() = isEnabled && isListed(RelayRole.OUTBOX)
    val isDmActive: Boolean get() = isEnabled && isListed(RelayRole.DM)
    val isSearchActive: Boolean get() = isEnabled && isListed(RelayRole.SEARCH)
    val isIndexActive: Boolean get() = isEnabled && isListed(RelayRole.INDEX)

    /** On at least one of the user's own lists, counting unpublished edits. */
    fun hasAnyAssignedRole(): Boolean = RelayRole.entries.any { isListed(it) }

    /**
     * A role Umbra reads or writes through. Private relays (kind 10013) are excluded: nothing uses
     * them yet, so being on that list alone doesn't open a connection.
     */
    fun hasAnyActiveRole(): Boolean = isReadActive || isWriteActive || isDmActive || isSearchActive || isIndexActive

    /** Whether Umbra keeps a connection to this relay (blocked relays aside). */
    val isConnectable: Boolean get() = isEnabled && (hasAnyActiveRole() || isDiscovered)

    /**
     * The row as it should be stored, or null when nothing keeps it: drops edits that match the
     * published flags, keeps a relay on the user's lists enabled, and stops treating a relay on a
     * published list as discovered. A relay that is neither discovered nor on any list (published
     * or pending) is removed.
     */
    fun normalized(): Relay? {
        val edits = pendingRoleEdits.filter { (role, listed) -> listed != isPublished(role) }
        val anyPublished = RelayRole.entries.any { isPublished(it) }
        val result = copy(
            pendingRoleEdits = edits,
            isDiscovered = isDiscovered && !anyPublished
        ).let { if (it.hasAnyAssignedRole()) it.copy(isEnabled = true) else it }
        val keep = result.isDiscovered || anyPublished || result.hasAnyAssignedRole()
        return result.takeIf { keep }
    }
}

/**
 * Shared relay ID generator used across manual and automatic relay creation flows.
 */
object RelayIdGenerator {
    fun create(seed: Long = System.currentTimeMillis()): String = "relay_$seed"

    /** Collision-free id for rows created in a batch within the same millisecond. */
    fun unique(): String = "relay_${UUID.randomUUID()}"
}

/** A new row for [url] on none of the user's lists; the caller sets roles or [Relay.isDiscovered]. */
fun newRelay(url: String, discovered: Boolean = false): Relay {
    val normalized = normalizeRelayUrl(url)
    return Relay(
        id = RelayIdGenerator.unique(),
        url = normalized,
        isReadEnabled = false,
        isWriteEnabled = false,
        isOnion = normalized.contains(".onion", ignoreCase = true),
        isDiscovered = discovered
    )
}
