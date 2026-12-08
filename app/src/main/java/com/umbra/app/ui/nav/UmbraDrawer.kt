package com.umbra.app.ui.nav

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.umbra.app.R
import com.umbra.app.domain.nip05.Nip05VerificationState
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.ui.components.EclipseMark
import com.umbra.app.ui.components.media.UserAvatar
import com.umbra.app.ui.components.media.rememberRetryingAsyncImagePainter
import com.umbra.app.ui.components.truncatePublicKey
import com.umbra.app.ui.theme.MonoStyle
import com.umbra.app.ui.theme.UmbraTheme

/**
 * The shared navigation drawer, reachable from every tab root: who you are at the top (tap for
 * your Profile tab), the places the bottom bar doesn't cover as plain one-line items, Log out
 * set apart at the bottom, and the brand at the foot.
 */
@Composable
fun UmbraDrawerContent(
    currentProfile: UserProfile?,
    currentPubkey: String?,
    onProfile: () -> Unit,
    onRelays: () -> Unit,
    onFilters: () -> Unit,
    onSettings: () -> Unit,
    onLogout: () -> Unit,
    userRepository: UserRepository? = null,
    onReadLater: (() -> Unit)? = null,
    onPeopleLists: (() -> Unit)? = null,
    onHashtags: (() -> Unit)? = null,
    onDrafts: (() -> Unit)? = null
) {
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        // The banner runs up under the status bar; everything else pads itself.
        windowInsets = WindowInsets(0)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            if (!currentPubkey.isNullOrBlank()) {
                DrawerIdentityHeader(
                    profile = currentProfile,
                    pubkey = currentPubkey,
                    onClick = onProfile,
                    userRepository = userRepository
                )
            } else {
                Row(
                    modifier = Modifier.statusBarsPadding().padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    EclipseMark(size = 44.dp, ignition = 0.4f)
                    Text(
                        text = stringResource(R.string.drawer_anonymous),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            onPeopleLists?.let { DrawerItem(Icons.Outlined.Groups, stringResource(R.string.follow_sets_title), it) }
            onHashtags?.let { DrawerItem(Icons.Outlined.Tag, stringResource(R.string.followed_hashtags_title), it) }
            onDrafts?.let { DrawerItem(Icons.Outlined.EditNote, stringResource(R.string.drafts_title), it) }
            onReadLater?.let { DrawerItem(Icons.Outlined.BookmarkBorder, stringResource(R.string.read_later_title), it) }
            DrawerItem(Icons.Outlined.Hub, stringResource(R.string.menu_relays), onRelays)
            DrawerItem(Icons.Outlined.Tune, stringResource(R.string.menu_feed_filters), onFilters)
            DrawerItem(Icons.Outlined.Settings, stringResource(R.string.menu_settings), onSettings)

            Spacer(modifier = Modifier.weight(1f))

            DrawerItem(
                icon = Icons.AutoMirrored.Outlined.Logout,
                label = stringResource(R.string.menu_logout),
                onClick = onLogout,
                tint = MaterialTheme.colorScheme.error
            )

            Row(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EclipseMark(size = 28.dp)
                Column {
                    Text(
                        text = stringResource(R.string.app_name).lowercase(),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 22.sp, lineHeight = 24.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.drawer_title_orbot_powered),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            }
        }
    }
}

/**
 * The drawer's header: your banner (or a soft corona glow when you haven't set one) fading into
 * the sheet, your avatar overlapping it, then name and verified handle. Tapping opens your profile.
 */
@Composable
private fun DrawerIdentityHeader(
    profile: UserProfile?,
    pubkey: String,
    onClick: () -> Unit,
    userRepository: UserRepository?
) {
    val sheet = MaterialTheme.colorScheme.surfaceContainerLow
    val corona = UmbraTheme.colors.corona
    val bannerHeight = 120.dp
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(statusBarTop + bannerHeight + 30.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(statusBarTop + bannerHeight)
                    .clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 22.dp, bottomStart = 22.dp))
            ) {
                val bannerUrl = profile?.banner?.takeIf { it.isNotBlank() }
                if (bannerUrl != null) {
                    val density = LocalDensity.current
                    val gated = rememberRetryingAsyncImagePainter(
                        url = bannerUrl,
                        targetWidthPx = with(density) { 320.dp.roundToPx() },
                        targetHeightPx = with(density) { bannerHeight.roundToPx() },
                        authorPubkey = pubkey,
                        userRepository = userRepository
                    )
                    Image(
                        painter = gated.painter,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawBehind {
                                drawRect(
                                    Brush.radialGradient(
                                        0f to corona.copy(alpha = 0.28f),
                                        1f to Color.Transparent,
                                        center = Offset(size.width * 0.85f, 0f),
                                        radius = size.width * 0.9f
                                    )
                                )
                            }
                    )
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to sheet.copy(alpha = 0.85f)))
                )
            }
            UserAvatar(
                userProfile = profile,
                pubkey = pubkey,
                size = 60.dp,
                shape = CircleShape,
                authorPubkey = pubkey,
                userRepository = userRepository,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp)
                    .border(3.dp, sheet, CircleShape)
            )
        }
        Column(
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = profile?.getUserDisplayName() ?: pubkey.truncatePublicKey(8, 6),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val nip05 = profile?.nip05?.takeIf {
                it.isNotBlank() && profile.nip05VerificationState == Nip05VerificationState.Verified
            }
            Text(
                text = nip05?.removePrefix("_@") ?: Bech32Encoder.encodeNpub(pubkey).truncatePublicKey(10, 6),
                style = if (nip05 != null) MaterialTheme.typography.bodyMedium else MonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DrawerItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    NavigationDrawerItem(
        label = { Text(label, style = MaterialTheme.typography.titleSmall) },
        icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
        selected = false,
        onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(
            unselectedContainerColor = Color.Transparent,
            unselectedTextColor = tint,
            unselectedIconColor = if (tint == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.onSurfaceVariant else tint
        )
    )
}
