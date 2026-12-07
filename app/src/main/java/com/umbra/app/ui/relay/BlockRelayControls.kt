package com.umbra.app.ui.relay

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.umbra.app.R
import com.umbra.app.ui.components.ConfirmDialog

/** Says so when a block or unblock didn't go through, so the tap doesn't look ignored. */
@Composable
internal fun BlockedRelaysFailureToast(viewModel: BlockedRelaysViewModel) {
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.updateFailed.collect {
            Toast.makeText(context, context.getString(R.string.relay_block_update_failed), Toast.LENGTH_SHORT).show()
        }
    }
}

/** Top-bar action that asks to block the relay (NIP-51 kind 10006). */
@Composable
internal fun BlockRelayButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Outlined.Block,
            contentDescription = stringResource(R.string.relay_block_cd),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Asks before blocking [relayName]: a block closes the connection at once and holds everywhere, so
 * it is never one stray tap. Lifting a block needs no confirmation.
 */
@Composable
internal fun BlockRelayConfirmDialog(relayName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.relay_block_confirm_title, relayName),
        message = stringResource(R.string.relay_block_confirm_message),
        confirmLabel = stringResource(R.string.relay_block_confirm_action),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        isDestructive = true
    )
}
