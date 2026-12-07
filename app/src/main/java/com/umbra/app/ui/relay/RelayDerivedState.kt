package com.umbra.app.ui.relay

import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayIssue
import com.umbra.app.domain.relay.RelayIssueKind
import com.umbra.app.domain.relay.RelayRequestInfo
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.domain.relay.normalizeRelayUrl

enum class RelayConnectionIndicatorState {
    CONNECTED,
    CONNECTING,
    FAILED,
    // Umbra isn't connecting to the relay at all (Relay.isConnectable false: a discovered relay
    // switched off, one the user took off their lists, or one only on the private list), so
    // CONNECTED/CONNECTING/FAILED (all implying a live connection attempt) would misrepresent it,
    // especially with a stale issue left over from before.
    DISABLED,
    // The user blocked the relay (NIP-51 kind 10006): Umbra never contacts it, whatever its
    // roles or switch say.
    BLOCKED
}

private val RELAY_CONNECTION_FAILURE_KINDS = setOf(
    RelayIssueKind.RATE_LIMIT,
    RelayIssueKind.AUTH,
    RelayIssueKind.BLOCKED,
    RelayIssueKind.NETWORK,
    RelayIssueKind.TLS,
    RelayIssueKind.CLEARTEXT_BLOCKED
)

internal fun resolveRelayConnectionIndicatorState(
    relayUrl: String,
    isEnabled: Boolean,
    connectedRelayUrls: Set<String>,
    relayIssues: List<RelayIssue>,
    blockedRelayUrls: Set<String> = emptySet()
): RelayConnectionIndicatorState {
    val normalizedRelayUrl = normalizeRelayUrl(relayUrl)

    if (normalizedRelayUrl in blockedRelayUrls) return RelayConnectionIndicatorState.BLOCKED

    if (!isEnabled) {
        // Disabled relays can still be connected momentarily while a disconnect is in
        // flight, or leave a stale issue behind — isEnabled wins regardless, since it
        // reflects what the user actually asked for.
        return RelayConnectionIndicatorState.DISABLED
    }

    if (normalizedRelayUrl in connectedRelayUrls) {
        return RelayConnectionIndicatorState.CONNECTED
    }

    val latestIssue = relayIssues.lastOrNull {
        normalizeRelayUrl(it.relayUrl) == normalizedRelayUrl
    }

    return if (latestIssue != null && latestIssue.kind in RELAY_CONNECTION_FAILURE_KINDS) {
        RelayConnectionIndicatorState.FAILED
    } else {
        RelayConnectionIndicatorState.CONNECTING
    }
}

internal data class RelayDerivedStateInputs(
    val relays: List<Relay>,
    val connectedRelayUrls: Set<String>,
    val relayIssues: List<RelayIssue>,
    val relayRequests: List<RelayRequestInfo>,
    /** Normalized URLs of the relays the user blocked. */
    val blockedRelayUrls: Set<String> = emptySet()
)

internal data class RelayDerivedState(
    val buckets: RelayBuckets,
    val connectionStates: Map<String, RelayConnectionIndicatorState>,
    val telemetry: RelayTelemetrySnapshot
)

/**
 * Computes [RelayBuckets], per-relay [RelayConnectionIndicatorState], and [RelayTelemetrySnapshot]
 * together from the same [RelayDerivedStateInputs] in a single pass, deliberately not split into
 * three separate functions — all three outputs are derived from the same four inputs so they
 * cannot drift apart from each other (e.g. telemetry.active disagreeing with buckets.active).
 * Pure and side-effect free: safe to call directly from a unit test with no ViewModel/Flow
 * dependency.
 */
internal fun computeRelayDerivedState(inputs: RelayDerivedStateInputs): RelayDerivedState {
    val normalizedConnectedRelayUrls = inputs.connectedRelayUrls.mapTo(mutableSetOf()) { normalizeRelayUrl(it) }

    val lists = RelayRole.entries.associateWith { mutableListOf<RelayListRow>() }
    val discoveredConnected = mutableListOf<Relay>()
    val discoveredOther = mutableListOf<Relay>()
    val discoveredDisabled = mutableListOf<Relay>()
    var active = 0
    var connectedNow = 0
    var pendingChanges = 0

    inputs.relays.forEach { relay ->
        val normalizedRelayUrl = normalizeRelayUrl(relay.url)
        var onAnyList = false
        RelayRole.entries.forEach { role ->
            // A published relay the user took off a list stays in that section, marked removed,
            // until the list is published.
            if (relay.isListed(role) || relay.isPublished(role)) {
                onAnyList = true
                lists.getValue(role) += RelayListRow(relay, relay.pendingRoleEdits[role]?.let { listed ->
                    if (listed) RelayListChange.ADDED else RelayListChange.REMOVED
                })
            }
        }
        pendingChanges += relay.pendingRoleEdits.size
        if (!onAnyList && relay.isDiscovered) {
            if (!relay.isEnabled) {
                discoveredDisabled += relay
            } else if (normalizedRelayUrl in normalizedConnectedRelayUrls) {
                discoveredConnected += relay
            } else {
                discoveredOther += relay
            }
        }
        if (relay.isConnectable) active += 1
        if (normalizedRelayUrl in normalizedConnectedRelayUrls) connectedNow += 1
    }

    val buckets = RelayBuckets(
        lists = lists,
        discoveredConnected = discoveredConnected,
        discoveredOther = discoveredOther,
        discoveredDisabled = discoveredDisabled,
        active = active,
        connectedNow = connectedNow,
        pendingChangeCount = pendingChanges
    )

    val connectionStates = inputs.relays.associate { relay ->
        normalizeRelayUrl(relay.url) to resolveRelayConnectionIndicatorState(
            relayUrl = relay.url,
            isEnabled = relay.isConnectable,
            connectedRelayUrls = normalizedConnectedRelayUrls,
            relayIssues = inputs.relayIssues,
            blockedRelayUrls = inputs.blockedRelayUrls
        )
    }

    val telemetry = RelayTelemetrySnapshot(
        configured = inputs.relays.size,
        active = buckets.active,
        connectedNow = buckets.connectedNow,
        liveSubscriptions = inputs.relayRequests.size,
        totalReceivedEvents = inputs.relayRequests.sumOf { it.receivedEventCount },
        nonConnectedIssues = inputs.relayIssues.count { it.kind != RelayIssueKind.CONNECTED }
    )

    return RelayDerivedState(buckets, connectionStates, telemetry)
}
