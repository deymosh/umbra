package com.umbra.app.ui.relay

import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.SubcomposeAsyncImage
import com.umbra.app.R
import com.umbra.app.domain.nip77.SyncDirection
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.normalizeRelayUrl
import com.umbra.app.ui.common.resolve
import com.umbra.app.ui.components.ChipBadge
import com.umbra.app.ui.components.ErrorBanner
import com.umbra.app.ui.components.InfoIcon
import com.umbra.app.ui.components.InlineEmptyText
import com.umbra.app.ui.components.LoadingSpinner
import com.umbra.app.ui.components.SectionHeader
import com.umbra.app.ui.components.UmbraIcons
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.UmbraTopAppBarDefaults
import com.umbra.app.ui.components.privateKeyboardOptions
import com.umbra.app.ui.nav.AppNavigator
import com.umbra.app.ui.theme.MonoStyle
import com.umbra.app.ui.theme.UmbraTheme

/** The relay list: the user's own lists by role, then discovered relays. */
@Composable
fun RelayConfigScreen(
    navigator: AppNavigator,
    viewModel: RelayConfigViewModel
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RelayConfigContent(
        state = state,
        onBack = { navigator.back() },
        onOpenDetails = { relay -> navigator.openRelayDetails(relay.id) },
        onOpenSubscriptions = { navigator.openActiveSubscriptions() },
        onSyncDirectionChange = viewModel::setNegentropySyncDirection,
        onAddRelay = viewModel::addRelay,
        onRemove = { relay, role -> viewModel.setListed(relay, role, listed = false) },
        onUndo = viewModel::undoChange,
        onDiscoveredToggle = viewModel::setDiscoveredRelayEnabled,
        onPublish = viewModel::publishRelayLists,
        onDiscard = viewModel::discardChanges,
        onClearError = viewModel::clearError
    )
}

/** Stateless relay list, split out so it can be snapshotted. */
@Composable
internal fun RelayConfigContent(
    state: RelayConfigState,
    onBack: () -> Unit,
    onOpenDetails: (Relay) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onSyncDirectionChange: (SyncDirection) -> Unit,
    onAddRelay: (RelayRole, String) -> RelayAddError?,
    onRemove: (Relay, RelayRole) -> Unit,
    onUndo: (Relay, RelayRole) -> Unit,
    onDiscoveredToggle: (Relay, Boolean) -> Unit,
    onPublish: () -> Unit,
    onDiscard: () -> Unit,
    onClearError: () -> Unit,
    initialAddingTo: RelayRole? = null
) {
    val context = LocalContext.current
    // The one list whose inline add field is open; opening another closes it.
    var addingTo by rememberSaveable { mutableStateOf(initialAddingTo) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        UmbraTopAppBar(
            title = { Text(stringResource(R.string.relay_config_title)) },
            navigationIcon = { UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onBack) },
        )

        state.errorMessage?.let { message ->
            ErrorBanner(message = message.resolve(context), onDismiss = onClearError)
        }

        if (state.isAnonymousSession) {
            AnonymousRelayNotice()
        }

        // relayBuckets/relayConnectionStates/telemetrySnapshot are computed in
        // RelayConfigViewModel on Dispatchers.Default (see observeDerivedRelayState()), not here:
        // relayConnectionStates is an O(relays × issues) scan that made opening this screen lag.
        val relayBuckets = state.relayBuckets
        val connectionStates = state.relayConnectionStates
        val pendingChanges = relayBuckets.pendingChangeCount

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "sync", contentType = "card") {
                    NegentropySyncCard(direction = state.negentropySyncDirection, onDirectionChange = onSyncDirectionChange)
                }

                if (state.showRelayTelemetry) {
                    item(key = "telemetry", contentType = "card") {
                        RelayTelemetryCard(telemetry = state.telemetrySnapshot, onSubscriptionsClick = onOpenSubscriptions)
                    }
                }

                RelayRole.entries.forEach { role ->
                    val canAdd = !(state.isAnonymousSession && (role == RelayRole.INBOX || role == RelayRole.DM))
                    ownListSection(
                        role = role,
                        rows = relayBuckets.lists[role].orEmpty(),
                        connectionStates = connectionStates,
                        isAdding = addingTo == role,
                        onStartAdding = if (canAdd) { { addingTo = role } } else null,
                        onStopAdding = { addingTo = null },
                        onAdd = { url -> onAddRelay(role, url) },
                        onRemove = { relay -> onRemove(relay, role) },
                        onUndo = { relay -> onUndo(relay, role) },
                        onOpenDetails = onOpenDetails
                    )
                }

                listOf(
                    Triple("disc", R.string.relay_section_discovered, relayBuckets.discoveredConnected),
                    Triple("disc-other", R.string.relay_section_discovered_disconnected, relayBuckets.discoveredOther),
                    Triple("disc-disabled", R.string.relay_section_discovered_disabled, relayBuckets.discoveredDisabled)
                ).forEach { (keyPrefix, titleRes, relays) ->
                    if (relays.isEmpty()) return@forEach
                    item(key = "$keyPrefix-header", contentType = "header") {
                        val title = stringResource(titleRes, relays.size)
                        SectionHeader(
                            title = title,
                            infoContent = { InfoIcon(title = title, message = stringResource(R.string.relay_help_discovered_body)) }
                        )
                    }
                    items(relays, key = { "$keyPrefix-${it.id}" }, contentType = { "relay_card" }) { relay ->
                        RelayCard(
                            relay = relay,
                            relayConnectionState = connectionStates[normalizeRelayUrl(relay.url)] ?: RelayConnectionIndicatorState.CONNECTING,
                            onOpenDetails = { onOpenDetails(relay) }
                        ) {
                            DiscoveredRelaySwitch(
                                checked = relay.isEnabled,
                                enabled = !state.isAnonymousSession,
                                onToggle = { enabled -> onDiscoveredToggle(relay, enabled) }
                            )
                        }
                    }
                }
            }

            // List edits apply to Umbra's own traffic at once but reach other clients only once
            // published (signed by the signer app), so the bar says how many are waiting.
            // Fully qualified: the ColumnScope overload would otherwise be picked inside this Box.
            androidx.compose.animation.AnimatedVisibility(
                visible = pendingChanges > 0 || state.isPublishing,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                PendingChangesBar(
                    count = pendingChanges,
                    isPublishing = state.isPublishing,
                    onDiscard = onDiscard,
                    onPublish = onPublish
                )
            }
        }
    }
}

