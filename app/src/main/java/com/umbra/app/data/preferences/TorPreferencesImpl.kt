package com.umbra.app.data.preferences

import android.content.Context
import com.umbra.app.data.security.SecurePreferences
import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.TorSource
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class TorPreferencesImpl @Inject constructor(
    @ApplicationContext context: Context
) : TorPreferences {

    private companion object {
        const val KEY_TOR_SOURCE = "tor_source"
    }

    private val encryptedPreferences = SecurePreferences(context, "tor_prefs")
    private val torSource = MutableStateFlow(TorSource.fromStored(encryptedPreferences.getString(KEY_TOR_SOURCE)))

    override fun observeTorSource(): StateFlow<TorSource> = torSource.asStateFlow()

    override fun setTorSource(source: TorSource) {
        encryptedPreferences.putString(KEY_TOR_SOURCE, source.name)
        torSource.value = source
    }
}
