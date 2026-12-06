package com.umbra.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.draw.clip
import com.umbra.app.ui.theme.UmbraTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Repeat as RepeatFilled
import androidx.compose.material.icons.outlined.Repeat as RepeatOutlined
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.umbra.app.R

/**
 * A note's action row. Each chip's icon does the action; a reaction, repost or zap count is its
 * own tap target that opens who did it ([onReactionsClick], [onRepostsClick], [onZapsClick]), so
 * reading the list never publishes anything. Long-pressing Like opens the reaction picker
 * ([onLikeLongPress]).
 */
@Composable
fun ReactionBar(
    modifier: Modifier = Modifier,
    replyCount: Int,
    reactionCount: Int,
    repostCount: Int,
    isLiked: Boolean,
    canSign: Boolean,
    onReply: () -> Unit,
    onLike: () -> Unit,
    onRepost: () -> Unit,
    onShare: () -> Unit,
    // Null hides the chip entirely — quoting is currently scoped to kind-1 text notes only, see
    // EventCard's onQuote wiring.
    onQuote: (() -> Unit)? = null,
    // Null when the author has no Lightning address to zap; the chip still shows when the note
    // already received zaps, so their total is visible either way.
    onZap: (() -> Unit)? = null,
    // Sum of validated zap receipts for this note, in sats.
    zapSats: Long = 0,
    isReposted: Boolean = false,
    // The signed-in user has a counted zap on this note.
    isZapped: Boolean = false,
    onLikeLongPress: (() -> Unit)? = null,
    onReactionsClick: (() -> Unit)? = null,
    onRepostsClick: (() -> Unit)? = null,
    onZapsClick: (() -> Unit)? = null,
    eventKindLabel: String? = null
) {
    val idle = MaterialTheme.colorScheme.onSurfaceVariant
    // Write actions read slightly quieter when there's no signer (anonymous mode) — they still
    // respond to a tap (which explains why nothing can be published), so they aren't disabled.
    val writeIdle = idle.copy(alpha = if (canSign) 1f else 0.6f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ActionChip(
            icon = Icons.Outlined.ChatBubbleOutline,
            contentDescription = stringResource(R.string.event_reply),
            count = replyCount.toLong(),
            tint = idle,
            onClick = onReply
        )
        ActionChip(
            icon = if (isReposted) Icons.Filled.RepeatFilled else Icons.Outlined.RepeatOutlined,
            contentDescription = stringResource(R.string.event_repost_cd),
            count = repostCount.toLong(),
            tint = if (isReposted) UmbraTheme.colors.repost else writeIdle,
            onClick = onRepost,
            onCountClick = onRepostsClick,
            countClickLabel = R.string.engagers_open_reposts_cd
        )
        ActionChip(
            icon = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            contentDescription = stringResource(if (isLiked) R.string.liked_cd else R.string.event_like_cd),
            count = reactionCount.toLong(),
            tint = if (isLiked) UmbraTheme.colors.like else writeIdle,
            onClick = onLike,
            onLongClick = onLikeLongPress,
            longClickLabel = R.string.like_pick_reaction_label,
            onCountClick = onReactionsClick,
            countClickLabel = R.string.engagers_open_reactions_cd
        )
        if (onZap != null || zapSats > 0) {
            ActionChip(
                icon = if (isZapped) Icons.Filled.Bolt else Icons.Outlined.Bolt,
                contentDescription = stringResource(if (isZapped) R.string.zapped_cd else R.string.zap_cd),
                tint = UmbraTheme.colors.zap.copy(alpha = if (isZapped || (canSign && onZap != null)) 1f else 0.6f),
                count = zapSats,
                enabled = onZap != null,
                onClick = onZap ?: {},
                onCountClick = onZapsClick,
                countClickLabel = R.string.engagers_open_zaps_cd
            )
        }
        onQuote?.let { quoteAction ->
            ActionChip(
                icon = Icons.Rounded.FormatQuote,
                contentDescription = stringResource(R.string.event_quote_cd),
                tint = writeIdle,
                showCount = false,
                onClick = quoteAction
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        eventKindLabel?.let { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        ActionChip(
            icon = Icons.Outlined.IosShare,
            contentDescription = stringResource(R.string.event_share_cd),
            tint = idle,
            showCount = false,
            onClick = onShare
        )
    }
}

/**
 * One action: an 18dp icon with its count. Without [onCountClick] the whole chip is one target;
 * with it, the icon (40dp) does [onClick]/[onLongClick] and the count is a second 40dp-tall target.
 */
@Composable
private fun ActionChip(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    count: Long = 0,
    showCount: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    @StringRes longClickLabel: Int? = null,
    onCountClick: (() -> Unit)? = null,
    @StringRes countClickLabel: Int? = null,
) {
    val hasCount = showCount && count > 0
    val longLabel = longClickLabel?.let { stringResource(it) }
    val actionModifier = Modifier
        .clip(CircleShape)
        .combinedClickable(
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = longLabel
        )
    if (!hasCount || onCountClick == null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = actionModifier
                .defaultMinSize(minHeight = 40.dp, minWidth = 40.dp)
                .padding(horizontal = 8.dp)
        ) {
            Icon(imageVector = icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(18.dp))
            if (hasCount) ChipCount(count, tint, contentDescription)
        }
        return
    }
    val countLabel = countClickLabel?.let { stringResource(it, formatCount(count)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = actionModifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(imageVector = icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(18.dp))
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onCountClick)
                .semantics { if (countLabel != null) this.contentDescription = countLabel }
                .defaultMinSize(minHeight = 40.dp, minWidth = 24.dp)
                .padding(end = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            ChipCount(count, tint, contentDescription)
        }
    }
}

@Composable
private fun ChipCount(count: Long, tint: Color, label: String) {
    AnimatedContent(
        targetState = count,
        transitionSpec = { ContentTransform(EnterTransition.None, ExitTransition.None) },
        label = label
    ) { current ->
        Text(
            text = formatCount(current),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = tint
        )
    }
}

internal fun formatCount(count: Int): String = formatCount(count.toLong())

internal fun formatCount(count: Long): String = when {
    count >= 1_000_000 -> formatScaled(count, 1_000_000, "M")
    count >= 1_000 -> formatScaled(count, 1_000, "k")
    else -> count.toString()
}

private fun formatScaled(count: Long, unit: Long, suffix: String): String {
    val whole = count / unit
    val tenth = (count % unit) / (unit / 10)
    return if (whole < 10 && tenth > 0) "$whole.$tenth$suffix" else "$whole$suffix"
}
