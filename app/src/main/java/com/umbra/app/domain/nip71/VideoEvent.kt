package com.umbra.app.domain.nip71

import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip36.ContentWarning
import com.umbra.app.domain.nip36.extractContentWarning
import com.umbra.app.domain.nip92.ImetaTag
import com.umbra.app.domain.nip92.extractImetaTags

/** The NIP-71 video kinds: normal (21) and short-form portrait (22). */
val VIDEO_EVENT_KINDS = setOf(Event.KIND_VIDEO_EVENT, Event.KIND_SHORT_FORM_PORTRAIT_VIDEO_EVENT)

/**
 * A NIP-71 video post. The video lives in `imeta` tags, one per variant (resolution or audio
 * track); `.content` is its description.
 */
data class VideoEvent(
    val title: String?,
    /** Video variants in tag order; the first is the one to play. Audio-only tracks are left out. */
    val variants: List<ImetaTag>,
    val description: String,
    val contentWarning: ContentWarning?
) {
    /** The still for a grid cell: the first variant's preview image, if any variant has one. */
    val previewImage: String? get() = variants.firstNotNullOfOrNull { it.previewImage }
}

/** Returns null if [event] is not kind 21 or 22. */
fun extractVideoEvent(event: Event): VideoEvent? {
    if (event.kind !in VIDEO_EVENT_KINDS) return null
    return VideoEvent(
        title = event.tags.firstOrNull { it.getOrNull(0) == "title" }?.getOrNull(1),
        variants = extractImetaTags(event.tags).values.filterNot { it.mimeType?.startsWith("audio/") == true },
        description = event.content,
        contentWarning = extractContentWarning(event)
    )
}
