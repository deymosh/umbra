package com.umbra.app.ui.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.umbra.app.ui.components.NetworkStatusPill
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.media.UserAvatar

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun FeedTopBar(
    currentProfile: UserProfile?,
    currentPubkey: String?,
    relayCount: Int,
    isConnected: Boolean,
    isTorConnected: Boolean,
    isTorStarting: Boolean,
    feedSwitcher: FeedSwitcherState,
    onSwitchFeed: () -> Unit,
    onAvatarClick: () -> Unit,
    onStatusClick: (() -> Unit)? = null,
    userRepository: UserRepository? = null,
    // Non-null only when the user turned on panic wipe in Settings.
    onTitleLongPress: (() -> Unit)? = null
) {
    UmbraTopAppBar(
        navigationIcon = {
            UserAvatar(
                userProfile = currentProfile,
                pubkey = currentPubkey ?: "U",
                size = 34.dp,
                shape = CircleShape,
                authorPubkey = currentPubkey,
                userRepository = userRepository,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onAvatarClick)
            )
        },
        title = {
            // The feed being shown, not the user's name: the avatar beside it already says who
            // you are, and on Home the useful question is whose notes these are.
            FeedSourceTitle(
                state = feedSwitcher,
                onClick = onSwitchFeed,
                onLongClick = onTitleLongPress,
                modifier = Modifier.padding(start = 4.dp)
            )
        },
        actions = {
            NetworkStatusPill(
                isTorConnected = isTorConnected,
                isTorStarting = isTorStarting,
                relayCount = relayCount,
                relaysConnected = isConnected,
                onClick = onStatusClick,
                modifier = Modifier.padding(end = 12.dp)
            )
        }
    )
}
