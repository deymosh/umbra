package com.umbra.app.di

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
 * itself is emptied by EventRepository.clearAllData(); device settings (appearance, developer
 * options, sync tuning) and the chosen signer app are kept on purpose.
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
}
