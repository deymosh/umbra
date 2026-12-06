package com.umbra.app.ui.feed

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.umbra.app.R

@Composable
internal fun FeedTitle.label(): String = when (this) {
    is FeedTitle.Named -> name
    is FeedTitle.Hashtag -> stringResource(R.string.feed_source_hashtag, tag)
    is FeedTitle.Filters -> pluralStringResource(R.plurals.feed_source_filters, count, count)
    FeedTitle.Everyone -> stringResource(R.string.feed_source_everyone)
    FeedTitle.MissingList -> stringResource(R.string.feed_source_missing_list)
}

/**
 * Home's title: the feed being shown, opening the switcher when there's something to switch to.
 * [onLongClick] is the opt-in panic wipe, kept on the title spot where it has always been.
 */
@Composable
internal fun FeedSourceTitle(
    state: FeedSwitcherState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null
) {
    val title = state.title.label()
    val switchLabel = stringResource(R.string.feed_source_switch_cd, title)
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                enabled = state.canSwitch || onLongClick != null,
                role = Role.Button,
                onClick = { if (state.canSwitch) onClick() },
                onLongClick = onLongClick
            )
            .semantics { if (state.canSwitch) contentDescription = switchLabel }
            .heightIn(min = 40.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (state.canSwitch) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedSourceSheet(
    state: FeedSwitcherState,
    onSelectFilter: (String) -> Unit,
    onSelectFollowSet: (String) -> Unit,
    onSelectHashtag: (String) -> Unit,
    onOpenRelay: (String) -> Unit,
    onEditFeeds: () -> Unit,
    onDismissRequest: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
    ) {
        FeedSourceSheetContent(
            state = state,
            onSelectFilter = { onSelectFilter(it); onDismissRequest() },
            onSelectFollowSet = { onSelectFollowSet(it); onDismissRequest() },
            onSelectHashtag = { onSelectHashtag(it); onDismissRequest() },
            onOpenRelay = { onDismissRequest(); onOpenRelay(it) },
            onEditFeeds = { onDismissRequest(); onEditFeeds() }
        )
    }
}

/**
 * The switcher's rows: saved filters, follow sets, followed hashtags, favourite relays (each
 * opens its relay page), then a way to edit filters.
 */
@Composable
internal fun FeedSourceSheetContent(
    state: FeedSwitcherState,
    onSelectFilter: (String) -> Unit,
    onSelectFollowSet: (String) -> Unit,
    onSelectHashtag: (String) -> Unit,
    onEditFeeds: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenRelay: (String) -> Unit = {}
) {
    LazyColumn(modifier = modifier.fillMaxWidth()) {
        sourceSection(R.string.feed_source_section_feeds, state.filters, { if (it.scoped) Icons.Outlined.People else Icons.Outlined.Public }) {
            onSelectFilter(it.id)
        }
        sourceSection(R.string.feed_source_section_lists, state.followSets, { Icons.Outlined.Groups }) { onSelectFollowSet(it.id) }
        sourceSection(R.string.feed_source_section_hashtags, state.hashtags, { Icons.Outlined.Tag }, isHashtag = true) {
            onSelectHashtag(it.id)
        }
        sourceSection(R.string.feed_source_section_relays, state.relays, { Icons.Outlined.Hub }) { onOpenRelay(it.id) }
        item(key = "edit") {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            SourceRow(
                icon = Icons.Outlined.Tune,
                label = stringResource(R.string.feed_source_edit),
                selected = false,
                onClick = onEditFeeds,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
    }
}

private fun LazyListScope.sourceSection(
    @StringRes titleRes: Int,
    choices: List<FeedChoice>,
    icon: (FeedChoice) -> ImageVector,
    isHashtag: Boolean = false,
    onClick: (FeedChoice) -> Unit
) {
    if (choices.isEmpty()) return
    item(key = "header-$titleRes") {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp)
        )
    }
    items(choices, key = { "$titleRes-${it.id}" }) { choice ->
        val label = if (isHashtag) {
            stringResource(R.string.feed_source_hashtag, choice.label)
        } else {
            choice.label
        }
        SourceRow(icon = icon(choice), label = label, selected = choice.selected, onClick = { onClick(choice) })
    }
}

@Composable
private fun SourceRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = stringResource(R.string.feed_source_selected_cd),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
