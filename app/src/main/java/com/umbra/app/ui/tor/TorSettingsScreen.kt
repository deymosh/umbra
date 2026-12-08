package com.umbra.app.ui.tor

import com.umbra.app.ui.components.privateKeyboardOptions
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.umbra.app.R
import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.ui.components.ExternalUrlWarningDialog
import com.umbra.app.ui.components.MenuItemRow
import com.umbra.app.ui.components.PendingChangesBar
import com.umbra.app.ui.components.SettingsGroup
import com.umbra.app.ui.components.UmbraIcons
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.UmbraTopAppBarDefaults
import com.umbra.app.ui.components.launchExternalUrl
import com.umbra.app.ui.networkusage.formatBytesShort
import com.umbra.app.ui.theme.MonoStyle
import com.umbra.app.ui.theme.UmbraTheme

private const val GET_BRIDGES_URL = "https://bridges.torproject.org/options"

@Composable
fun TorSettingsScreen(
    onBack: () -> Unit,
    onOpenCircuits: () -> Unit,
    viewModel: TorSettingsViewModel
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.message.collect { Toast.makeText(context, context.getString(it), Toast.LENGTH_SHORT).show() }
    }
    pendingExternalUrl?.let { url ->
        ExternalUrlWarningDialog(
            url = url,
            onConfirm = {
                launchExternalUrl(context, url)
                pendingExternalUrl = null
            },
            onDismiss = { pendingExternalUrl = null }
        )
    }
    var countryPicker by remember { mutableStateOf<CountryField?>(null) }
    countryPicker?.let { field ->
        CountryPickerDialog(
            title = stringResource(field.titleRes),
            selected = field.read(state.draft),
            onDone = { codes ->
                viewModel.edit { field.write(it, codes) }
                countryPicker = null
            },
            onDismiss = { countryPicker = null }
        )
    }
    TorSettingsContent(
        state = state,
        customBridgesField = viewModel.customBridgesField,
        onBack = onBack,
        onSelectSource = viewModel::selectSource,
        onEdit = viewModel::edit,
        onPickCountries = { countryPicker = it },
        onGetBridges = { pendingExternalUrl = GET_BRIDGES_URL },
        onOpenCircuits = onOpenCircuits,
        onNewIdentity = viewModel::newIdentity,
        onDiscard = viewModel::discard,
        onApply = viewModel::apply
    )
}

/** The two country lists the Relays group edits, each through the same picker. */
enum class CountryField(val titleRes: Int) {
    EXCLUDED(R.string.tor_excluded_countries),
    EXIT(R.string.tor_exit_countries);

    fun read(settings: TorSettings): Set<String> =
        if (this == EXCLUDED) settings.excludedCountries else settings.exitCountries

    fun write(settings: TorSettings, codes: Set<String>): TorSettings =
        if (this == EXCLUDED) settings.copy(excludedCountries = codes) else settings.copy(exitCountries = codes)
}

