package com.umbra.app.data.db.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for Nostr relay configurations. See [com.umbra.app.domain.relay.Relay] for what the
 * flags mean: the `is…Enabled` columns are the user's published lists, the `pending…` columns
 * their unpublished edits (null = no edit, true = added, false = removed).
 */
@Entity(
    tableName = "relays",
    indices = [
        Index("url", unique = true),  // No duplicate URLs
        Index("isEnabled"),             // Query filter for enabled relays
    ]
)
data class RelayEntity(
    @PrimaryKey
    val id: String,

    val url: String,
    val isEnabled: Boolean = true,
    val isReadEnabled: Boolean = true,
    val isWriteEnabled: Boolean = true,
    val isDmEnabled: Boolean = false,
    val isSearchEnabled: Boolean = false,
    val isIndexEnabled: Boolean = false,
    val isPrivateEnabled: Boolean = false,

    val pendingRead: Boolean? = null,
    val pendingWrite: Boolean? = null,
    val pendingDm: Boolean? = null,
    val pendingSearch: Boolean? = null,
    val pendingIndex: Boolean? = null,
    val pendingPrivate: Boolean? = null,

    // Normalized relay type flag (avoid computation on query)
    val isOnion: Boolean = false,

    // See Relay.isDiscovered — auto-added for followed-author outbox coverage, not user-added.
    val isDiscovered: Boolean = false,

    val connectionTimeoutMs: Long = 5000L,
    val addedAtMillis: Long = System.currentTimeMillis(),

    // NIP-11 relayInfo as JSON (optional, can be null)
    val relayInfoJson: String? = null,

    // Epoch millis when NIP-11 was last successfully fetched (null = never)
    val nip11FetchedAtMillis: Long? = null
)
