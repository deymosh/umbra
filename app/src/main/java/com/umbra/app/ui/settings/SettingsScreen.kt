package com.umbra.app.ui.settings

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import android.content.ActivityNotFoundException
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.VpnKey
import com.umbra.app.domain.relay.RelayAuthMode
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.ui.components.UmbraIcons
import androidx.compose.foundation.clickable
import androidx.compose.material3.Switch
import com.umbra.app.ui.auth.rememberPrivacyLogout
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.unit.sp
import com.umbra.app.ui.components.EclipseMark
import com.umbra.app.ui.components.SettingsGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.umbra.app.ui.nav.AppNavigator
import com.umbra.app.ui.nav.SettingsPage
import com.umbra.app.BuildConfig
import com.umbra.app.R
import com.umbra.app.ui.auth.LoginViewModel
import com.umbra.app.ui.components.MenuItemRow
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.UmbraTopAppBarDefaults
import kotlin.OptIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.umbra.app.util.BatteryOptimizationHelper
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.umbra.app.domain.nip57.DEFAULT_ZAP_AMOUNTS_SATS
import com.umbra.app.domain.nip57.MAX_ZAP_PRESETS
import com.umbra.app.ui.theme.MonoStyle
import com.umbra.app.ui.zap.formatSats


/**
 * Settings screen main menu (NIP-01 compliant client configuration)
 * Provides navigation to relay configuration and feed settings
 */
