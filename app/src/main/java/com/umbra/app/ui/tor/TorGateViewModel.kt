package com.umbra.app.ui.tor

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.preferences.TorPreferences
import com.umbra.app.domain.tor.TorRuntimeController
import com.umbra.app.domain.tor.TorSource
import com.umbra.app.util.logging.UmbraLog
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TorGateViewModel @Inject constructor(
    // Application context is needed to resolve package launch/store intents safely from ViewModel side effects.
    @ApplicationContext private val context: Context,
    private val torRuntimeManager: TorRuntimeController,
    private val torPreferences: TorPreferences
) : ViewModel() {

    companion object {
        private const val TAG = "UmbraTor"
        private const val ORBOT_PACKAGE = "org.torproject.android"
    }

    private val logger = UmbraLog.tag(TAG)

    private val _sideEffects = MutableSharedFlow<TorSideEffect>(extraBufferCapacity = 1)
    val sideEffects: SharedFlow<TorSideEffect> = _sideEffects.asSharedFlow()

    val state: StateFlow<TorState> = torRuntimeManager.state
        .map { it.toTorState() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), torRuntimeManager.state.value.toTorState())

    // Off the main thread: start()/stop() wait for a source switch in progress, which stops the
    // other client (unbinding Tor, shutting down its transports) first.
    init {
        viewModelScope.launch(Dispatchers.Default) { torRuntimeManager.start() }
    }

    fun retry() {
        viewModelScope.launch(Dispatchers.Default) {
            torRuntimeManager.stop()
            torRuntimeManager.start()
        }
    }

    /** Switches the Tor client; the runtime stops the current one and starts the chosen one. */
    fun useSource(source: TorSource) {
        torPreferences.setTorSource(source)
    }

    fun openOrbot() {
        val orbotIntent = context.packageManager.getLaunchIntentForPackage(ORBOT_PACKAGE)
        if (orbotIntent != null) {
            orbotIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            viewModelScope.launch {
                _sideEffects.emit(TorSideEffect.OpenOrbot(orbotIntent))
            }
        } else {
            val storeUri = "market://details?id=$ORBOT_PACKAGE".toUri()
            val storeIntent = Intent(Intent.ACTION_VIEW, storeUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            viewModelScope.launch {
                _sideEffects.emit(TorSideEffect.OpenOrbotStore(storeIntent))
            }
        }
        logger.d { "Emitting OpenOrbot side effect" }
    }
}
