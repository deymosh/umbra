package com.umbra.app.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.umbra.app.R
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip36.extractContentWarning
import com.umbra.app.domain.nip68.extractPictureEvent
import com.umbra.app.domain.nip71.VIDEO_EVENT_KINDS
import com.umbra.app.domain.nip71.extractVideoEvent
import com.umbra.app.domain.nip92.extractImetaTags
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.ui.components.extractImageUrls
import com.umbra.app.ui.components.extractVideoUrls
import com.umbra.app.ui.components.media.rememberRetryingAsyncImagePainter
import com.umbra.app.domain.feed.NSFW_HASHTAG
import com.umbra.app.ui.moderation.LocalVeilNsfw

/** The dedicated media kinds a profile asks relays for: NIP-68 pictures and NIP-71 videos. */
internal val MEDIA_POST_KINDS = setOf(Event.KIND_PICTURE) + VIDEO_EVENT_KINDS

/** Cells per row in the profile's Media grid. */
internal const val MEDIA_GRID_COLUMNS = 3

/** One cell of the profile's Media grid: a post with media, shown by its first item. */
@Immutable
data class ProfileMediaItem(
    val eventId: String,
    val createdAt: Long,
    /** The still to show; null for a video with no preview image. */
    val thumbnailUrl: String?,
    val isVideo: Boolean,
    /** The post carries more than one picture or video. */
    val hasMore: Boolean,
    /** NIP-36 content warning: the cell stays veiled and the thread asks before showing it. */
    val isSensitive: Boolean,
    /** Tagged #nsfw: veiled like [isSensitive] while the Home filter hides NSFW ([LocalVeilNsfw]). */
    val isNsfwTagged: Boolean = false
)

/**
 * The Media grid, newest first: this author's picture and video posts, plus their kind-1 notes
 * (top-level or replies, not reposts of someone else's) that link an image or video.
 */
internal fun profileMediaItems(authorPubkey: String, mediaPosts: List<Event>, notes: List<Event>): List<ProfileMediaItem> =
    (mediaPosts + notes)
        .asSequence()
        .filter { it.pubkey.equals(authorPubkey, ignoreCase = true) }
        .distinctBy { it.id }
        .mapNotNull(::mediaItemOf)
        .sortedWith(compareByDescending<ProfileMediaItem> { it.createdAt }.thenBy { it.eventId })
        .toList()

private fun mediaItemOf(event: Event): ProfileMediaItem? {
    val sensitive = extractContentWarning(event) != null
    val nsfw = event.hasAnyHashtag(setOf(NSFW_HASHTAG))
    return when (event.kind) {
        Event.KIND_PICTURE -> {
            val images = extractPictureEvent(event)?.images.orEmpty()
            val first = images.firstOrNull() ?: return null
            ProfileMediaItem(event.id, event.createdAt, first.url, isVideo = false, hasMore = images.size > 1, isSensitive = sensitive, isNsfwTagged = nsfw)
        }
        in VIDEO_EVENT_KINDS -> {
            val video = extractVideoEvent(event)?.takeIf { it.variants.isNotEmpty() } ?: return null
            // Variants are one video in several resolutions, not several items.
            ProfileMediaItem(event.id, event.createdAt, video.previewImage, isVideo = true, hasMore = false, isSensitive = sensitive, isNsfwTagged = nsfw)
        }
        Event.KIND_TEXT_NOTE -> {
            val imeta = extractImetaTags(event.tags)
            val linked = LINKED_URL.findAll(event.content).map { it.value }.toSet()
            val images = (extractImageUrls(event.content) + imeta.values.filter { it.url in linked && it.mimeType?.startsWith("image/") == true }.map { it.url }).distinct()
            val videos = (extractVideoUrls(event.content) + imeta.values.filter { it.url in linked && it.mimeType?.startsWith("video/") == true }.map { it.url }).distinct()
            val total = images.size + videos.size
            when {
                images.isNotEmpty() -> ProfileMediaItem(event.id, event.createdAt, images.first(), isVideo = false, hasMore = total > 1, isSensitive = sensitive, isNsfwTagged = nsfw)
                videos.isNotEmpty() -> ProfileMediaItem(
                    event.id,
                    event.createdAt,
                    thumbnailUrl = imeta[videos.first()]?.previewImage,
                    isVideo = true,
                    hasMore = total > 1,
                    isSensitive = sensitive,
                    isNsfwTagged = nsfw
                )
                else -> null
            }
        }
        else -> null
    }
}

/** One row of the Media grid: up to [MEDIA_GRID_COLUMNS] square cells, empty slots left blank. */
@Composable
internal fun ProfileMediaRow(
    items: List<ProfileMediaItem>,
    authorPubkey: String,
    userRepository: UserRepository,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = MediaGridGap),
        horizontalArrangement = Arrangement.spacedBy(MediaGridGap)
    ) {
        items.forEach { item ->
            ProfileMediaCell(
                item = item,
                authorPubkey = authorPubkey,
                userRepository = userRepository,
                onClick = { onOpen(item.eventId) },
                modifier = Modifier.weight(1f)
            )
        }
        repeat(MEDIA_GRID_COLUMNS - items.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun ProfileMediaCell(
    item: ProfileMediaItem,
    authorPubkey: String,
    userRepository: UserRepository,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val veiled = item.isSensitive || (item.isNsfwTagged && LocalVeilNsfw.current)
    val description = stringResource(
        when {
            veiled -> R.string.profile_media_sensitive_cd
            item.isVideo -> R.string.profile_media_video_cd
            else -> R.string.profile_media_picture_cd
        }
    )
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = description, onClick = onClick)
    ) {
        val url = item.thumbnailUrl
        if (veiled) {
            Icon(
                imageVector = Icons.Outlined.VisibilityOff,
                contentDescription = description,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(22.dp)
            )
        } else if (url != null) {
            val cellPx = (LocalWindowInfo.current.containerSize.width / MEDIA_GRID_COLUMNS).coerceAtLeast(1)
            val painter = rememberRetryingAsyncImagePainter(
                url = url,
                targetWidthPx = cellPx,
                targetHeightPx = cellPx,
                authorPubkey = authorPubkey,
                userRepository = userRepository
            )
            Image(
                painter = painter.painter,
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        when {
            veiled -> Unit
            item.isVideo -> CellBadge(Icons.Filled.PlayArrow, if (url == null) Alignment.Center else Alignment.TopEnd)
            item.hasMore -> CellBadge(Icons.Outlined.Collections, Alignment.TopEnd)
        }
    }
}

/** A small icon on a dark disc, so it reads over any picture. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.CellBadge(icon: ImageVector, alignment: Alignment) {
    Box(
        modifier = Modifier
            .align(alignment)
            .padding(6.dp)
            .size(24.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

private val MediaGridGap = 2.dp

// Any link in a note: an imeta tag only counts for a URL the note actually shows.
private val LINKED_URL = Regex("""https?://\S+""")