@Composable
private fun AnonymousRelayNotice() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            tint = UmbraTheme.colors.caution,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.relay_anonymous_inbox_dm_disabled),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@StringRes
internal fun RelayRole.sectionTitle(): Int = when (this) {
    RelayRole.OUTBOX -> R.string.relay_section_outbox
    RelayRole.INBOX -> R.string.relay_section_inbox
    RelayRole.DM -> R.string.relay_section_dm
    RelayRole.SEARCH -> R.string.relay_section_search
    RelayRole.INDEX -> R.string.relay_section_index
    RelayRole.PRIVATE -> R.string.relay_section_private
}

@StringRes
private fun RelayRole.sectionEmpty(): Int = when (this) {
    RelayRole.OUTBOX -> R.string.relay_section_outbox_empty
    RelayRole.INBOX -> R.string.relay_section_inbox_empty
    RelayRole.DM -> R.string.relay_section_dm_empty
    RelayRole.SEARCH -> R.string.relay_section_search_empty
    RelayRole.INDEX -> R.string.relay_section_index_empty
    RelayRole.PRIVATE -> R.string.relay_section_private_empty
}

@StringRes
private fun RelayRole.sectionHelp(): Int = when (this) {
    RelayRole.OUTBOX -> R.string.relay_help_outbox_body
    RelayRole.INBOX -> R.string.relay_help_inbox_body
    RelayRole.DM -> R.string.relay_help_dm_body
    RelayRole.SEARCH -> R.string.relay_help_search_body
    RelayRole.INDEX -> R.string.relay_help_index_body
    RelayRole.PRIVATE -> R.string.relay_help_private_body
}

/**
 * One of the user's lists: header with an add action that opens an inline URL field, then the
 * relays on it. A relay taken off the list stays here, marked removed, until the list is published.
 */
