package com.umbra.app.data.tor

import android.content.Context
import com.umbra.app.domain.preferences.TorPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import org.torproject.jni.TorService
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Everything the built-in Tor keeps on the device about how this user reaches it: the settings
 * (bridges, country rules), the torrc written from them, Tor's state (the guards and bridges it
 * picked) and cached directory documents, and the pluggable transports' state. The GeoIP
 * databases stay: they are the same on every install.
 */
@Singleton
class TorLocalData @Inject constructor(
    @ApplicationContext private val context: Context,
    private val torPreferences: TorPreferences
) {

    /** Only while Tor and its transports are stopped: they hold these files open. */
    fun erase() {
        torPreferences.reset()
        listOfNotNull(
            // tor-android keeps torrc, its data directory and control socket here.
            TorService.getTorrc(context).parentFile,
            File(context.cacheDir, "TorService"),
            File(context.noBackupFilesDir, "pt")
        ).forEach(::emptyDirectory)
    }

    // The directories themselves stay: tor-android and IPtProxy cache their paths.
    private fun emptyDirectory(dir: File) {
        dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }
}
