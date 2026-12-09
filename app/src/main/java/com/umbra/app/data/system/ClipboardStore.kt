package com.umbra.app.data.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import com.umbra.app.domain.repository.WipeableStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The system clipboard may still hold what the user copied from Umbra: an npub, a note link, a
 * Lightning invoice. Logout and panic wipe empty it, since what's on it can't be told apart.
 */
@Singleton
class ClipboardStore @Inject constructor(
    @ApplicationContext private val context: Context
) : WipeableStore {

    override suspend fun wipe() {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }
}
