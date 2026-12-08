package com.umbra.app

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import com.umbra.app.domain.preferences.AppearancePreferences
import com.umbra.app.ui.UmbraNavHost
import com.umbra.app.ui.components.LocalImageLoadGate
import com.umbra.app.ui.components.LocalMediaLoadPriorityGate
import com.umbra.app.ui.theme.UmbraTheme
import com.umbra.app.ui.theme.toUmbraThemeOption
import com.umbra.app.util.ImageLoadGate
import com.umbra.app.util.MediaLoadPriorityGate
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var mediaLoadPriorityGate: MediaLoadPriorityGate
    @Inject
    lateinit var imageLoadGate: ImageLoadGate
    @Inject
    lateinit var appearancePreferences: AppearancePreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The recent-apps card would otherwise be a screenshot of the feed that the system keeps
        // on disk after Umbra closes, and even after a panic wipe. Screenshots stay allowed.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        // Umbra is dark-only, so the bar icons must always be light. The no-argument default
        // follows the *system* theme, which on a light-mode phone drew dark status-bar icons on
        // Umbra's black background.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        // NIP-21: nostr: URI deep link, if this activity was launched from one (see the VIEW
        // intent-filter in AndroidManifest.xml) — resolved once the app finishes its normal
        // Tor/login bootstrap and lands on the feed, see UmbraNavHost.
        val deepLinkUri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.toString()
        setContent {
            CompositionLocalProvider(
                LocalMediaLoadPriorityGate provides mediaLoadPriorityGate,
                LocalImageLoadGate provides imageLoadGate
            ) {
                val selectedTheme by appearancePreferences.observeSelectedTheme().collectAsStateWithLifecycle()
                UmbraTheme(themeOption = selectedTheme.toUmbraThemeOption()) {
                    UmbraNavHost(deepLinkUri = deepLinkUri)
                }
            }
        }
    }
}
