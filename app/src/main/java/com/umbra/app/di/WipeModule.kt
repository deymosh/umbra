package com.umbra.app.di

import com.umbra.app.data.system.ClipboardStore
import com.umbra.app.data.repository.BroadcastRepositoryImpl
import com.umbra.app.data.amber.AmberSignerGatewayImpl
import com.umbra.app.data.media.MediaCacheStore
import com.umbra.app.data.preferences.AppearancePreferencesImpl
import com.umbra.app.data.preferences.DeveloperPreferencesImpl
import com.umbra.app.data.preferences.SyncPreferencesImpl
import com.umbra.app.data.repository.NetworkUsageRepositoryImpl
import com.umbra.app.data.tor.TorRuntimeManager
import com.umbra.app.data.nostr.BackfillAnchorStore
import com.umbra.app.data.repository.Nip05RepositoryImpl
import com.umbra.app.data.repository.ReactionEmojiRepositoryImpl
import com.umbra.app.data.repository.ReadLaterRepositoryImpl
import com.umbra.app.domain.repository.WipeableStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/**
 * Every store outside the encrypted database that logout and panic wipe must empty. The database
 * itself is emptied by EventRepository.clearAllData(). Nothing that says anything about the user
 * survives: settings, the chosen signer app, Tor's bridges and on-disk state, and the image and
 * video caches all go, leaving the app as a fresh install would be.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class WipeModule {
    @Binds
    @IntoSet
    abstract fun readLater(impl: ReadLaterRepositoryImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun nip05Cache(impl: Nip05RepositoryImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun backfillAnchors(impl: BackfillAnchorStore): WipeableStore

    @Binds
    @IntoSet
    abstract fun reactionEmojis(impl: ReactionEmojiRepositoryImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun appearance(impl: AppearancePreferencesImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun developerOptions(impl: DeveloperPreferencesImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun syncTuning(impl: SyncPreferencesImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun networkUsage(impl: NetworkUsageRepositoryImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun signerChoice(impl: AmberSignerGatewayImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun tor(impl: TorRuntimeManager): WipeableStore

    @Binds
    @IntoSet
    abstract fun mediaCaches(impl: MediaCacheStore): WipeableStore

    @Binds
    @IntoSet
    abstract fun broadcasts(impl: BroadcastRepositoryImpl): WipeableStore

    @Binds
    @IntoSet
    abstract fun clipboard(impl: ClipboardStore): WipeableStore
}
