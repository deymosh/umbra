package com.umbra.app.ui.relay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.datasource.DataSource
import com.umbra.app.R
import com.umbra.app.domain.feed.NSFW_HASHTAG
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.nip36.ContentWarning
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.ui.components.EmptyState
import com.umbra.app.ui.components.LoadMoreEffect
import com.umbra.app.ui.components.LoadingSpinner
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.UmbraTopAppBarDefaults
import com.umbra.app.ui.components.shareEventUrl
import com.umbra.app.ui.feed.EventCard
import com.umbra.app.ui.theme.MonoStyle
import com.umbra.app.ui.theme.UmbraTheme

// The reveal card's reason for an #nsfw note while the feed hides NSFW.
private val NsfwWarning = ContentWarning(reason = "#$NSFW_HASHTAG")

@Composable
fun RelayFeedScreen(
    viewModel: RelayFeedViewModel,
    favoritesViewModel: FavoriteRelaysViewModel,
    onNavigateBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onReply: (Event) -> Unit,
    onQuote: (Event) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorites by favoritesViewModel.favorites.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.shareUrl.collect { url -> shareEventUrl(context, url) }
    }
    RelayFeedContent(
        state = state,
        isFavorite = state.relayUrl in favorites,
        canEditFavorite = favoritesViewModel.canEdit && state.isBrowsable,
        userRepository = viewModel.userRepositoryPublic,
        dataSourceFactory = viewModel.mediaDataSourceFactory,
        currentUserPubkey = viewModel.currentUserPubkey(),
        onNavigateBack = onNavigateBack,
        onToggleFavorite = { favoritesViewModel.toggle(state.relayUrl) },
        onLoadOlder = viewModel::loadOlder,
        onOpenThread = onOpenThread,
        onOpenProfile = onOpenProfile,
        onLike = viewModel::like,
        onRepost = viewModel::repost,
        onQuote = onQuote,
        onShare = viewModel::share,
        onReply = onReply,
        getEventJson = viewModel::eventJson
    )
}

@Composable
internal fun RelayFeedContent(
    state: RelayFeedState,
    isFavorite: Boolean,
    canEditFavorite: Boolean,
    userRepository: UserRepository,
    dataSourceFactory: DataSource.Factory,
    currentUserPubkey: String?,
    onNavigateBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLoadOlder: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onLike: (Event, String, CustomEmoji?) -> Boolean,
    onRepost: (Event) -> Unit,
    onQuote: (Event) -> Unit,
    onShare: (Event) -> Unit,
    onReply: (Event) -> Unit,
    getEventJson: (Event) -> String,
    animateAvatars: Boolean = true
) {
    Scaffold(
        topBar = {
            UmbraTopAppBar(
                title = { Text(state.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onNavigateBack) },
                actions = {
                    if (canEditFavorite) FavoriteRelayButton(isFavorite = isFavorite, onToggle = onToggleFavorite)
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!state.isBrowsable) {
                EmptyState(
                    title = stringResource(R.string.relay_feed_not_browsable),
                    message = stringResource(R.string.relay_feed_not_browsable_message),
                    modifier = Modifier.fillMaxSize()
                )
                return@Column
            }
            if (state.notes.isEmpty()) {
                RelayFeedHeader(state)
                val (title, message) = when {
                    state.connection == RelayFeedConnection.UNREACHABLE ->
                        R.string.relay_feed_unreachable to R.string.relay_feed_unreachable_message
                    state.isLoading -> R.string.relay_feed_loading to R.string.relay_feed_empty_message
                    else -> R.string.relay_feed_empty to R.string.relay_feed_empty_message
                }
                EmptyState(
                    title = stringResource(title, state.name),
                    message = stringResource(message),
                    modifier = Modifier.fillMaxSize()
                )
                return@Column
            }
            val listState = rememberLazyListState()
            LoadMoreEffect(
                listState = listState,
                itemCount = state.notes.size + 1,
                enabled = !state.isLoadingMore && !state.olderExhausted,
                onLoadMore = onLoadOlder
            )
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "header", contentType = "header") { RelayFeedHeader(state) }
                items(state.notes, key = { it.event.id }, contentType = { "note" }) { note ->
                    EventCard(
                        event = note.event,
                        userProfile = state.profiles[note.event.pubkey.lowercase()],
                        userRepository = userRepository,
                        torDataSourceFactory = dataSourceFactory,
                        currentUserPubkey = currentUserPubkey,
                        onEventClick = { onOpenThread(it.id) },
                        onProfileClick = onOpenProfile,
                        onLike = onLike,
                        onRepost = onRepost,
                        onQuote = onQuote,
                        onShare = onShare,
                        onReply = onReply,
                        onEventReferenceClick = onOpenThread,
                        getEventJson = getEventJson,
                        animateAvatars = animateAvatars,
                        fallbackContentWarning = if (note.veiled) NsfwWarning else null
                    )
                }
                if (state.isLoadingMore) {
                    item(key = "loading-more", contentType = "loading") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            LoadingSpinner(size = 20.dp, strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}

/** Top-bar star that adds a relay to the user's favourite relays (NIP-51 kind 10012) or takes it off. */
@Composable
internal fun FavoriteRelayButton(isFavorite: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
            contentDescription = stringResource(if (isFavorite) R.string.relay_feed_unfavorite_cd else R.string.relay_feed_favorite_cd),
            tint = if (isFavorite) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * The relay's address in mono and where the page's connection stands. A relay outside the user's
 * list says so: the page dialed it just for reading, and closes that connection on leaving.
 */
@Composable
private fun RelayFeedHeader(state: RelayFeedState) {
    val (dot, label) = when (state.connection) {
        RelayFeedConnection.CONNECTED -> UmbraTheme.colors.secure to R.string.relay_feed_status_connected
        RelayFeedConnection.CONNECTING -> UmbraTheme.colors.caution to R.string.relay_feed_status_connecting
        RelayFeedConnection.UNREACHABLE -> MaterialTheme.colorScheme.error to R.string.relay_feed_status_unreachable
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = state.relayUrl,
            style = MonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            Text(
                text = if (state.isInRelayList) {
                    stringResource(label)
                } else {
                    stringResource(R.string.relay_feed_status_visit, stringResource(label))
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
