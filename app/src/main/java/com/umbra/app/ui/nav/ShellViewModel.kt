package com.umbra.app.ui.nav

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.notifications.unreadNotificationCount
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.usecase.ObserveNotificationsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Immutable
data class ShellState(
    /** The signed-in user's pubkey; null for anonymous read-only sessions and when signed out. */
    val signerPubkey: String? = null,
    val profile: UserProfile? = null,
    /** Notification rows newer than the read watermark; the Notifications tab's badge. */
    val unreadNotificationCount: Int = 0
) {
    val canSign: Boolean get() = signerPubkey != null
    val tabs: List<UmbraTab> get() = UmbraTab.visibleFor(canSign)
}

/**
 * What the bottom bar and drawer show about the session: which tabs exist, the identity at the
 * top of the drawer, and the Notifications tab's unread count. Lives as long as the shell does and
 * follows sign-in and sign-out through the pubkey flow.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ShellViewModel @Inject constructor(
    private val userPreferences: UserPreferences,
    val userRepository: UserRepository,
    private val observeNotifications: ObserveNotificationsUseCase
) : ViewModel() {

    private fun signerPubkey(pubkey: String?): String? =
        pubkey?.takeIf { it.isNotBlank() && userPreferences.canSignWithAmber() }

    val state: StateFlow<ShellState> = userPreferences.getPublicKeyFlow()
        .map(::signerPubkey)
        .distinctUntilChanged()
        .flatMapLatest { signer ->
            if (signer == null) {
                flowOf(ShellState())
            } else {
                combine(
                    userRepository.observeProfile(signer),
                    observeNotifications(signer),
                    userPreferences.getNotificationsSeenAtFlow()
                ) { profile, groups, seenAt ->
                    ShellState(
                        signerPubkey = signer,
                        profile = profile,
                        unreadNotificationCount = unreadNotificationCount(groups, seenAt)
                    )
                }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ShellState(signerPubkey = signerPubkey(userPreferences.getPublicKey()))
        )
}
