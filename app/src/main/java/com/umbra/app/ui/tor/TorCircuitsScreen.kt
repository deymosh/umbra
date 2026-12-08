package com.umbra.app.ui.tor

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.umbra.app.R
import com.umbra.app.domain.tor.BridgeTransport
import com.umbra.app.domain.tor.TorCircuit
import com.umbra.app.domain.tor.TorCircuitPurpose
import com.umbra.app.domain.tor.TorRelay
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.ui.components.EmptyState
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.UmbraTopAppBarDefaults
import com.umbra.app.ui.networkusage.formatBytesShort
import com.umbra.app.ui.theme.MonoStyle
import java.util.Locale

@Composable
fun TorCircuitsScreen(
    onBack: () -> Unit,
    viewModel: TorCircuitsViewModel
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.message.collect { Toast.makeText(context, context.getString(it), Toast.LENGTH_SHORT).show() }
    }
    TorCircuitsContent(state = state, onBack = onBack, onNewIdentity = viewModel::newIdentity)
}

/**
 * Every circuit the built-in Tor has built, hop by hop: which relays carry Umbra's traffic, where
 * they sit and what each circuit is carrying. [nowSeconds] is a parameter so snapshots don't
 * age with the clock.
 */
@Composable
fun TorCircuitsContent(
    state: TorCircuitsUiState,
    onBack: () -> Unit,
    onNewIdentity: () -> Unit,
    nowSeconds: Long = System.currentTimeMillis() / 1000
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        UmbraTopAppBar(
            title = { Text(stringResource(R.string.tor_circuits_title)) },
            navigationIcon = { UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onBack) },
            actions = {
                if (state.source == TorSource.EMBEDDED && state.connected) {
                    IconButton(onClick = onNewIdentity) {
                        Icon(Icons.Outlined.Autorenew, contentDescription = stringResource(R.string.tor_new_identity))
                    }
                }
            }
        )
        val snapshot = state.snapshot
        when {
            state.source == TorSource.ORBOT -> EmptyState(
                title = stringResource(R.string.tor_circuits_orbot_title),
                message = stringResource(R.string.tor_circuits_orbot_body)
            )
            !state.connected -> EmptyState(title = stringResource(R.string.tor_circuits_offline_title))
            snapshot == null || snapshot.circuits.isEmpty() -> EmptyState(title = stringResource(R.string.tor_circuits_empty_title))
            else -> {
                // What carries Umbra's own traffic first; Tor's housekeeping last.
                val circuits = snapshot.circuits.sortedWith(compareBy({ it.purpose.ordinal }, { -(it.createdAt ?: 0L) }))
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text(
                            text = listOfNotNull(
                                snapshot.version?.let { "Tor $it" },
                                stringResource(
                                    R.string.tor_status_traffic,
                                    formatBytesShort(snapshot.bytesRead),
                                    formatBytesShort(snapshot.bytesWritten)
                                )
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                    items(circuits, key = { it.id }) { circuit ->
                        CircuitCard(circuit, nowSeconds)
                    }
                }
            }
        }
    }
}

@Composable
private fun CircuitCard(circuit: TorCircuit, nowSeconds: Long) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(circuit.purpose.labelRes()),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                circuit.createdAt?.let { created ->
                    Text(
                        text = compactAge(nowSeconds - created),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            circuit.hops.forEachIndexed { index, hop ->
                HopRow(
                    role = hopRole(circuit, index, hop),
                    hop = hop
                )
                if (index < circuit.hops.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
            if (circuit.destinations.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.tor_circuit_carrying, circuit.destinations.joinToString(", ")),
                    style = MonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun HopRow(role: String, hop: TorRelay) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = role,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = hop.nickname
                    ?: hop.bridgeTransport?.let(::transportLabel)
                    ?: stringResource(R.string.tor_hop_unknown),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = listOfNotNull(hop.countryCode?.let(::countryName), hop.address)
                    .joinToString(" · ")
                    .ifEmpty { stringResource(R.string.tor_hop_hidden_address) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = hop.fingerprint.chunked(4).joinToString(" "),
                style = MonoStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
            relayFacts(hop)?.let { facts ->
                Text(
                    text = facts,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun hopRole(circuit: TorCircuit, index: Int, hop: TorRelay): String = when {
    // An unnamed bridge is shown by its transport, so the role line needn't repeat it.
    index == 0 && hop.bridgeTransport != null && hop.nickname == null -> stringResource(R.string.tor_hop_bridge_plain)
    index == 0 && hop.bridgeTransport != null ->
        stringResource(R.string.tor_hop_bridge, transportLabel(hop.bridgeTransport))
    index == 0 -> stringResource(R.string.tor_hop_guard)
    index == circuit.hops.lastIndex && circuit.purpose == TorCircuitPurpose.GENERAL -> stringResource(R.string.tor_hop_exit)
    index == circuit.hops.lastIndex -> stringResource(R.string.tor_hop_last)
    else -> stringResource(R.string.tor_hop_middle)
}

/** Consensus flags and bandwidth, e.g. "Fast · Stable · Exit · 12.4 MB/s". */
private fun relayFacts(hop: TorRelay): String? {
    val flags = hop.flags.filter { it in SHOWN_FLAGS }
    val bandwidth = hop.bandwidthKbps?.let { formatBytesShort(it * 1000) + "/s" }
    return (flags + listOfNotNull(bandwidth)).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

// The consensus flags that tell a reader something; Valid/Running/V2Dir are on nearly every relay.
private val SHOWN_FLAGS = listOf("Guard", "Exit", "Fast", "Stable", "HSDir", "BadExit")

internal fun transportLabel(transport: String): String = when (transport) {
    BridgeTransport.OBFS4 -> "obfs4"
    BridgeTransport.WEBTUNNEL -> "WebTunnel"
    BridgeTransport.SNOWFLAKE -> "Snowflake"
    BridgeTransport.MEEK -> "meek"
    else -> transport
}

private fun TorCircuitPurpose.labelRes(): Int = when (this) {
    TorCircuitPurpose.GENERAL -> R.string.tor_circuit_purpose_general
    TorCircuitPurpose.ONION_SERVICE -> R.string.tor_circuit_purpose_onion
    TorCircuitPurpose.INTERNAL -> R.string.tor_circuit_purpose_internal
}

/** "now", "45s", "14m", "2h". */
private fun compactAge(seconds: Long): String = when {
    seconds < 10 -> "now"
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60}m"
    else -> String.format(Locale.US, "%dh", seconds / 3600)
}
