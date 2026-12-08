package com.umbra.app.ui.tor

import android.app.Application
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.TorCircuit
import com.umbra.app.domain.tor.TorCircuitPurpose
import com.umbra.app.domain.tor.TorNetworkSnapshot
import com.umbra.app.domain.tor.TorRelay
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.ui.snapshot.NARROW_PHONE
import com.umbra.app.ui.snapshot.SNAPSHOT_SDK
import com.umbra.app.ui.snapshot.snapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A narrow phone tall enough to show the whole Tor settings list in one image. */
private const val NARROW_TALL = "w360dp-h1900dp-night-xxhdpi"

private const val NOW = 1_796_724_600L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = NARROW_TALL)
class TorSnapshotTest {

    private val snowflakeBridge = TorRelay(
        fingerprint = "2B280B23E1107BB62ABFC40DDCC8824814F80A72",
        nickname = null,
        address = null,
        countryCode = null,
        bridgeTransport = "snowflake"
    )
    private val middle = TorRelay(
        fingerprint = "8F3A6C1D2E4B5A69708192A3B4C5D6E7F8091A2B",
        nickname = "quietMiddleRelayWithAVeryLongNickname",
        address = "185.220.101.4",
        countryCode = "de",
        flags = listOf("Fast", "Running", "Stable", "Valid"),
        bandwidthKbps = 12_400
    )
    private val exit = TorRelay(
        fingerprint = "C0FFEE00C0FFEE00C0FFEE00C0FFEE00C0FFEE00",
        nickname = "exitNode",
        address = "2001:db8:4:5::12",
        countryCode = "ch",
        flags = listOf("Exit", "Fast", "Running", "Stable", "Valid"),
        bandwidthKbps = 48_000
    )

    private val network = TorNetworkSnapshot(
        version = "0.4.9.3",
        bytesRead = 12_900_000,
        bytesWritten = 1_150_000,
        circuits = listOf(
            TorCircuit("14", TorCircuitPurpose.ONION_SERVICE, listOf(snowflakeBridge, middle, exit.copy(nickname = "rendezvous")), NOW - 3_700, emptyList()),
            TorCircuit("12", TorCircuitPurpose.GENERAL, listOf(snowflakeBridge, middle, exit), NOW - 240, listOf("nos.lol", "relay.damus.io")),
            TorCircuit("3", TorCircuitPurpose.INTERNAL, listOf(snowflakeBridge, middle), NOW - 40, emptyList())
        )
    )

    private fun settingsState(
        source: TorSource = TorSource.EMBEDDED,
        draft: TorSettings = TorSettings(bridgeMode = BridgeMode.SNOWFLAKE, excludedCountries = setOf("us", "gb")),
        text: String = ""
    ) = TorSettingsUiState(
        source = source,
        applied = TorSettings(bridgeMode = BridgeMode.SNOWFLAKE),
        draft = draft,
        customBridgesText = text,
        torState = TorState.Connected,
        connectedBridgeMode = BridgeMode.SNOWFLAKE,
        snapshot = network
    )

    @Composable
    private fun SettingsUnderTest(state: TorSettingsUiState) = TorSettingsContent(
        state = state,
        customBridgesField = TextFieldState(state.customBridgesText),
        onBack = {},
        onSelectSource = {},
        onEdit = {},
        onPickCountries = {},
        onGetBridges = {},
        onOpenCircuits = {},
        onNewIdentity = {},
        onDiscard = {},
        onApply = {}
    )

    @Test
    fun settingsEmbedded() = snapshot("Tor_settings_narrow") { SettingsUnderTest(settingsState()) }

    @Test
    fun settingsCustomBridges() = snapshot("Tor_settings_customBridges_narrow") {
        SettingsUnderTest(
            settingsState(
                draft = TorSettings(bridgeMode = BridgeMode.CUSTOM),
                text = "webtunnel [2001:db8::1]:443 0123456789ABCDEF0123456789ABCDEF01234567 url=https://example.com/s3cret\nnot a bridge"
            )
        )
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun settingsOrbot() = snapshot("Tor_settings_orbot_narrow") {
        SettingsUnderTest(settingsState(source = TorSource.ORBOT, draft = TorSettings(bridgeMode = BridgeMode.SNOWFLAKE)).copy(snapshot = null))
    }

    @Test
    fun circuits() = snapshot("Tor_circuits_narrow") {
        TorCircuitsContent(
            state = TorCircuitsUiState(TorSource.EMBEDDED, connected = true, snapshot = network),
            onBack = {},
            onNewIdentity = {},
            nowSeconds = NOW
        )
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun circuitsOrbot() = snapshot("Tor_circuits_orbot_narrow") {
        TorCircuitsContent(TorCircuitsUiState(TorSource.ORBOT, connected = true), onBack = {}, onNewIdentity = {}, nowSeconds = NOW)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun countryPicker() = snapshot("Tor_countryPicker_narrow") {
        CountryPickerBody(query = TextFieldState("land"), chosen = setOf("ch", "fi"), onToggle = {})
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun gateStartingThroughBridge() = snapshot("EntryFlow_torStartingBridge_narrow") {
        TorGateContent(
            TorState.Starting(TorSource.EMBEDDED, percent = 30, bridgeMode = BridgeMode.SNOWFLAKE),
            onOpenOrbot = {}, onRetry = {}, onUseSource = {}, animate = false
        )
    }
}
