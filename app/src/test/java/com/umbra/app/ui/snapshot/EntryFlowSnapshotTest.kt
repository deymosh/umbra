package com.umbra.app.ui.snapshot

import android.app.Application
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.ui.auth.AuthState
import com.umbra.app.ui.auth.LoginContent
import com.umbra.app.ui.common.UiMessage
import com.umbra.app.ui.tor.TorGateContent
import com.umbra.app.ui.tor.TorState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SNAPSHOT_SDK], application = Application::class, qualifiers = PHONE)
class EntryFlowSnapshotTest {
    @Test
    fun login() = snapshot("EntryFlow_login") {
        LoginContent(AuthState(), amberInstalled = true, onAmberLogin = {}, onInstallAmber = {}, onAnonymous = {})
    }

    @Test
    fun loginNoAmberWithError() = snapshot("EntryFlow_loginNoAmber") {
        LoginContent(
            AuthState(errorMessage = UiMessage.Literal("The signer didn't return a public key.")),
            amberInstalled = false, onAmberLogin = {}, onInstallAmber = {}, onAnonymous = {}
        )
    }

    @Test
    fun torStarting() = snapshot("EntryFlow_torStarting") {
        TorGateContent(TorState.Starting(TorSource.ORBOT), onOpenOrbot = {}, onRetry = {}, onUseSource = {}, animate = false)
    }

    @Test
    fun torStartingEmbedded() = snapshot("EntryFlow_torStartingEmbedded") {
        TorGateContent(TorState.Starting(TorSource.EMBEDDED, percent = 45), onOpenOrbot = {}, onRetry = {}, onUseSource = {}, animate = false)
    }

    @Test
    fun torWaitingForOrbot() = snapshot("EntryFlow_torWaitingForOrbot") {
        TorGateContent(TorState.WaitingForOrbot, onOpenOrbot = {}, onRetry = {}, onUseSource = {}, animate = false)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun torWaitingForOrbotNarrow() = snapshot("EntryFlow_torWaitingForOrbot_narrow") {
        TorGateContent(TorState.WaitingForOrbot, onOpenOrbot = {}, onRetry = {}, onUseSource = {}, animate = false)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun torEmbeddedFailedNarrow() = snapshot("EntryFlow_torEmbeddedFailed_narrow") {
        TorGateContent(TorState.EmbeddedFailed, onOpenOrbot = {}, onRetry = {}, onUseSource = {}, animate = false)
    }

    @Test
    fun torConnected() = snapshot("EntryFlow_torConnected") {
        TorGateContent(TorState.Connected, onOpenOrbot = {}, onRetry = {}, onUseSource = {}, animate = false)
    }
}