@Composable
fun TorSettingsContent(
    state: TorSettingsUiState,
    customBridgesField: TextFieldState,
    onBack: () -> Unit,
    onSelectSource: (TorSource) -> Unit,
    onEdit: ((TorSettings) -> TorSettings) -> Unit,
    onPickCountries: (CountryField) -> Unit,
    onGetBridges: () -> Unit,
    onOpenCircuits: () -> Unit,
    onNewIdentity: () -> Unit,
    onDiscard: () -> Unit,
    onApply: () -> Unit
) {
    val draft = state.draft
    val embedded = state.source == TorSource.EMBEDDED
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(Modifier.fillMaxSize()) {
            UmbraTopAppBar(
                title = { Text(stringResource(R.string.tor_settings_title)) },
                navigationIcon = { UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onBack) }
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = if (state.pendingChanges > 0) 112.dp else 32.dp)
            ) {
                item {
                    SettingsGroup {
                        TorStatusRow(state)
                        if (embedded) {
                            MenuItemRow(
                                icon = Icons.Outlined.Route,
                                title = stringResource(R.string.tor_circuits_title),
                                subtitle = state.snapshot?.let {
                                    pluralStringResource(R.plurals.tor_circuits_count, it.circuits.size, it.circuits.size)
                                } ?: stringResource(R.string.tor_circuits_unavailable),
                                onClick = onOpenCircuits
                            )
                            MenuItemRow(
                                icon = Icons.Outlined.Autorenew,
                                title = stringResource(R.string.tor_new_identity),
                                subtitle = stringResource(R.string.tor_new_identity_subtitle),
                                onClick = onNewIdentity,
                                showDivider = false
                            )
                        }
                    }
                }

                item {
                    SettingsGroup(title = stringResource(R.string.tor_group_client)) {
                        TorSource.entries.forEach { source ->
                            ChoiceRow(
                                title = stringResource(source.labelRes()),
                                subtitle = null,
                                selected = state.source == source,
                                onClick = { onSelectSource(source) }
                            )
                        }
                        GroupNote(stringResource(if (embedded) R.string.settings_tor_explainer else R.string.tor_orbot_note))
                    }
                }

                if (embedded) {
                    item {
                        SettingsGroup(title = stringResource(R.string.tor_group_bridges)) {
                            GroupNote(stringResource(R.string.tor_bridges_explainer))
                            BridgeMode.entries.forEach { mode ->
                                ChoiceRow(
                                    title = stringResource(mode.labelRes()),
                                    subtitle = stringResource(mode.subtitleRes()),
                                    selected = draft.bridgeMode == mode,
                                    onClick = { onEdit { it.copy(bridgeMode = mode) } }
                                )
                            }
                            if (draft.bridgeMode == BridgeMode.CUSTOM) {
                                CustomBridgesField(state, customBridgesField, onGetBridges)
                            }
                        }
                    }

                    item {
                        SettingsGroup(title = stringResource(R.string.tor_group_relays)) {
                            MenuItemRow(
                                icon = Icons.Outlined.Block,
                                title = stringResource(R.string.tor_excluded_countries),
                                subtitle = countrySummary(draft.excludedCountries, R.string.tor_excluded_countries_none),
                                onClick = { onPickCountries(CountryField.EXCLUDED) }
                            )
                            MenuItemRow(
                                icon = Icons.Outlined.Public,
                                title = stringResource(R.string.tor_exit_countries),
                                subtitle = countrySummary(draft.exitCountries, R.string.tor_exit_countries_any),
                                onClick = { onPickCountries(CountryField.EXIT) }
                            )
                            SwitchRow(
                                icon = Icons.Outlined.Lock,
                                title = stringResource(R.string.tor_strict_nodes),
                                subtitle = stringResource(R.string.tor_strict_nodes_subtitle),
                                checked = draft.strictNodes,
                                onCheckedChange = { checked -> onEdit { it.copy(strictNodes = checked) } },
                                showDivider = false
                            )
                        }
                    }

                    item {
                        SettingsGroup(title = stringResource(R.string.tor_group_network)) {
                            SwitchRow(
                                icon = Icons.Outlined.Shield,
                                title = stringResource(R.string.tor_firewall_ports),
                                subtitle = stringResource(R.string.tor_firewall_ports_subtitle),
                                checked = draft.firewallPortsOnly,
                                onCheckedChange = { checked -> onEdit { it.copy(firewallPortsOnly = checked) } }
                            )
                            SwitchRow(
                                icon = Icons.Outlined.Language,
                                title = stringResource(R.string.tor_ipv6),
                                subtitle = stringResource(R.string.tor_ipv6_subtitle),
                                checked = draft.useIpv6,
                                onCheckedChange = { checked -> onEdit { it.copy(useIpv6 = checked) } }
                            )
                            SwitchRow(
                                icon = Icons.Outlined.BatterySaver,
                                title = stringResource(R.string.tor_reduced_padding),
                                subtitle = stringResource(R.string.tor_reduced_padding_subtitle),
                                checked = draft.reducedPadding,
                                onCheckedChange = { checked -> onEdit { it.copy(reducedPadding = checked) } }
                            )
                            SwitchRow(
                                icon = Icons.Outlined.AccountTree,
                                title = stringResource(R.string.tor_isolate),
                                subtitle = stringResource(R.string.tor_isolate_subtitle),
                                checked = draft.isolateDestinations,
                                onCheckedChange = { checked -> onEdit { it.copy(isolateDestinations = checked) } },
                                showDivider = false
                            )
                        }
                    }
                }
            }
        }

        if (state.pendingChanges > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp)
            ) {
                PendingChangesBar(
                    count = state.pendingChanges,
                    isPublishing = false,
                    onDiscard = onDiscard,
                    onPublish = { if (state.canApply) onApply() },
                    actionLabel = stringResource(R.string.tor_apply_action)
                )
            }
        }
    }
}

