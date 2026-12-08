package com.umbra.app.ui.tor

import com.umbra.app.domain.tor.BridgeMode
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorSettingsUiStateTest {

    private val bridge = "obfs4 192.0.2.1:443 0123456789ABCDEF0123456789ABCDEF01234567 cert=a iat-mode=0"

    private fun state(applied: TorSettings = TorSettings(), draft: TorSettings = applied, text: String = "") =
        TorSettingsUiState(
            source = TorSource.EMBEDDED,
            applied = applied,
            draft = draft,
            customBridgesText = text,
            torState = TorState.Connected
        )

    @Test
    fun `given an untouched draft then there is nothing to apply`() {
        val state = state()
        assertEquals(0, state.pendingChanges)
        assertFalse(state.canApply)
    }

    @Test
    fun `given two edited options then two changes can be applied`() {
        val state = state(draft = TorSettings(useIpv6 = true, excludedCountries = setOf("us")))
        assertEquals(2, state.pendingChanges)
        assertTrue(state.canApply)
    }

    @Test
    fun `given custom bridges with an unreadable line then apply is blocked`() {
        val state = state(draft = TorSettings(bridgeMode = BridgeMode.CUSTOM), text = "$bridge\nnope")
        assertTrue(state.customBridgesBlocking)
        assertFalse(state.canApply)
    }

    @Test
    fun `given custom bridges with only valid lines then the draft saves them`() {
        val state = state(draft = TorSettings(bridgeMode = BridgeMode.CUSTOM), text = "Bridge $bridge\n")
        assertTrue(state.canApply)
        assertEquals(listOf(bridge), state.effectiveDraft.customBridges)
    }

    @Test
    fun `given saved custom bridges retyped identically then nothing is pending`() {
        val applied = TorSettings(bridgeMode = BridgeMode.CUSTOM, customBridges = listOf(bridge))
        assertEquals(0, state(applied = applied, text = bridge).pendingChanges)
    }
}
