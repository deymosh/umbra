package com.umbra.app.domain.preferences

import com.umbra.app.domain.tor.TorSource
import kotlinx.coroutines.flow.StateFlow

/**
 * Which Tor client this install uses. Distinct from [UserPreferences] because it describes the
 * device, not who is signed in: logout and panic wipe keep it, so the next sign-in still reaches
 * Tor the same way.
 */
interface TorPreferences {

    fun observeTorSource(): StateFlow<TorSource>

    fun setTorSource(source: TorSource)
}
