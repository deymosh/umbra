package com.umbra.app.data.preferences

import android.content.Context
import com.umbra.app.data.security.SecurePreferences
import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.TorSettings
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.domain.tor.normalizeCountryCodes
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

@Singleton
class TorPreferencesImpl @Inject constructor(
    @ApplicationContext context: Context
) : TorPreferences {

    private companion object {
        const val KEY_TOR_SOURCE = "tor_source"
        const val KEY_TOR_SETTINGS = "tor_settings"
        val json = Json { ignoreUnknownKeys = true }
    }

    // Encrypted: custom bridge lines are secrets — a published bridge gets blocked.
    private val encryptedPreferences = SecurePreferences(context, "tor_prefs")
    private val torSource = MutableStateFlow(TorSource.fromStored(encryptedPreferences.getString(KEY_TOR_SOURCE)))
    private val torSettings = MutableStateFlow(readSettings())

    override fun observeTorSource(): StateFlow<TorSource> = torSource.asStateFlow()

    override fun setTorSource(source: TorSource) {
        encryptedPreferences.putString(KEY_TOR_SOURCE, source.name)
        torSource.value = source
    }

    override fun observeTorSettings(): StateFlow<TorSettings> = torSettings.asStateFlow()

    override fun setTorSettings(settings: TorSettings) {
        val clean = settings.normalized()
        encryptedPreferences.putString(KEY_TOR_SETTINGS, json.encodeToString(TorSettings.serializer(), clean))
        torSettings.value = clean
    }

    override fun reset() {
        encryptedPreferences.clear()
        torSource.value = TorSource.DEFAULT
        torSettings.value = TorSettings()
    }

    private fun readSettings(): TorSettings {
        val stored = encryptedPreferences.getString(KEY_TOR_SETTINGS) ?: return TorSettings()
        return runCatching { json.decodeFromString(TorSettings.serializer(), stored).normalized() }
            .getOrDefault(TorSettings())
    }

    private fun TorSettings.normalized() = copy(
        customBridges = customBridges.map(String::trim).filter(String::isNotEmpty).distinct(),
        excludedCountries = normalizeCountryCodes(excludedCountries),
        exitCountries = normalizeCountryCodes(exitCountries)
    )
}
