package com.umbra.app.ui.relay

import android.app.Application
import com.umbra.app.ui.components.PendingChangesBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.umbra.app.domain.nip77.SyncDirection
import com.umbra.app.domain.relay.Relay
import com.umbra.app.domain.relay.RelayRole
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class RelaysSnapshotTest {
    private fun own(
        id: String,
        url: String,
        read: Boolean = true,
        write: Boolean = true,
        edits: Map<RelayRole, Boolean> = emptyMap()
    ) = Relay(id = id, url = url, isReadEnabled = read, isWriteEnabled = write, pendingRoleEdits = edits)

    private fun discovered(id: String, url: String, enabled: Boolean = true) =
        Relay(id = id, url = url, isEnabled = enabled, isReadEnabled = false, isWriteEnabled = false, isDiscovered = true)

    /** The user's lists with one unpublished add and one unpublished removal, and the changes bar. */
    private fun stateWithEdits(): RelayConfigState {
        val relays = listOf(
            own("1", "wss://relay.damus.io"),
            own("2", "wss://nos.lol", read = false, edits = mapOf(RelayRole.OUTBOX to false)),
            own("3", "wss://relay.primal.net", read = false, write = false, edits = mapOf(RelayRole.OUTBOX to true)),
            own("4", "ws://oxtrdevav64z64yb7x6rjg4ntzqjhedm5b5zjqulugknhzr46ny2qbad.onion", write = false),
            discovered("5", "wss://relay.nostr.band"),
            discovered("6", "wss://offline.example", enabled = false)
        )
        val connected = setOf("wss://relay.damus.io", "wss://relay.nostr.band")
        val derived = computeRelayDerivedState(
            RelayDerivedStateInputs(relays = relays, connectedRelayUrls = connected, relayIssues = emptyList(), relayRequests = emptyList())
        )
        return RelayConfigState(
            relays = relays,
            relaysLoaded = true,
            connectedRelayUrls = connected,
            relayBuckets = derived.buckets,
            relayConnectionStates = derived.connectionStates,
            negentropySyncDirection = SyncDirection.DOWNLOAD_ONLY
        )
    }

    @Composable
    private fun Content(state: RelayConfigState, addingTo: RelayRole? = null) = RelayConfigContent(
        state = state,
        onBack = {},
        onOpenDetails = {},
        onOpenSubscriptions = {},
        onSyncDirectionChange = {},
        onAddRelay = { _, _ -> null },
        onRemove = { _, _ -> },
        onUndo = { _, _ -> },
        onDiscoveredToggle = { _, _ -> },
        onPublish = {},
        onDiscard = {},
        onClearError = {},
        initialAddingTo = addingTo
    )

    @Test
    fun relayList() = snapshot("Relays_list") { Content(stateWithEdits()) }

    /** 360dp: the inline add field open on Inbox, the removed row's Undo and the changes bar. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun relayListNarrow() = snapshot("Relays_listNarrow") { Content(stateWithEdits(), addingTo = RelayRole.INBOX) }

    /** Rows on their own: every change state, a blocked relay and a discovered relay's switch. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun rows() = snapshot("Relays_rows") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            RelayCard(own("1", "wss://relay.damus.io"), RelayConnectionIndicatorState.CONNECTED, {}, change = RelayListChange.ADDED)
            RelayCard(own("2", "wss://nos.lol"), RelayConnectionIndicatorState.DISABLED, {}, change = RelayListChange.REMOVED)
            RelayCard(own("5", "wss://relay.averyveryverylongrelaydomainname.example"), RelayConnectionIndicatorState.BLOCKED, {})
            RelayCard(discovered("6", "wss://relay.nostr.band"), RelayConnectionIndicatorState.CONNECTED, {}) {
                Switch(checked = true, onCheckedChange = {})
            }
            InlineAddRelayField(onAdd = { null }, onClose = {}, initialText = "ws://relay.example", initialError = RelayAddError.DM_NEEDS_ENCRYPTED_TRANSPORT)
            PendingChangesBar(count = 1, isPublishing = false, onDiscard = {}, onPublish = {})
        }
    }
}
