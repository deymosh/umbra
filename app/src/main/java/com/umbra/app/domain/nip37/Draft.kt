package com.umbra.app.domain.nip37

import androidx.compose.runtime.Immutable
import com.umbra.app.domain.nip01.Event

/**
 * One unsent note or reply of the signed-in user. It lives in the encrypted database and is
 * synced to the user's private relays as a NIP-37 draft wrap (kind 31234) identified by [id].
 */
@Immutable
data class Draft(
    /** The wrap's `d` identifier; stays the same across edits and devices. */
    val id: String,
    val content: String,
    /** The note this draft replies to, or null for a new note. */
    val replyToEventId: String? = null,
    /** Kind of the draft event: a text note, or a NIP-22 comment when replying to anything else. */
    val kind: Int = Event.KIND_TEXT_NOTE,
    /** NIP-36: marked sensitive in the composer. */
    val sensitive: Boolean = false,
    /** Last local edit, epoch milliseconds. */
    val updatedAt: Long,
    /** created_at of the newest wrap this draft has caught up with; null if none was ever seen. */
    val syncedAt: Long? = null,
    /** Edited (or deleted) here since [syncedAt]: the wrap on the relays is out of date. */
    val dirty: Boolean = true,
    /** Deleted here; kept until the blank wrap that deletes it on the relays is published. */
    val deleted: Boolean = false
) {
    val body: DraftBody get() = DraftBody(content, kind, replyToEventId, sensitive)
}

/** What a draft says, as carried inside its wrap. */
@Immutable
data class DraftBody(
    val content: String,
    val kind: Int = Event.KIND_TEXT_NOTE,
    val replyToEventId: String? = null,
    val sensitive: Boolean = false
)
