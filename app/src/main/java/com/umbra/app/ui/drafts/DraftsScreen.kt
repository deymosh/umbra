package com.umbra.app.ui.drafts

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.umbra.app.R
import com.umbra.app.ui.components.EmptyState
import com.umbra.app.ui.components.SettingsGroup
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.UmbraTopAppBarDefaults

@Composable
fun DraftsScreen(
    viewModel: DraftsViewModel,
    onNavigateBack: () -> Unit,
    onOpenDraft: (String) -> Unit,
    onAddPrivateRelay: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DraftsContent(
        state = state,
        onNavigateBack = onNavigateBack,
        onOpenDraft = onOpenDraft,
        onDeleteDraft = viewModel::delete,
        onAddPrivateRelay = onAddPrivateRelay,
        onSyncNow = viewModel::syncNow
    )
}

/** The account's drafts, newest first, under a notice about where they are kept when it matters. */
@Composable
internal fun DraftsContent(
    state: DraftsState,
    onNavigateBack: () -> Unit,
    onOpenDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onAddPrivateRelay: () -> Unit,
    onSyncNow: () -> Unit
) {
    Scaffold(
        topBar = {
            UmbraTopAppBar(
                title = { Text(stringResource(R.string.drafts_title)) },
                navigationIcon = { UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onNavigateBack) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item(key = "notice") {
                DraftSyncNotice(
                    privateRelaysConfigured = state.privateRelaysConfigured,
                    waitingCount = state.waitingCount,
                    isSyncing = state.isSyncing,
                    syncFailed = state.syncFailed,
                    onAddPrivateRelay = onAddPrivateRelay,
                    onSyncNow = onSyncNow
                )
            }
            if (state.drafts.isEmpty() && !state.isLoading) {
                item(key = "empty") {
                    EmptyState(
                        title = stringResource(R.string.drafts_empty_title),
                        message = stringResource(R.string.drafts_empty_message),
                        modifier = Modifier.padding(top = 96.dp)
                    )
                }
            } else if (state.drafts.isNotEmpty()) {
                item(key = "drafts") {
                    SettingsGroup {
                        state.drafts.forEachIndexed { index, draft ->
                            DraftRow(
                                draft = draft,
                                showUnsynced = state.privateRelaysConfigured,
                                onOpen = { onOpenDraft(draft.id) },
                                onDelete = { onDeleteDraft(draft.id) }
                            )
                            if (index < state.drafts.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
