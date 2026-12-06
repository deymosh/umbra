package com.umbra.app.ui.settings

import androidx.lifecycle.ViewModel
import com.umbra.app.domain.preferences.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** The zap sheet's quick-pick amounts, edited from Settings and kept encrypted on the device. */
@HiltViewModel
class ZapAmountsViewModel @Inject constructor(
    private val userPreferences: UserPreferences
) : ViewModel() {
    val presets: StateFlow<List<Long>> = userPreferences.getZapPresetsFlow()

    /** Stores [amounts] normalized; an empty or unusable list restores the defaults. */
    fun save(amounts: List<Long>) = userPreferences.setZapPresets(amounts)
}
