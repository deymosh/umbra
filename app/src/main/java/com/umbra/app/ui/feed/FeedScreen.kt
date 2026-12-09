package com.umbra.app.ui.feed

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.umbra.app.ui.auth.LoginViewModel
import com.umbra.app.ui.nav.AppNavigator
import com.umbra.app.ui.nav.OnTabReselect
import androidx.compose.material3.ExperimentalMaterial3Api
import com.umbra.app.R
import com.umbra.app.ui.auth.rememberPrivacyLogout
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip25.ReactionEmoji
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.ui.common.resolve
import com.umbra.app.ui.components.EmptyState
import androidx.compose.foundation.border
import com.umbra.app.ui.components.ErrorBanner
import com.umbra.app.ui.components.NotesTimelineContainer
import com.umbra.app.ui.components.buildThreadDepthByEventId
import com.umbra.app.ui.components.notesFeedSection
import com.umbra.app.ui.components.UmbraPullToRefreshBox
import com.umbra.app.ui.components.UmbraTabRow
import com.umbra.app.domain.feed.FeedTimeline
import kotlinx.coroutines.delay
import com.umbra.app.ui.components.shareEventUrl
import com.umbra.app.ui.common.ImmutableMapSnapshot
import com.umbra.app.ui.common.awaitViewportPrefetchQuietWindow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow


private fun ImmutableMapSnapshot<String, UserProfile>.profileFor(pubkey: String?): UserProfile? {
    if (pubkey.isNullOrBlank()) return null
    return this[pubkey] ?: this[pubkey.lowercase()]
}

