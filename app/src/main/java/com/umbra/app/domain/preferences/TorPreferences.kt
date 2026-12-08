package com.umbra.app.domain.preferences

import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import kotlinx.coroutines.flow.StateFlow

/**
 * Which Tor client this install uses and how the built-in one connects. Distinct from
 * [UserPreferences] because it outlives an account switch within a session, but logout and panic
 * wipe still reset it ([reset]): bridges and country rules say where the user is and what they
 * avoid.
 */
interface TorPreferences {

    fun observeTorSource(): StateFlow<TorSource>

    fun setTorSource(source: TorSource)

    fun observeTorSettings(): StateFlow<TorSettings>

    fun setTorSettings(settings: TorSettings)

    /** Back to a fresh install: built-in Tor, no bridges, no relay rules. */
    fun reset()
}
