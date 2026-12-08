package com.umbra.app.data.media

import android.content.Context
import coil3.ImageLoader
import com.umbra.app.domain.repository.WipeableStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Media Umbra cached on its own: the image and video caches (every avatar, banner and piece of
 * media the user looked at, which maps out who they follow and what they read) and the temporary
 * copies made to share an image or to strip an upload's metadata. Logout and panic wipe remove
 * all of it.
 */
@Singleton
class MediaCacheStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageLoader: ImageLoader
) : WipeableStore {

    override suspend fun wipe(): Unit = withContext(Dispatchers.IO) {
        imageLoader.memoryCache?.clear()
        imageLoader.diskCache?.clear()
        VideoCacheProvider.clear(context)
        File(context.cacheDir, "shared_images").listFiles()?.forEach { it.delete() }
        context.cacheDir.listFiles { file -> file.name.startsWith("umbra_stripped_") }
            ?.forEach { it.delete() }
    }
}
