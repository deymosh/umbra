package com.umbra.app.domain.preferences

import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import kotlinx.coroutines.flow.StateFlow

/**
 * Which Tor client this install uses and how the built-in one connects. Distinct from
 * [UserPreferences] because it describes the device, not who is signed in: logout and panic wipe
 * keep it, so the next sign-in still reaches Tor the same way — on a network that blocks Tor,
 * losing the bridges would lock the user out.
 */
interface TorPreferences {

    fun observeTorSource(): StateFlow<TorSource>

    fun setTorSource(source: TorSource)

    fun observeTorSettings(): StateFlow<TorSettings>

    fun setTorSettings(settings: TorSettings)
}