/** Where Tor stands right now: connected (and how), version and traffic. */
@Composable
private fun TorStatusRow(state: TorSettingsUiState) {
    val connected = state.torState is TorState.Connected
    val title = when {
        connected && state.connectedBridgeMode != BridgeMode.OFF ->
            stringResource(R.string.tor_status_connected_bridge, stringResource(state.connectedBridgeMode.connectedLabelRes()))
        connected -> stringResource(R.string.tor_status_connected)
        state.torState is TorState.Checking || state.torState is TorState.Starting -> stringResource(R.string.tor_status_connecting)
        else -> stringResource(R.string.tor_status_not_connected)
    }
    val snapshot = state.snapshot
    val detail = snapshot?.let {
        val read = formatBytesShort(it.bytesRead)
        val written = formatBytesShort(it.bytesWritten)
        it.version?.let { version -> stringResource(R.string.tor_status_version_traffic, version, read, written) }
            ?: stringResource(R.string.tor_status_traffic, read, written)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = UmbraIcons.Onion,
            contentDescription = null,
            tint = when {
                connected -> UmbraTheme.colors.secure
                state.torState is TorState.Starting || state.torState is TorState.Checking -> UmbraTheme.colors.caution
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(24.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CustomBridgesField(
    state: TorSettingsUiState,
    field: TextFieldState,
    onGetBridges: () -> Unit
) {
    val parsed = state.parsedCustomBridges
    val error = when {
        parsed.invalid.isNotEmpty() ->
            pluralStringResource(R.plurals.tor_custom_bridges_invalid, parsed.invalid.size, parsed.invalid.size)
        parsed.valid.isEmpty() -> stringResource(R.string.tor_custom_bridges_empty)
        else -> null
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
    ) {
        OutlinedTextField(
            keyboardOptions = privateKeyboardOptions(),
            state = field,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MonoStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
            label = { Text(stringResource(R.string.tor_custom_bridges_label)) },
            placeholder = { Text(stringResource(R.string.tor_custom_bridges_placeholder), style = MonoStyle) },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
            isError = parsed.invalid.isNotEmpty(),
            supportingText = error?.let { message -> { Text(message) } }
        )
        TextButton(onClick = onGetBridges, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.tor_get_bridges))
        }
    }
}

/** A radio row: the whole row selects, as a settings choice should. */
@Composable
private fun ChoiceRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDivider: Boolean = true
) = MenuItemRow(
    icon = icon,
    title = title,
    subtitle = subtitle,
    onClick = { onCheckedChange(!checked) },
    showDivider = showDivider,
    trailing = { Switch(checked = checked, onCheckedChange = null) }
)

@Composable
private fun GroupNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    )
}

@Composable
private fun countrySummary(codes: Set<String>, emptyRes: Int): String =
    if (codes.isEmpty()) stringResource(emptyRes) else codes.sorted().joinToString(", ") { countryName(it) }

internal fun TorSource.labelRes(): Int = when (this) {
    TorSource.EMBEDDED -> R.string.settings_tor_option_embedded
    TorSource.ORBOT -> R.string.settings_tor_option_orbot
}

internal fun BridgeMode.labelRes(): Int = when (this) {
    BridgeMode.OFF -> R.string.tor_bridge_mode_off
    BridgeMode.SNOWFLAKE -> R.string.tor_bridge_mode_snowflake
    BridgeMode.OBFS4 -> R.string.tor_bridge_mode_obfs4
    BridgeMode.MEEK -> R.string.tor_bridge_mode_meek
    BridgeMode.CUSTOM -> R.string.tor_bridge_mode_custom
}

private fun BridgeMode.subtitleRes(): Int = when (this) {
    BridgeMode.OFF -> R.string.tor_bridge_mode_off_subtitle
    BridgeMode.SNOWFLAKE -> R.string.tor_bridge_mode_snowflake_subtitle
    BridgeMode.OBFS4 -> R.string.tor_bridge_mode_obfs4_subtitle
    BridgeMode.MEEK -> R.string.tor_bridge_mode_meek_subtitle
    BridgeMode.CUSTOM -> R.string.tor_bridge_mode_custom_subtitle
}

/** How "Connected through …" names the bridge in use. */
private fun BridgeMode.connectedLabelRes(): Int =
    if (this == BridgeMode.CUSTOM) R.string.tor_bridge_connected_custom else labelRes()