/**
 * Main feed screen
 * Displays Nostr events from configured relays
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    navigator: AppNavigator,
    viewModel: FeedViewModel,
    loginViewModel: LoginViewModel,
    feedSourceViewModel: FeedSourceViewModel = hiltViewModel()
) {
    val feedState by viewModel.feedState.collectAsStateWithLifecycle()
    val feedSwitcher by feedSourceViewModel.state.collectAsStateWithLifecycle()
    var showFeedSwitcher by rememberSaveable { mutableStateOf(false) }
    val reactionEmojis by viewModel.reactionEmojis.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val timeline by viewModel.timeline.collectAsStateWithLifecycle()
    // One list per tab, so switching back returns to where the user was reading.
    val notesListState = rememberLazyListState()
    val conversationsListState = rememberLazyListState()
    val listState = if (timeline == FeedTimeline.NOTES) notesListState else conversationsListState
    val lifecycleOwner = LocalLifecycleOwner.current
    // Merges in quoted events resolved by viewport prefetch (see FeedViewModel.
    // prefetchViewportImages) that aren't part of the feed's own visible list — otherwise a
    // quote of a note outside the feed never resolves to an inline QuotedNoteCard even after
    // it's been fetched.
    val eventsById = remember(feedState.events, feedState.resolvedQuotedEvents) {
        feedState.events.associateBy { it.id } + feedState.resolvedQuotedEvents.toMap()
    }
    val currentNavigator by rememberUpdatedState(navigator)
    val onLike = remember(viewModel) {
        { event: Event, content: String, emoji: CustomEmoji? -> viewModel.likeEvent(event, content, emoji) }
    }
    val onAddReactionEmoji = remember(viewModel) { { emoji: ReactionEmoji -> viewModel.addReactionEmoji(emoji) } }
    val onRemoveReactionEmoji = remember(viewModel) { { key: String -> viewModel.removeReactionEmoji(key) } }
    val onRepost = remember(viewModel) { { event: Event -> viewModel.repostEvent(event) } }
    val onShare = remember(viewModel) { { event: Event -> viewModel.shareEvent(event) } }
    val onDelete = remember(viewModel) { { event: Event -> viewModel.deleteEvent(event) } }
    val onMute = remember(viewModel) { { pubkey: String -> viewModel.muteUser(pubkey) } }
    val getUrlMetadata = remember(viewModel) { { url: String -> viewModel.getUrlMetadata(url) } }
    val getEventJson = remember(viewModel) { { event: Event -> viewModel.getEventJson(event) } }
    // Remembered so a fresh lambda identity here doesn't defeat EventCard's recomposition-skip
    // on every feedState emission (engagement counts, etc. that don't touch profiles) — mirrors
    // onLike/onRepost/etc. above.
    val profileForPubkey = remember(feedState.profiles) { { pubkey: String -> feedState.profiles.profileFor(pubkey) } }
    val logout = rememberPrivacyLogout(navigator, loginViewModel)
    val panicWipeEnabled by loginViewModel.panicWipeEnabled.collectAsStateWithLifecycle()
    // Permanently stable (remember with no keys) — `feedState`/`currentNavigator` are
    // delegated State reads, so referencing them *inside* these lambda bodies (rather than
    // capturing a snapshot via a remember key) always sees the latest value without needing a
    // fresh lambda instance. Previously these were built as raw inline lambdas at the
    // notesFeedSection() call site below, recreated on every feedState emission (a new note, a
    // reaction count changing, a profile updating, anywhere in the feed) — same recomposition-
    // skip-defeating issue already fixed for onLike/onRepost/getQuotedEvent/etc., just not yet
    // applied to these.
    val isLikedForEvent = remember { { eventId: String -> feedState.interactions[eventId]?.liked ?: false } }
    val isRepostedForEvent = remember { { eventId: String -> feedState.interactions[eventId]?.shared ?: false } }
    val isPinnedForEvent = remember { { eventId: String -> feedState.pinnedEventIds.contains(eventId) } }
    val onEventClickStable = remember { { event: Event -> currentNavigator.openThread(event.id) } }
    val onProfileClickStable = remember { { pubkey: String -> currentNavigator.openProfile(pubkey) } }
    val onEventReferenceClickStable = remember { { eventId: String -> currentNavigator.openThread(eventId) } }
    val onReplyStable = remember {
        { event: Event ->
            currentNavigator.reply(event.id)
            viewModel.replyToEvent(event)
        }
    }
    val onQuoteStable = remember {
        { event: Event -> currentNavigator.quote(event.id) }
    }
    val onPinStable = remember(viewModel) { { event: Event -> viewModel.togglePin(event) } }
    // Right after a tab switch the state still carries the old tab's notes until the new query
    // emits; they must not land in the new tab's list (its keyed scroll position would follow them).
    val showsSelectedTimeline = feedState.timeline == timeline
    val filteredEvents = remember(feedState.events, showsSelectedTimeline) {
        if (showsSelectedTimeline) feedState.events else emptyList()
    }
    val threadDepthByEventId = remember(filteredEvents, eventsById) {
        buildThreadDepthByEventId(filteredEvents, eventsById)
    }
    val latestFilteredEvents by rememberUpdatedState(filteredEvents)
    val shouldLoadMore by remember(filteredEvents, listState, feedState.isLoading, feedState.isLoadingMore) {
        derivedStateOf {
            if (feedState.isLoading || feedState.isLoadingMore) return@derivedStateOf false
            // A list shorter than the screen never scrolls, so the "near the end" check below
            // is the only thing that can ask for more — it must not wait for a minimum size.
            if (filteredEvents.isEmpty()) return@derivedStateOf false
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            lastVisible >= (filteredEvents.lastIndex - 4)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshTorStatus()
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) viewModel.loadOlderFeed()
    }
    // An empty feed has no "near the end" to scroll to: once it has had a moment to fill from the
    // live REQ, page back from there instead (the view model widens each empty page).
    val pageBackFromEmpty = showsSelectedTimeline && filteredEvents.isEmpty() && !feedState.isLoading &&
        !feedState.isLoadingMore && !feedState.olderNotesExhausted
    LaunchedEffect(pageBackFromEmpty) {
        if (pageBackFromEmpty) {
            delay(EMPTY_FEED_SETTLE_MS)
            viewModel.loadOlderFeed()
        }
    }
    // Home tab re-tapped while the feed is showing.
    OnTabReselect { listState.scrollToTopImmediate() }
    // Index 0 with no offset: a fling passing through index 0 still carries an offset, so only a
    // real rest at the top reads as "at top".
    val isAtTop by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
    }
    // The newest note the user has seen at the top. Notes arriving above it while they read
    // further down don't move the list (rows are keyed), they're counted for the pill instead.
    var newestSeenNoteId by rememberSaveable { mutableStateOf<String?>(null) }
    var newestSeenConversationId by rememberSaveable { mutableStateOf<String?>(null) }
    val newestSeenEventId = if (timeline == FeedTimeline.NOTES) newestSeenNoteId else newestSeenConversationId
    // Read inside the long-lived snapshotFlow below, which must see the current tab's value.
    val latestNewestSeenEventId by rememberUpdatedState(newestSeenEventId)
    val newestEventId = filteredEvents.firstOrNull()?.id
    LaunchedEffect(isAtTop, newestEventId) {
        if (isAtTop && newestEventId != null) {
            if (timeline == FeedTimeline.NOTES) newestSeenNoteId = newestEventId else newestSeenConversationId = newestEventId
            viewModel.onFeedAtTop()
        }
    }
    // Resting at the very top, new notes slide in instead of piling up behind the pill: the keyed
    // list holds the previously-top note in place, so after a prepend that note sits exactly at the
    // viewport top but no longer at index 0 — a state only a prepend while at the top produces.
    // Scrolled down, the list stays put and the pill counts what arrived above.
    LaunchedEffect(listState) {
        snapshotFlow {
            val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
            first != null && first.index > 0 && first.offset == 0 &&
                first.key == latestNewestSeenEventId && !listState.isScrollInProgress
        }
            .distinctUntilChanged()
            .collect { slideIn -> if (slideIn) listState.scrollToItem(0) }
    }
    val newNotesAbove = remember(filteredEvents, newestSeenEventId) {
        newestSeenEventId?.let { seen -> filteredEvents.indexOfFirst { it.id == seen } }?.coerceAtLeast(0) ?: 0
    }
    LaunchedEffect(viewModel) {
        viewModel.shareUrlEffect.collect { url -> shareEventUrl(context, url) }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            val firstVisibleIndex = visibleItems.firstOrNull()?.index ?: 0
            val visibleCount = visibleItems.size
            firstVisibleIndex to visibleCount
        }
            .conflate()
            .distinctUntilChanged()
            .collectLatest { (firstVisibleIndex, visibleCount) ->
                if (!awaitViewportPrefetchQuietWindow(visibleCount)) return@collectLatest
                viewModel.prefetchViewportImages(
                    events = latestFilteredEvents,
                    firstVisibleIndex = firstVisibleIndex,
                    visibleCount = visibleCount
                )
            }
    }
    val currentPubkey = feedState.currentUserPubkey
    val currentProfile = feedState.currentUserProfile ?: feedState.profiles.profileFor(currentPubkey)

    // Amber sign round trips go through the single app-wide launcher (AppSessionEffects) now —
    // no per-screen launcher needed here.


    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        FeedTopBar(
            currentProfile = currentProfile,
            currentPubkey = currentPubkey,
            userRepository = viewModel.userRepositoryPublic,
            relayCount = feedState.relayCount,
            isConnected = feedState.isConnected,
            isTorConnected = feedState.isTorConnected,
            isTorStarting = feedState.torStatus == "STARTING_TOR",
            feedSwitcher = feedSwitcher,
            onSwitchFeed = { showFeedSwitcher = true },
            onAvatarClick = navigator::openDrawer,
            onStatusClick = { navigator.openRelays() },
            onTitleLongPress = if (panicWipeEnabled) logout else null
        )
        if (showFeedSwitcher) {
            // Another feed starts at its newest note, not at the old feed's scroll position.
            val switchTo = { select: () -> Unit ->
                select()
                scope.launch {
                    notesListState.scrollToTopImmediate()
                    conversationsListState.scrollToTopImmediate()
                }
                Unit
            }
            FeedSourceSheet(
                state = feedSwitcher,
                onSelectFilter = { id -> switchTo { feedSourceViewModel.selectFilter(id) } },
                onSelectFollowSet = { address -> switchTo { feedSourceViewModel.selectFollowSet(address) } },
                onSelectHashtag = { tag -> switchTo { feedSourceViewModel.selectHashtag(tag) } },
                onOpenRelay = navigator::openRelayFeed,
                onEditFeeds = navigator::openFeedFilters,
                onDismissRequest = { showFeedSwitcher = false }
            )
        }

        HomeTimelineTabs(
            selected = timeline,
            onSelect = viewModel::selectTimeline,
            onReselect = { scope.launch { listState.scrollToTopImmediate() } }
        )

        if (feedState.showFeedErrorBanner) {
            feedState.errorMessage?.let { message ->
                val bannerRelayId = feedState.errorRelayId
                val onBannerClick: (() -> Unit)? = if (bannerRelayId != null) {
                    { currentNavigator.openRelayDetails(bannerRelayId) }
                } else {
                    null
                }
                ErrorBanner(
                    message = message.resolve(context),
                    onDismiss = { viewModel.clearError() },
                    onClick = onBannerClick
                )
            }
        }

        if (filteredEvents.isEmpty()) {
            // No dedicated full-screen "Connecting to relays…" blocking state anymore — a
            // cold start with nothing cached yet used to sit on that spinner until relay
            // connections caught up (observed taking as long as ~120 relays connecting) —
            // showing whatever's available immediately and connecting in the background
            // avoids that wait entirely. The still-loading hint
            // is now a subtitle on the same empty state instead of gating what's shown.
            //
            // Pull to refresh works on an empty feed too: it is where asking again matters most.
            val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
            UmbraPullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = viewModel::refreshFeed,
                modifier = Modifier.weight(1f).fillMaxSize()
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "empty", contentType = "empty") {
                        Box(Modifier.fillParentMaxSize()) {
                            // Nothing to say while the other tab's notes are being swapped out.
                            if (showsSelectedTimeline) {
                                FeedEmptyState(
                                    timeline = timeline,
                                    isConnecting = feedState.isLoading,
                                    isSearchingOlder = feedState.isLoadingMore,
                                    nothingFound = feedState.olderNotesExhausted,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val showScrollToTop by remember(listState) {
                derivedStateOf { listState.firstVisibleItemIndex > 5 }
            }
            val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
            UmbraPullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = viewModel::refreshFeed,
                modifier = Modifier.weight(1f).fillMaxSize()
            ) {
                NotesTimelineContainer(
                    listState = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(0.dp),
                    listHorizontalPadding = 0.dp,
                    listVerticalPadding = 0.dp,
                    verticalArrangement = Arrangement.Top,
                    topOverlay = {
                        ScrollToTopPill(
                            visible = showScrollToTop || newNotesAbove > 0,
                            newNotesCount = newNotesAbove,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp),
                            onClick = { scope.launch { listState.scrollToTopImmediate() } }
                        )
                    }
                ) {
                        notesFeedSection(
                            notes = filteredEvents,
                            eventsById = eventsById,
                            threadDepthByEventId = threadDepthByEventId,
                            profileForPubkey = profileForPubkey,
                            userRepository = viewModel.userRepositoryPublic,
                            replyCounts = feedState.replyCounts,
                            reactionCounts = feedState.reactionCounts,
                            repostCounts = feedState.repostCounts,
                            zapSatsForEvent = feedState.zapSats,
                            repostedByPubkeyForEvent = feedState.repostedByPubkeys,
                            repostedAtForEvent = feedState.repostedAtByEvent,
                            repostEventForEvent = feedState.repostEventByEvent,
                            pendingReposts = feedState.pendingReposts,
                            isLoading = false,
                            isLoadingMore = feedState.isLoadingMore,
                            noOlderNotesFound = feedState.olderNotesExhausted,
                            notesHeaderText = null,
                            emptyTitle = null,
                            showBottomSpacer = true,
                            torDataSourceFactory = viewModel.mediaCacheDataSourceFactory,
                            isLikedForEvent = isLikedForEvent,
                            isRepostedForEvent = isRepostedForEvent,
                            onEventClick = onEventClickStable,
                            onLike = onLike,
                            reactionEmojis = reactionEmojis,
                            onAddReactionEmoji = onAddReactionEmoji,
                            onRemoveReactionEmoji = onRemoveReactionEmoji,
                            onRepost = onRepost,
                            onQuote = onQuoteStable,
                            onShare = onShare,
                            onReply = onReplyStable,
                            onProfileClick = onProfileClickStable,
                            onEventReferenceClick = onEventReferenceClickStable,
                            currentUserPubkey = feedState.currentUserPubkey,
                            onDelete = onDelete,
                            onMute = onMute,
                            isPinnedForEvent = isPinnedForEvent,
                            onPin = onPinStable,
                            getUrlMetadata = getUrlMetadata,
                            getEventJson = getEventJson
                        )
                }
            }
        }
    }
}

/** Notes (top-level posts) and Conversations (replies) tabs under Home's top bar. */
@Composable
internal fun HomeTimelineTabs(
    selected: FeedTimeline,
    onSelect: (FeedTimeline) -> Unit,
    onReselect: () -> Unit = {}
) {
    UmbraTabRow(
        labels = FeedTimeline.entries.map { stringResource(it.label()) },
        selectedIndex = FeedTimeline.entries.indexOf(selected),
        onSelect = { onSelect(FeedTimeline.entries[it]) },
        onReselect = onReselect
    )
}

