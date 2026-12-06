package com.umbra.app.ui.hashtag

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
import com.umbra.app.ui.theme.UmbraTheme

/**
 * Opens the feed for a hashtag. Provided once at the navigation root so every note card — feed,
 * thread, profile, notifications — gets tappable hashtags without each screen wiring it.
 */
val LocalHashtagNavigator = compositionLocalOf<((String) -> Unit)?> { null }

// The reveal card's reason for an #nsfw note on a hashtag page while the feed hides NSFW.
private val NsfwWarning = ContentWarning(reason = "#$NSFW_HASHTAG")

@Composable
fun HashtagScreen(
    viewModel: HashtagViewModel,
    onNavigateBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onReply: (Event) -> Unit,
    onQuote: (Event) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.shareUrl.collect { url -> shareEventUrl(context, url) }
    }
    HashtagContent(
        state = state,
        userRepository = viewModel.userRepositoryPublic,
        dataSourceFactory = viewModel.mediaDataSourceFactory,
        currentUserPubkey = viewModel.currentUserPubkey(),
        onNavigateBack = onNavigateBack,
        onToggleFollow = viewModel::toggleFollow,
        onToggleMute = viewModel::toggleMute,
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
internal fun HashtagContent(
    state: HashtagState,
    userRepository: UserRepository,
    dataSourceFactory: DataSource.Factory,
    currentUserPubkey: String?,
    onNavigateBack: () -> Unit,
    onToggleFollow: () -> Unit,
    onToggleMute: () -> Unit,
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
            HashtagTopBar(
                tag = state.tag,
                isFollowed = state.isFollowed,
                isMuted = state.isMuted,
                canEdit = state.canEdit,
                onNavigateBack = onNavigateBack,
                onToggleFollow = onToggleFollow,
                onToggleMute = onToggleMute
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.isMuted) {
                EmptyState(
                    title = stringResource(R.string.hashtag_muted_title, state.tag),
                    message = stringResource(R.string.hashtag_muted_message),
                    actionLabel = if (state.canEdit) stringResource(R.string.hashtag_unmute) else null,
                    onAction = if (state.canEdit) onToggleMute else null,
                    modifier = Modifier.fillMaxSize()
                )
                return@Column
            }
            if (state.notes.isEmpty()) {
                EmptyState(
                    title = stringResource(if (state.isLoading) R.string.hashtag_loading else R.string.hashtag_empty, state.tag),
                    message = stringResource(R.string.hashtag_empty_message),
                    modifier = Modifier.fillMaxSize()
                )
                return@Column
            }
            val listState = rememberLazyListState()
            LoadMoreEffect(
                listState = listState,
                itemCount = state.notes.size,
                enabled = !state.isLoadingMore && !state.olderExhausted,
                onLoadMore = onLoadOlder
            )
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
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

/**
 * The hashtag as the title, a button to follow it into the user's feed (NIP-51 interests) and a
 * menu to mute it everywhere (NIP-51 mute list). Both need a signer, so read-only sessions get
 * neither.
 */
@Composable
internal fun HashtagTopBar(
    tag: String,
    isFollowed: Boolean,
    isMuted: Boolean,
    canEdit: Boolean,
    onNavigateBack: () -> Unit,
    onToggleFollow: () -> Unit,
    onToggleMute: () -> Unit
) {
    UmbraTopAppBar(
        title = {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("#") }
                    append(tag)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = { UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onNavigateBack) },
        actions = {
            if (canEdit) {
                // A muted tag shows nothing to follow; the page offers Unmute instead.
                if (!isMuted) {
                    Button(
                        onClick = onToggleFollow,
                        colors = if (isFollowed) {
                            ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                        } else {
                            ButtonDefaults.buttonColors(containerColor = UmbraTheme.colors.corona)
                        },
                        border = if (isFollowed) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text(
                            stringResource(if (isFollowed) R.string.hashtag_unfollow else R.string.hashtag_follow),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
                HashtagMenu(tag = tag, isMuted = isMuted, onToggleMute = onToggleMute)
            }
        }
    )
}

@Composable
private fun HashtagMenu(tag: String, isMuted: Boolean, onToggleMute: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.hashtag_menu_cd))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(if (isMuted) R.string.hashtag_unmute_tag else R.string.hashtag_mute_tag, tag)) },
                onClick = { open = false; onToggleMute() }
            )
        }
    }
}