private fun LazyListScope.ownListSection(
    role: RelayRole,
    rows: List<RelayListRow>,
    connectionStates: Map<String, RelayConnectionIndicatorState>,
    isAdding: Boolean,
    // Null when this session can't use the list (anonymous: no inbox or DM relays).
    onStartAdding: (() -> Unit)?,
    onStopAdding: () -> Unit,
    onAdd: (String) -> RelayAddError?,
    onRemove: (Relay) -> Unit,
    onUndo: (Relay) -> Unit,
    onOpenDetails: (Relay) -> Unit
) {
    val keyPrefix = role.name.lowercase()
    item(key = "$keyPrefix-header", contentType = "header") {
        val title = stringResource(role.sectionTitle())
        SectionHeader(
            title = title,
            actionLabel = if (!isAdding && onStartAdding != null) stringResource(R.string.add_relay) else null,
            onAction = onStartAdding,
            infoContent = { InfoIcon(title = title, message = stringResource(role.sectionHelp())) }
        )
    }
    if (isAdding) {
        item(key = "$keyPrefix-add", contentType = "add_field") {
            InlineAddRelayField(onAdd = onAdd, onClose = onStopAdding)
        }
    }
    if (rows.isEmpty()) {
        if (!isAdding) {
            item(key = "$keyPrefix-empty", contentType = "empty") { InlineEmptyText(stringResource(role.sectionEmpty())) }
        }
        return
    }
    items(rows, key = { "$keyPrefix-${it.relay.id}" }, contentType = { "relay_card" }) { row ->
        val relay = row.relay
        RelayCard(
            relay = relay,
            relayConnectionState = connectionStates[normalizeRelayUrl(relay.url)] ?: RelayConnectionIndicatorState.CONNECTING,
            onOpenDetails = { onOpenDetails(relay) },
            change = row.change
        ) {
            if (row.change == RelayListChange.REMOVED) {
                TextButton(onClick = { onUndo(relay) }) { Text(stringResource(R.string.relay_undo)) }
            } else {
                IconButton(onClick = { onRemove(relay) }) {
                    Icon(
                        imageVector = Icons.Outlined.RemoveCircleOutline,
                        contentDescription = stringResource(R.string.relay_remove_from_list_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * The URL field a list's "Add relay" opens in place: typed, checked, added to that list. Errors
 * show under the field; a successful add closes it.
 */
@Composable
internal fun InlineAddRelayField(
    onAdd: (String) -> RelayAddError?,
    onClose: () -> Unit,
    initialText: String = "",
    initialError: RelayAddError? = null
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    var error by remember { mutableStateOf(initialError) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    fun submit() {
        val problem = onAdd(text)
        error = problem
        if (problem == null) {
            text = ""
            onClose()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    error = null
                },
                singleLine = true,
                textStyle = MonoStyle.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize),
                placeholder = { Text("wss://", style = MonoStyle) },
                isError = error != null,
                keyboardOptions = privateKeyboardOptions(
                    KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
            )
            TextButton(onClick = { submit() }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.relay_add_action))
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.cancel),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        error?.let { problem ->
            Text(
                text = stringResource(problem.message()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 4.dp, top = 6.dp, end = 8.dp)
            )
        }
    }
}

@StringRes
private fun RelayAddError.message(): Int = when (this) {
    RelayAddError.INVALID_URL -> R.string.relay_invalid_url
    RelayAddError.DM_NEEDS_ENCRYPTED_TRANSPORT -> R.string.relay_dm_wss_required
    RelayAddError.ALREADY_LISTED -> R.string.relay_already_listed
    RelayAddError.NOT_ALLOWED_ANONYMOUS -> R.string.relay_anonymous_inbox_dm_disabled
}

/** "N changes · Discard · Publish", floating above the list while edits wait to be published. */
@Composable
internal fun PendingChangesBar(
    count: Int,
    isPublishing: Boolean,
    onDiscard: () -> Unit,
    onPublish: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = pluralStringResource(R.plurals.relay_pending_changes, count, count),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDiscard, enabled = !isPublishing) {
                Text(stringResource(R.string.relay_discard_action))
            }
            Button(
                onClick = onPublish,
                enabled = !isPublishing,
                colors = ButtonDefaults.buttonColors(containerColor = UmbraTheme.colors.corona)
            ) {
                if (isPublishing) {
                    LoadingSpinner(size = 16.dp, strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.relay_publish_action))
            }
        }
    }
}

/**
 * A discovered relay's on/off switch. The confirmed value only arrives after the Room write
 * round-trips through the derived-state recompute, so the switch flips optimistically and resyncs
 * if the confirmed value disagrees (write failure, or an external change).
 */
@Composable
private fun DiscoveredRelaySwitch(checked: Boolean, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    var optimisticChecked by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) { optimisticChecked = checked }
    Switch(
        checked = optimisticChecked,
        enabled = enabled,
        onCheckedChange = { newValue ->
            optimisticChecked = newValue
            onToggle(newValue)
        }
    )
}

/**
 * User-owned NIP-77 sync direction control — unlike [RelayTelemetryCard], NOT dev-flag gated,
 * since this is a real setting the user can act on, not diagnostics. Persisted via
 * [com.umbra.app.domain.preferences.SyncPreferences] (see [RelayConfigViewModel.setNegentropySyncDirection]).
 * [SingleChoiceSegmentedButtonRow]/[SegmentedButton] is the first use of this Material3 primitive
 * in the codebase — there's no existing 3-way exclusive-choice pattern to reuse; `FilterChip`
 * elsewhere in this screen is a read-only display chip, not a selection control.
 */
@Composable
internal fun NegentropySyncCard(direction: SyncDirection, onDirectionChange: (SyncDirection) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.relay_sync_direction_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.relay_sync_direction_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val options = listOf(
            SyncDirection.DOWNLOAD_ONLY to stringResource(R.string.relay_sync_direction_download_only),
            SyncDirection.UPLOAD_ONLY to stringResource(R.string.relay_sync_direction_upload_only),
            SyncDirection.BOTH to stringResource(R.string.relay_sync_direction_both)
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = direction == value,
                    onClick = { onDirectionChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = {}
                ) {
                    Text(label)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelayTelemetryCard(telemetry: RelayTelemetrySnapshot, onSubscriptionsClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.relay_telemetry_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(
                R.string.relay_telemetry_summary,
                telemetry.connectedNow,
                telemetry.active,
                telemetry.configured
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ChipBadge(
                text = stringResource(R.string.relay_telemetry_subscriptions, telemetry.liveSubscriptions),
                onClick = onSubscriptionsClick
            )
            ChipBadge(text = stringResource(R.string.relay_telemetry_events, telemetry.totalReceivedEvents))
            ChipBadge(text = stringResource(R.string.relay_telemetry_issues, telemetry.nonConnectedIssues))
        }
    }
}

/**
 * One relay row: icon with connection dot, name, URL, and a status line when the relay is blocked
 * or has an unpublished change. [trailing] holds the row's control (remove/undo for the user's own
 * lists, the on/off switch for a discovered relay). A row marked removed is dimmed.
 */
@Composable
internal fun RelayCard(
    relay: Relay,
    relayConnectionState: RelayConnectionIndicatorState,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
    change: RelayListChange? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val relayInfo = relay.relayInfo
    val isBlocked = relayConnectionState == RelayConnectionIndicatorState.BLOCKED
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(color = MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onOpenDetails)
            .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .alpha(if (change == RelayListChange.REMOVED) 0.55f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RelayIcon(
                // A blocked relay's icon may live on the relay's own host; it isn't fetched.
                iconUrl = relayInfo?.icon?.takeUnless { isBlocked },
                relayConnectionState = relayConnectionState,
                isOnion = relay.isOnion || relay.url.contains(".onion")
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = relayDisplayName(relay, relayInfo),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatRelayUrl(relay.url),
                    style = MonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val status = when {
                    change == RelayListChange.ADDED -> R.string.relay_change_added to UmbraTheme.colors.caution
                    change == RelayListChange.REMOVED -> R.string.relay_change_removed to UmbraTheme.colors.caution
                    isBlocked -> R.string.relay_blocked_label to MaterialTheme.colorScheme.error
                    else -> null
                }
                status?.let { (label, color) ->
                    Text(
                        text = stringResource(label),
                        style = MaterialTheme.typography.labelMedium,
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        trailing()
    }
}

@Composable
private fun RelayIconFallback(isOnion: Boolean = false) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
        Icon(
            // Onion relays are reached inside the Tor network itself, so they get the onion.
            imageVector = if (isOnion) UmbraIcons.Onion else Icons.Default.Language,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun RelayIcon(
    iconUrl: String?,
    relayConnectionState: RelayConnectionIndicatorState? = null,
    isOnion: Boolean = false
) {
    Box(modifier = Modifier.size(38.dp)) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHighest
        ) {
            if (!iconUrl.isNullOrBlank()) {
                // A relay-declared icon URL can still fail to load (slow/unreachable over Tor,
                // 404, etc) — plain AsyncImage renders nothing in that case, leaving a blank
                // box. SubcomposeAsyncImage lets loading/error states fall back to the same
                // globe placeholder used when there's no icon URL at all.
                SubcomposeAsyncImage(
                    model = iconUrl,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.small),
                    loading = { RelayIconFallback(isOnion) },
                    error = { RelayIconFallback(isOnion) }
                )
            } else {
                RelayIconFallback(isOnion)
            }
        }

        if (relayConnectionState != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(
                        when (relayConnectionState) {
                            RelayConnectionIndicatorState.CONNECTED -> UmbraTheme.colors.secure
                            RelayConnectionIndicatorState.CONNECTING -> UmbraTheme.colors.caution
                            RelayConnectionIndicatorState.FAILED -> MaterialTheme.colorScheme.error
                            RelayConnectionIndicatorState.DISABLED -> MaterialTheme.colorScheme.outline
                            RelayConnectionIndicatorState.BLOCKED -> MaterialTheme.colorScheme.error
                        }
                    )
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = CircleShape
                    )
            )
        }
    }
}
