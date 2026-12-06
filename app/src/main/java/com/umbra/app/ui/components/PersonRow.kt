package com.umbra.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.ui.components.media.UserAvatar
import com.umbra.app.ui.theme.MonoStyle

/**
 * One person in a list (a follow list, a follow set, who reacted): avatar, name and the first
 * line of their bio, or their npub while the profile is unknown. [subtitle] replaces the bio line
 * when the list has something more relevant to say (a zap comment). [trailing] holds a per-row
 * action or value.
 */
@Composable
fun PersonRow(
    pubkey: String,
    profile: UserProfile?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    userRepository: UserRepository? = null,
    subtitle: String? = null,
    // Replaces the profile name, for a row that isn't a person to open (an anonymous zap).
    name: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UserAvatar(
            userProfile = profile,
            pubkey = pubkey,
            size = 44.dp,
            shape = CircleShape,
            authorPubkey = pubkey,
            userRepository = userRepository
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            CustomEmojiText(
                text = name ?: profile?.getUserDisplayName() ?: pubkey.truncatePublicKey(8, 8),
                customEmojis = profile?.customEmojis.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val about = subtitle?.takeIf { it.isNotBlank() }
                ?: profile?.about?.trim()?.lineSequence()?.firstOrNull { it.isNotBlank() }
            // A named row that isn't a person has no npub worth showing.
            if (about != null || name == null) {
                Text(
                    text = about ?: Bech32Encoder.encodeNpub(pubkey).truncatePublicKey(10, 8),
                    style = if (about != null) MaterialTheme.typography.bodySmall else MonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke(this)
    }
}
