package com.umbra.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.datasource.DataSource
import com.umbra.app.R
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip21.NostrUriEntity
import com.umbra.app.domain.nip21.stripNostrUriPrefix
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.search.HashtagSuggestion
import com.umbra.app.domain.search.MIN_SEARCH_QUERY_LENGTH
import com.umbra.app.ui.components.EmptyState
import com.umbra.app.ui.components.PersonRow
import com.umbra.app.ui.components.privateKeyboardOptions
import com.umbra.app.ui.components.shareEventUrl
import com.umbra.app.ui.components.truncatePublicKey
import com.umbra.app.ui.feed.EventCard
import com.umbra.app.ui.nav.AppNavigator
import com.umbra.app.ui.nav.OnTabReselect
import com.umbra.app.ui.theme.MonoStyle
import com.umbra.app.ui.theme.UmbraTheme

/**
 * The Search tab's root. Relay searches run while it is started (on screen), so leaving the tab
 * or opening a result closes them; re-tapping the tab jumps back to the top and focuses the field.
 */
@Composable
fun SearchScreen(navigator: AppNavigator, viewModel: SearchViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val listStates = SearchSection.entries.associateWith { rememberLazyListState() }

    LifecycleStartEffect(viewModel) {
        viewModel.setOnScreen(true)
        onStopOrDispose { viewModel.setOnScreen(false) }
    }
    LaunchedEffect(viewModel) {
        viewModel.shareUrl.collect { url -> shareEventUrl(context, url) }
    }
    OnTabReselect {
        listStates.getValue(state.section).scrollToItem(0)
        focusRequester.requestFocus()
        keyboard?.show()
    }

    SearchContent(
        state = state,
        listState = listStates.getValue(state.section),
        focusRequester = focusRequester,
        userRepository = viewModel.userRepositoryPublic,
        torDataSourceFactory = viewModel.mediaDataSourceFactory,
        currentUserPubkey = viewModel.currentUserPubkey(),
        onQueryChange = viewModel::setQuery,
        onSubmit = viewModel::commitQuery,
        onSelectSection = viewModel::selectSection,
        onUseRecent = viewModel::useRecent,
        onRemoveRecent = viewModel::removeRecent,
        onClearRecent = viewModel::clearRecent,
        onOpenDirectTarget = { target ->
            viewModel.openDirectTarget(target)
            when (target) {
                is NostrUriEntity.Profile -> navigator.openProfile(target.pubkey)
                // The identifier itself, not the bare id: the thread screen reads a nevent's relay
                // hints and asks those relays directly for this lookup.
                is NostrUriEntity.Note -> navigator.openThread(stripNostrUriPrefix(state.query))
                is NostrUriEntity.Address -> Unit
            }
        },
        onOpenProfile = { pubkey ->
            viewModel.commitQuery()
            navigator.openProfile(pubkey)
        },
        onOpenThread = { eventId ->
            viewModel.commitQuery()
            navigator.openThread(eventId)
        },
        onOpenHashtag = { tag ->
            viewModel.commitQuery()
            navigator.openHashtag(tag)
        },
        onReply = { navigator.reply(it.id) },
        onQuote = { navigator.quote(it.id) },
        onLike = viewModel::like,
        onRepost = viewModel::repost,
        onShare = viewModel::share,
        getEventJson = viewModel::eventJson
    )
}