private fun FeedTimeline.label(): Int = when (this) {
    FeedTimeline.NOTES -> R.string.home_tab_notes
    FeedTimeline.CONVERSATIONS -> R.string.home_tab_conversations
}

/** Home with nothing to show: still connecting, paging further back, or nothing in the span searched. */
@Composable
internal fun FeedEmptyState(
    timeline: FeedTimeline,
    isConnecting: Boolean,
    isSearchingOlder: Boolean,
    nothingFound: Boolean,
    modifier: Modifier = Modifier
) {
    EmptyState(
        title = stringResource(
            if (timeline == FeedTimeline.NOTES) R.string.no_events_yet else R.string.no_conversations_yet
        ),
        message = when {
            isConnecting -> stringResource(R.string.connecting_relays)
            nothingFound -> stringResource(R.string.feed_empty_nothing_found)
            isSearchingOlder -> stringResource(R.string.feed_empty_searching_older)
            else -> null
        },
        modifier = modifier
    )
}

// Long enough for a newly chosen feed's live REQ to answer over Tor before paging back.
private const val EMPTY_FEED_SETTLE_MS = 4_000L

@Composable
private fun ScrollToTopPill(
    modifier: Modifier = Modifier,
    visible: Boolean,
    newNotesCount: Int,
    onClick: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shadowElevation = 8.dp,
            modifier = Modifier
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
                .clip(CircleShape)
                .clickable(onClick = onClick)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (newNotesCount > 0) {
                        pluralStringResource(R.plurals.feed_new_notes, newNotesCount, newNotesCount)
                    } else {
                        stringResource(R.string.back_to_top)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private suspend fun LazyListState.scrollToTopImmediate() {
    scrollToItem(0)
}

