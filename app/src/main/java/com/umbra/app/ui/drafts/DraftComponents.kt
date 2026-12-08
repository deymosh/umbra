package com.umbra.app.ui.drafts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.umbra.app.R
import com.umbra.app.domain.nip37.Draft
import com.umbra.app.ui.components.ConfirmDialog
import com.umbra.app.ui.components.LoadingSpinner
import com.umbra.app.ui.components.TimeFormatter

private val WHITESPACE_RUN = Regex("\\s+")

/**
 * One draft as a row: the start of its text, then whether it is a reply, when it was last edited
 * and, when it is waiting to sync, a quiet "Not synced". Tapping opens it; the trailing button
 * deletes it after a confirmation.
 */
@Composable
internal fun DraftRow(
    draft: Draft,
    showUnsynced: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.drafts_delete_title),
            message = stringResource(R.string.drafts_delete_message),
            confirmLabel = stringResource(R.string.drafts_delete_confirm),
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
            isDestructive = true
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = draft.content.trim().replace(WHITESPACE_RUN, " "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            DraftMetaLine(draft = draft, showUnsynced = showUnsynced)
        }
        IconButton(onClick = { confirmDelete = true }) {
            Icon(
                Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(R.string.drafts_delete_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DraftMetaLine(draft: Draft, showUnsynced: Boolean) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (draft.replyToEventId != null) {
            Icon(Icons.AutoMirrored.Outlined.Reply, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Text(stringResource(R.string.drafts_reply_label), style = MaterialTheme.typography.labelMedium, color = color)
            Text("·", style = MaterialTheme.typography.labelMedium, color = color)
        }
        Text(
            TimeFormatter.formatCompactRelativeTime(draft.updatedAt / 1000),
            style = MaterialTheme.typography.labelMedium,
            color = color
        )
        if (showUnsynced && draft.dirty) {
            Text("·", style = MaterialTheme.typography.labelMedium, color = color)
            Text(stringResource(R.string.drafts_not_synced), style = MaterialTheme.typography.labelMedium, color = color)
        }
    }
}

/**
 * Where the drafts are kept, shown above the list only when it needs the user: no private relay
 * (drafts stay on this device), or drafts waiting for a sync the signer must approve.
 */
@Composable
internal fun DraftSyncNotice(
    privateRelaysConfigured: Boolean,
    waitingCount: Int,
    isSyncing: Boolean,
    syncFailed: Boolean,
    onAddPrivateRelay: () -> Unit,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        !privateRelaysConfigured -> NoticeRow(
            icon = Icons.Outlined.PhoneAndroid,
            text = stringResource(R.string.drafts_local_only),
            modifier = modifier
        ) {
            TextButton(onClick = onAddPrivateRelay) { Text(stringResource(R.string.drafts_add_private_relay)) }
        }
        waitingCount > 0 || syncFailed -> NoticeRow(
            icon = Icons.Outlined.CloudOff,
            text = if (syncFailed) {
                stringResource(R.string.drafts_sync_failed)
            } else {
                pluralStringResource(R.plurals.drafts_waiting, waitingCount, waitingCount)
            },
            modifier = modifier
        ) {
            if (isSyncing) {
                LoadingSpinner(size = 20.dp, modifier = Modifier.padding(horizontal = 20.dp))
            } else {
                TextButton(onClick = onSyncNow) { Text(stringResource(R.string.drafts_sync_now)) }
            }
        }
    }
}

@Composable
private fun NoticeRow(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        action()
    }
}