/** Stateless layout of the Search tab, so every state can be snapshotted. */
@Composable
fun SearchContent(
    state: SearchState,
    userRepository: UserRepository,
    torDataSourceFactory: DataSource.Factory,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    focusRequester: FocusRequester = remember { FocusRequester() },
    currentUserPubkey: String? = null,
    animateAvatars: Boolean = true,
    onSubmit: () -> Unit = {},
    onSelectSection: (SearchSection) -> Unit = {},
    onUseRecent: (String) -> Unit = {},
    onRemoveRecent: (String) -> Unit = {},
    onClearRecent: () -> Unit = {},
    onOpenDirectTarget: (NostrUriEntity) -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    onOpenThread: (String) -> Unit = {},
    onOpenHashtag: (String) -> Unit = {},
    onReply: (Event) -> Unit = {},
    onQuote: (Event) -> Unit = {},
    onLike: (Event, String, CustomEmoji?) -> Boolean = { _, _, _ -> false },
    onRepost: (Event) -> Unit = {},
    onShare: (Event) -> Unit = {},
    getEventJson: (Event) -> String = { "" }
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        SearchField(
            query = state.query,
            onQueryChange = onQueryChange,
            onSubmit = {
                keyboard?.hide()
                onSubmit()
            },
            focusRequester = focusRequester
        )
        val directTarget = state.directTarget
        when {
            state.query.isBlank() -> RecentSearches(
                recent = state.recent,
                onUse = onUseRecent,
                onRemove = onRemoveRecent,
                onClear = onClearRecent
            )
            directTarget != null -> DirectTargetRow(
                target = directTarget,
                identifier = state.query.trim(),
                onClick = { onOpenDirectTarget(directTarget) }
            )
            else -> {
                SearchSectionTabs(selected = state.section, onSelect = onSelectSection)
                val query = state.query.trim()
                val tooShort = query.length < MIN_SEARCH_QUERY_LENGTH
                when (state.section) {
                    SearchSection.People -> if (tooShort || state.people.isEmpty()) {
                        NoResults(query, tooShort)
                    } else {
                        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(state.people, key = { it.pubkey }, contentType = { "person" }) { profile ->
                                PersonRow(
                                    pubkey = profile.pubkey,
                                    profile = profile,
                                    onClick = { onOpenProfile(profile.pubkey) },
                                    userRepository = userRepository
                                )
                            }
                        }
                    }
                    SearchSection.Notes -> if (tooShort || state.notes.isEmpty()) {
                        NoResults(query, tooShort)
                    } else {
                        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(state.notes, key = { it.id }, contentType = { "note" }) { note ->
                                EventCard(
                                    event = note,
                                    userProfile = state.noteAuthors[note.pubkey.lowercase()],
                                    userRepository = userRepository,
                                    torDataSourceFactory = torDataSourceFactory,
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
                                    animateAvatars = animateAvatars
                                )
                            }
                        }
                    }
                    SearchSection.Hashtags -> if (state.hashtags.isEmpty()) {
                        EmptyState(
                            title = stringResource(R.string.search_no_results, query),
                            message = stringResource(R.string.search_hashtag_hint)
                        )
                    } else {
                        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(state.hashtags, key = { it.tag }, contentType = { "hashtag" }) { suggestion ->
                                HashtagRow(suggestion, onClick = { onOpenHashtag(suggestion.tag) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The pill-shaped query field at the top of the Search tab. */
@Composable
internal fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .focusRequester(focusRequester)
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = privateKeyboardOptions(KeyboardOptions(imeAction = ImeAction.Search)),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        placeholder = {
            Text(
                stringResource(R.string.search_placeholder),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.search_clear_query),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            null
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
private fun RecentSearches(
    recent: List<String>,
    onUse: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit
) {
    if (recent.isEmpty()) {
        EmptyState(
            title = stringResource(R.string.search_empty_title),
            message = stringResource(R.string.search_empty_message)
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "header", contentType = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.search_recent),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onClear) {
                    Text(stringResource(R.string.search_recent_clear), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        items(recent, key = { it }, contentType = { "recent" }) { query ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onUse(query) }
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = query,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { onRemove(query) }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.search_recent_remove_cd, query),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/** A pasted npub/nprofile/note/nevent: one row that opens it, instead of searching for the text. */
@Composable
private fun DirectTargetRow(target: NostrUriEntity, identifier: String, onClick: () -> Unit) {
    val isProfile = target is NostrUriEntity.Profile
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isProfile) Icons.Outlined.Person else Icons.AutoMirrored.Outlined.Article,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(if (isProfile) R.string.search_open_profile else R.string.search_open_note),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = identifier.removePrefix("nostr:").truncatePublicKey(14, 8),
                style = MonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SearchSectionTabs(selected: SearchSection, onSelect: (SearchSection) -> Unit) {
    val selectedIndex = SearchSection.entries.indexOf(selected)
    PrimaryTabRow(
        selectedTabIndex = selectedIndex,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
        indicator = {
            TabRowDefaults.PrimaryIndicator(
                modifier = Modifier.tabIndicatorOffset(selectedIndex, matchContentSize = true),
                width = Dp.Unspecified,
                color = UmbraTheme.colors.corona
            )
        },
        divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
    ) {
        SearchSection.entries.forEach { section ->
            Tab(
                selected = section == selected,
                onClick = { onSelect(section) },
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { Text(stringResource(section.label()), style = MaterialTheme.typography.titleSmall) }
            )
        }
    }
}

private fun SearchSection.label(): Int = when (this) {
    SearchSection.People -> R.string.search_section_people
    SearchSection.Notes -> R.string.search_section_notes
    SearchSection.Hashtags -> R.string.search_section_hashtags
}

@Composable
private fun HashtagRow(suggestion: HashtagSuggestion, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("#") }
                append(suggestion.tag)
            },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (suggestion.followed) {
            Text(
                text = stringResource(R.string.search_hashtag_followed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NoResults(query: String, tooShort: Boolean) {
    if (tooShort) {
        EmptyState(title = stringResource(R.string.search_keep_typing))
    } else {
        EmptyState(
            title = stringResource(R.string.search_no_results, query),
            message = stringResource(R.string.search_nip50_notice)
        )
    }
}
