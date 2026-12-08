package com.umbra.app.domain.nip37

import com.umbra.app.domain.nip01.Event
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** NIP-40 lifetime NIP-37 recommends for a wrap; every sync of a draft renews it. */
const val DRAFT_WRAP_LIFETIME_SECONDS = 90L * 24 * 60 * 60

/** Draft kinds Umbra's composer writes and can reopen. Wraps of any other kind are left alone. */
val EDITABLE_DRAFT_KINDS = setOf(Event.KIND_TEXT_NOTE, Event.KIND_COMMENT)

private const val CONTENT_WARNING_TAG = "content-warning"

/**
 * The unsigned draft event a wrap carries, as JSON (NIP-37: JSON-stringified, then NIP-44
 * encrypted to the author). A reply keeps its target as the `e` tag a published reply of that
 * kind would carry, so other NIP-37 clients reopen it as a reply too.
 */
fun draftEventJson(body: DraftBody, ownerPubkey: String, createdAt: Long): String = buildJsonObject {
    put("pubkey", ownerPubkey)
    put("created_at", createdAt)
    put("kind", body.kind)
    put("tags", buildJsonArray {
        body.replyToEventId?.let { target ->
            add(
                if (body.kind == Event.KIND_COMMENT) stringArray("e", target)
                else stringArray("e", target, "", "reply")
            )
        }
        if (body.sensitive) add(stringArray(CONTENT_WARNING_TAG))
    })
    put("content", body.content)
}.toString()

/**
 * Reads a decrypted draft event. Null when it isn't JSON, has no content, or is a kind Umbra's
 * composer can't edit.
 */
fun parseDraftEvent(json: String): DraftBody? {
    val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
    val kind = obj["kind"]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() } ?: return null
    if (kind !in EDITABLE_DRAFT_KINDS) return null
    val content = obj["content"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() } ?: return null
    if (content.isBlank()) return null
    val tags = (obj["tags"] as? JsonArray).orEmpty().mapNotNull { tag ->
        runCatching { tag.jsonArray.map { it.jsonPrimitive.content } }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
    return DraftBody(
        content = content,
        kind = kind,
        replyToEventId = replyTargetOf(kind, tags),
        sensitive = tags.any { it[0] == CONTENT_WARNING_TAG }
    )
}

private fun replyTargetOf(kind: Int, tags: List<List<String>>): String? {
    val eTags = tags.filter { it[0] == "e" && it.size >= 2 && it[1].isNotBlank() }
    if (kind == Event.KIND_COMMENT) return eTags.firstOrNull()?.get(1)
    return (eTags.firstOrNull { it.getOrNull(3) == "reply" }
        ?: eTags.firstOrNull { it.getOrNull(3) == "root" }
        ?: eTags.lastOrNull())?.get(1)
}

private fun stringArray(vararg values: String): JsonArray = buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

/** A fresh `d` identifier for a new draft. */
fun newDraftId(): String = java.util.UUID.randomUUID().toString()

/** The `d` identifier of a draft wrap. */
fun Event.draftIdentifier(): String? =
    tags.firstOrNull { it.size >= 2 && it[0] == "d" }?.get(1)?.takeIf { it.isNotBlank() }

/** The `k` tag: the kind of the draft inside a wrap. */
fun Event.draftKind(): Int? =
    tags.firstOrNull { it.size >= 2 && it[0] == "k" }?.get(1)?.toIntOrNull()

/** NIP-37: a blanked content signals the draft was deleted. */
val Event.isDeletedDraftWrap: Boolean get() = content.isBlank()

/** What applying a wrap read from a relay does to the local drafts. */
sealed interface DraftMerge {
    /** The wrap is already known or changes nothing. */
    data object Ignore : DraftMerge

    /** Store [draft] in place of the local one. */
    data class Put(val draft: Draft) : DraftMerge

    /** Drop the local draft. */
    data object Remove : DraftMerge

    /**
     * Both devices edited the draft: the newer wrap takes the identifier and the unsynced local
     * text is kept as a separate draft, so nothing typed on either device is lost.
     */
    data class PutAndFork(val remote: Draft, val fork: Draft) : DraftMerge
}

/**
 * Applies a wrap with identifier [wrapId] and created_at [wrapCreatedAt] read from a relay to the
 * [local] draft with that identifier. [body] is the decrypted draft, or null for a deletion.
 * A wrap no newer than the one the local draft last caught up with is ignored; a newer one
 * replaces a draft with no local edits; when the local draft has edits of its own, matching text
 * just marks it synced and different text is kept as a separate draft ([DraftMerge.PutAndFork]).
 * A deletion never removes unsynced local text, and a local deletion never wins over newer text
 * from another device.
 */
fun mergeRemoteDraft(
    local: Draft?,
    wrapId: String,
    wrapCreatedAt: Long,
    body: DraftBody?,
    newId: () -> String
): DraftMerge {
    val synced = local?.syncedAt
    if (synced != null && wrapCreatedAt <= synced) return DraftMerge.Ignore
    val remote = body?.let {
        Draft(
            id = wrapId,
            content = it.content,
            replyToEventId = it.replyToEventId,
            kind = it.kind,
            sensitive = it.sensitive,
            updatedAt = wrapCreatedAt * 1000,
            syncedAt = wrapCreatedAt,
            dirty = false
        )
    }
    return when {
        local == null -> remote?.let { DraftMerge.Put(it) } ?: DraftMerge.Ignore
        !local.dirty -> remote?.let { DraftMerge.Put(it) } ?: DraftMerge.Remove
        remote == null -> if (local.deleted) DraftMerge.Remove else DraftMerge.Put(local.copy(syncedAt = wrapCreatedAt))
        local.deleted -> DraftMerge.Put(remote)
        local.body == remote.body -> DraftMerge.Put(local.copy(syncedAt = wrapCreatedAt, dirty = false))
        else -> DraftMerge.PutAndFork(
            remote = remote,
            fork = local.copy(id = newId(), syncedAt = null, dirty = true)
        )
    }
}
