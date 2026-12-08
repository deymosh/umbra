package com.umbra.app.data.db.entities

import androidx.room.Entity

/**
 * A draft of [accountPubkey] (see domain/nip37/Draft.kt). Scoped by account so one account's
 * drafts never show under another.
 */
@Entity(tableName = "drafts", primaryKeys = ["accountPubkey", "id"])
data class DraftEntity(
    val accountPubkey: String,
    val id: String,
    val content: String,
    val replyToEventId: String?,
    val kind: Int,
    val sensitive: Boolean,
    val updatedAtMillis: Long,
    val syncedAt: Long?,
    val dirty: Boolean,
    val deleted: Boolean
)