@Composable
fun SettingsScreen(
    navigator: AppNavigator,
    loginViewModel: LoginViewModel,
    zapAmountsViewModel: ZapAmountsViewModel = hiltViewModel(),
    torSettingsViewModel: TorSettingsViewModel = hiltViewModel()
) {
    val logout = rememberPrivacyLogout(navigator, loginViewModel)
    val zapPresets by zapAmountsViewModel.presets.collectAsStateWithLifecycle()
    val panicWipeEnabled by loginViewModel.panicWipeEnabled.collectAsStateWithLifecycle()
    val relayAuthMode by loginViewModel.relayAuthMode.collectAsStateWithLifecycle()
    val torSource by torSettingsViewModel.source.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var unrestricted by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }
    LifecycleResumeEffect(Unit) {
        unrestricted = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }

    SettingsContent(
        onBack = navigator::backOrHome,
        onOpen = navigator::openSettingsPage,
        onLogout = logout,
        panicWipeEnabled = panicWipeEnabled,
        onPanicWipeChange = loginViewModel::setPanicWipeEnabled,
        relayAuthMode = relayAuthMode,
        onRelayAuthModeChange = loginViewModel::setRelayAuthMode,
        torSource = torSource,
        onTorSourceChange = torSettingsViewModel::select,
        backgroundUnrestricted = unrestricted,
        zapPresets = zapPresets,
        onZapPresetsChange = zapAmountsViewModel::save,
        onBackgroundActivityClick = {
            try {
                val intent = if (unrestricted) {
                    BatteryOptimizationHelper.createSettingsIntent()
                } else {
                    BatteryOptimizationHelper.createExemptionRequestIntent(context)
                }
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                // Some ROMs ship without this settings action — nothing to do.
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
    onLogout: () -> Unit,
    versionName: String = BuildConfig.VERSION_NAME,
    panicWipeEnabled: Boolean = false,
    onPanicWipeChange: (Boolean) -> Unit = {},
    relayAuthMode: RelayAuthMode = RelayAuthMode.THROWAWAY_KEY,
    onRelayAuthModeChange: (RelayAuthMode) -> Unit = {},
    torSource: TorSource = TorSource.DEFAULT,
    onTorSourceChange: (TorSource) -> Unit = {},
    backgroundUnrestricted: Boolean = true,
    onBackgroundActivityClick: () -> Unit = {},
    zapPresets: List<Long> = DEFAULT_ZAP_AMOUNTS_SATS,
    onZapPresetsChange: (List<Long>) -> Unit = {}
) {
    var showRelayAuthModeDialog by remember { mutableStateOf(false) }
    var showZapAmountsDialog by remember { mutableStateOf(false) }
    var showTorSourceDialog by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header
        UmbraTopAppBar(
            title = { Text(stringResource(R.string.settings_title)) },
            navigationIcon = {
                UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onBack)
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item {
                SettingsGroup(title = stringResource(R.string.settings_network_configuration)) {
                    MenuItemRow(
                        icon = UmbraIcons.Onion,
                        title = stringResource(R.string.settings_tor_title),
                        subtitle = stringResource(torSource.labelRes()),
                        onClick = { showTorSourceDialog = true }
                    )
                    MenuItemRow(
                        icon = Icons.Outlined.Hub,
                        title = stringResource(R.string.settings_configure_relays_title),
                        subtitle = stringResource(R.string.settings_configure_relays_subtitle),
                        onClick = { onOpen(SettingsPage.Relays) }
                    )
                    MenuItemRow(
                        icon = Icons.Outlined.CloudUpload,
                        title = stringResource(R.string.settings_configure_blossom_servers_title),
                        subtitle = stringResource(R.string.settings_configure_blossom_servers_subtitle),
                        onClick = { onOpen(SettingsPage.BlossomServers) }
                    )
                    MenuItemRow(
                        icon = Icons.Outlined.DataUsage,
                        title = stringResource(R.string.network_usage_title),
                        subtitle = stringResource(R.string.settings_network_usage_subtitle),
                        onClick = { onOpen(SettingsPage.NetworkUsage) }
                    )
                    MenuItemRow(
                        icon = Icons.Outlined.BatterySaver,
                        title = stringResource(R.string.settings_background_activity_title),
                        subtitle = stringResource(
                            if (backgroundUnrestricted) {
                                R.string.settings_background_activity_unrestricted
                            } else {
                                R.string.settings_background_activity_restricted
                            }
                        ),
                        onClick = onBackgroundActivityClick,
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = stringResource(R.string.settings_privacy)) {
                    MenuItemRow(
                        icon = Icons.Outlined.VpnKey,
                        title = stringResource(R.string.settings_relay_auth_title),
                        subtitle = stringResource(relayAuthMode.labelRes()),
                        onClick = { showRelayAuthModeDialog = true },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = stringResource(R.string.settings_group_feed)) {
                    MenuItemRow(
                        icon = Icons.Outlined.Tune,
                        title = stringResource(R.string.settings_feed_preferences),
                        subtitle = stringResource(R.string.settings_feed_preferences_subtitle),
                        onClick = { onOpen(SettingsPage.FeedFilters) }
                    )
                    MenuItemRow(
                        icon = Icons.Outlined.Palette,
                        title = stringResource(R.string.settings_appearance_title),
                        subtitle = stringResource(R.string.settings_appearance_subtitle),
                        onClick = { onOpen(SettingsPage.Appearance) },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = stringResource(R.string.settings_group_zaps)) {
                    MenuItemRow(
                        icon = Icons.Outlined.Bolt,
                        title = stringResource(R.string.settings_zap_amounts_title),
                        subtitle = zapPresets.joinToString(" · ") { formatSats(it) },
                        onClick = { showZapAmountsDialog = true },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = stringResource(R.string.settings_developer)) {
                    MenuItemRow(
                        icon = Icons.Outlined.Code,
                        title = stringResource(R.string.settings_developer_options_title),
                        subtitle = stringResource(R.string.settings_developer_options_subtitle),
                        onClick = { onOpen(SettingsPage.DeveloperOptions) }
                    )
                    MenuItemRow(
                        icon = Icons.Outlined.Memory,
                        title = stringResource(R.string.settings_app_resource_usage_title),
                        subtitle = stringResource(R.string.settings_app_resource_usage_subtitle),
                        onClick = { onOpen(SettingsPage.AppResourceUsage) }
                    )
                    MenuItemRow(
                        icon = Icons.Outlined.Storage,
                        title = stringResource(R.string.settings_db_inspector_title),
                        subtitle = stringResource(R.string.settings_db_inspector_subtitle),
                        onClick = { onOpen(SettingsPage.DbInspector) },
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = stringResource(R.string.settings_about_umbra)) {
                    SettingInfoItem(
                        title = stringResource(R.string.settings_version),
                        value = versionName
                    )
                    SettingInfoItem(
                        title = stringResource(R.string.settings_privacy),
                        value = stringResource(R.string.settings_privacy_value)
                    )
                    SettingInfoItem(
                        title = stringResource(R.string.settings_architecture),
                        value = stringResource(R.string.settings_architecture_value),
                        showDivider = false
                    )
                }
            }

            item {
                SettingsGroup(title = stringResource(R.string.settings_account_security)) {
                    MenuItemRow(
                        icon = Icons.Outlined.LocalFireDepartment,
                        title = stringResource(R.string.settings_panic_wipe_title),
                        subtitle = stringResource(R.string.settings_panic_wipe_subtitle),
                        onClick = { onPanicWipeChange(!panicWipeEnabled) },
                        trailing = { Switch(checked = panicWipeEnabled, onCheckedChange = null) }
                    )
                    MenuItemRow(
                        icon = Icons.AutoMirrored.Outlined.Logout,
                        title = stringResource(R.string.settings_logout),
                        subtitle = stringResource(R.string.settings_logout_subtitle),
                        danger = true,
                        showDivider = false,
                        onClick = onLogout
                    )
                }
            }

            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EclipseMark(size = 40.dp)
                    Text(
                        text = stringResource(R.string.app_name).lowercase(),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 26.sp, lineHeight = 28.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showZapAmountsDialog) {
        ZapAmountsDialog(
            current = zapPresets,
            onSave = { amounts ->
                showZapAmountsDialog = false
                onZapPresetsChange(amounts)
            },
            onDismiss = { showZapAmountsDialog = false }
        )
    }

    if (showTorSourceDialog) {
        TorSourcePickerDialog(
            current = torSource,
            onSelect = { source ->
                showTorSourceDialog = false
                onTorSourceChange(source)
            },
            onDismiss = { showTorSourceDialog = false }
        )
    }

    if (showRelayAuthModeDialog) {
        RelayAuthModePickerDialog(
            current = relayAuthMode,
            onSelect = { mode ->
                showRelayAuthModeDialog = false
                onRelayAuthModeChange(mode)
            },
            onDismiss = { showRelayAuthModeDialog = false }
        )
    }
}

/**
 * Selection dialog for the relay-AUTH policy the user owns — how/whether the app signs NIP-42
 * AUTH to relays the user did not configure. See RelayAuthMode/RelayAuthDecision in domain/relay.
 */
@Composable
internal fun RelayAuthModePickerDialog(
    current: RelayAuthMode,
    onSelect: (RelayAuthMode) -> Unit,
    onDismiss: () -> Unit
) = OptionPickerDialog(
    title = stringResource(R.string.settings_relay_auth_title),
    explainer = stringResource(R.string.settings_relay_auth_explainer),
    options = RelayAuthMode.entries,
    label = { stringResource(it.labelRes()) },
    current = current,
    onSelect = onSelect,
    onDismiss = onDismiss
)

/** Picks the Tor client: built-in (in Umbra's process) or the Orbot app. */
@Composable
internal fun TorSourcePickerDialog(
    current: TorSource,
    onSelect: (TorSource) -> Unit,
    onDismiss: () -> Unit
) = OptionPickerDialog(
    title = stringResource(R.string.settings_tor_title),
    explainer = stringResource(R.string.settings_tor_explainer),
    options = TorSource.entries,
    label = { stringResource(it.labelRes()) },
    current = current,
    onSelect = onSelect,
    onDismiss = onDismiss
)

/** A one-tap radio list: choosing an option applies it and closes the dialog. */
@Composable
private fun <T> OptionPickerDialog(
    title: String,
    explainer: String,
    options: List<T>,
    label: @Composable (T) -> String,
    current: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = explainer,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(option) },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = option == current,
                            onClick = { onSelect(option) }
                        )
                        Text(
                            text = label(option),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/**
 * Edits the zap sheet's quick-pick amounts: one field per slot, blank to drop it. Saving
 * normalizes them (sorted, no duplicates); Reset brings the defaults back.
 */
@Composable
internal fun ZapAmountsDialog(
    current: List<Long>,
    onSave: (List<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    val fields = remember(current) {
        mutableStateListOf<String>().apply {
            repeat(MAX_ZAP_PRESETS) { index -> add(current.getOrNull(index)?.toString().orEmpty()) }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.settings_zap_amounts_title)) },
        text = {
            ZapAmountsFields(fields = fields, onChange = { index, value -> fields[index] = value })
        },
        confirmButton = {
            TextButton(onClick = { onSave(fields.mapNotNull { it.toLongOrNull() }) }) {
                Text(stringResource(R.string.settings_zap_amounts_save))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave(DEFAULT_ZAP_AMOUNTS_SATS) }) {
                    Text(stringResource(R.string.settings_zap_amounts_reset))
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

/** [ZapAmountsDialog]'s body, stateless so it can be snapshotted outside a dialog window. */
@Composable
internal fun ZapAmountsFields(fields: List<String>, onChange: (Int, String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.settings_zap_amounts_dialog_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        fields.indices.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { index ->
                    OutlinedTextField(
                        value = fields[index],
                        onValueChange = { raw -> onChange(index, raw.filter(Char::isDigit).take(9)) },
                        modifier = Modifier.weight(1f),
                        textStyle = MonoStyle,
                        singleLine = true,
                        placeholder = { Text("–", style = MonoStyle) },
                        label = { Text(stringResource(R.string.settings_zap_amount_field, index + 1), maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            }
        }
    }
}

/**
 * Info item (non-clickable)
 */
@Composable
private fun SettingInfoItem(
    title: String,
    value: String,
    showDivider: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End
        )
    }
    if (showDivider) {
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private fun RelayAuthMode.labelRes(): Int = when (this) {
    RelayAuthMode.THROWAWAY_KEY -> R.string.settings_relay_auth_option_throwaway
    RelayAuthMode.OWN_KEY -> R.string.settings_relay_auth_option_own_key
    RelayAuthMode.NEVER -> R.string.settings_relay_auth_option_never
}

private fun TorSource.labelRes(): Int = when (this) {
    TorSource.EMBEDDED -> R.string.settings_tor_option_embedded
    TorSource.ORBOT -> R.string.settings_tor_option_orbot
}
