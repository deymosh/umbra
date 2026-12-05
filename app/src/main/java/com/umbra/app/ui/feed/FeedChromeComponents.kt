package com.umbra.app.ui.feed

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import com.umbra.app.ui.components.NetworkStatusPill
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.umbra.app.R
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
    onAvatarClick: () -> Unit,
    onStatusClick: (() -> Unit)? = null,
    userRepository: UserRepository? = null,
    // Non-null only when the user turned on panic wipe in Settings.
    onWordmarkLongPress: (() -> Unit)? = null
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
            // The wordmark, not the user's name: the avatar beside it already says who you are,
            // and this is the one place the brand gets to speak.
            Text(
                text = stringResource(R.string.app_name).lowercase(),
                modifier = Modifier
                    .padding(start = 8.dp)
                    .then(
                        if (onWordmarkLongPress != null) {
                            Modifier.combinedClickable(onClick = {}, onLongClick = onWordmarkLongPress)
                        } else {
                            Modifier
                        }
                    ),
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp, lineHeight = 32.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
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
