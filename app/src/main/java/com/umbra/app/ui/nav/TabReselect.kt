package com.umbra.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Taps on the already-selected tab while its root is showing (see [TabShellState.reselections]). */
val LocalTabReselections = staticCompositionLocalOf<Flow<UmbraTab>> { emptyFlow() }

/**
 * Runs [onReselect] when the user taps the bottom-bar tab whose root is this screen — the
 * "back to top" gesture. Only a tab root is on screen when that happens (on any other screen
 * the tap pops back to the root instead), so a root screen needn't know which tab it is.
 */
@Composable
fun OnTabReselect(onReselect: suspend () -> Unit) {
    val reselections = LocalTabReselections.current
    val action by rememberUpdatedState(onReselect)
    LaunchedEffect(reselections) {
        reselections.collect { action() }
    }
}
