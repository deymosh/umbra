package com.umbra.app.ui.moderation

import com.umbra.app.ui.components.privateKeyboardOptions
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.umbra.app.R
import com.umbra.app.domain.nip56.ReportTarget
import com.umbra.app.domain.nip56.ReportType

/** The NIP-56 report sheet for [target]: pick a type, optionally say why, send. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportSheet(
    target: ReportTarget,
    onSend: (ReportType, String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) }
    ) {
        ReportContent(target = target, onSend = onSend, onCancel = onDismiss)
    }
}

@Composable
internal fun ReportContent(
    target: ReportTarget,
    onSend: (ReportType, String) -> Unit,
    onCancel: () -> Unit,
    initialType: ReportType? = null
) {
    var selected by rememberSaveable(target) { mutableStateOf(initialType) }
    var details by rememberSaveable(target) { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp)
    ) {
        Text(
            stringResource(if (target is ReportTarget.Profile) R.string.report_title_profile else R.string.report_title_note),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
        Text(
            stringResource(R.string.report_public_notice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp)
        )
        Column(Modifier.selectableGroup()) {
            target.types.forEach { type ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected == type, role = Role.RadioButton, onClick = { selected = type })
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RadioButton(selected = selected == type, onClick = null, modifier = Modifier.padding(12.dp))
                    Text(
                        stringResource(type.labelRes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        OutlinedTextField(
            keyboardOptions = privateKeyboardOptions(),
            value = details,
            onValueChange = { details = it.take(MAX_DETAILS) },
            label = { Text(stringResource(R.string.report_details_label)) },
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = { selected?.let { onSend(it, details) } },
                enabled = selected != null
            ) {
                Text(stringResource(R.string.report_send))
            }
        }
    }
}

@get:StringRes
private val ReportType.labelRes: Int
    get() = when (this) {
        ReportType.SPAM -> R.string.report_type_spam
        ReportType.IMPERSONATION -> R.string.report_type_impersonation
        ReportType.NUDITY -> R.string.report_type_nudity
        ReportType.PROFANITY -> R.string.report_type_profanity
        ReportType.ILLEGAL -> R.string.report_type_illegal
        ReportType.MALWARE -> R.string.report_type_malware
        ReportType.OTHER -> R.string.report_type_other
    }

private const val MAX_DETAILS = 500
