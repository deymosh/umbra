package com.umbra.app.ui.engagement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.umbra.app.R
import com.umbra.app.domain.engagement.Reactor
import com.umbra.app.domain.engagement.Zapper
import com.umbra.app.ui.components.CustomEmojiText
import com.umbra.app.ui.components.EmptyState
import com.umbra.app.ui.components.LoadingSpinner
import com.umbra.app.ui.components.PersonRow
import com.umbra.app.ui.components.UmbraBottomSheet
import com.umbra.app.ui.components.UmbraTabRow
import com.umbra.app.ui.theme.MonoStyle
import com.umbra.app.ui.theme.UmbraTheme
import com.umbra.app.ui.zap.formatSats

/** Opens the engagers sheet for a note on one of its lists. Null outside an [EngagersHost]. */
val LocalEngagersLauncher = staticCompositionLocalOf<((noteId: String, tab: EngagementTab) -> Unit)?> { null }

/**
 * Owns the one who-reacted / reposted / zapped sheet for everything below it: a note card opens
 * it through [LocalEngagersLauncher] instead of each screen wiring its own. [onOpenProfile] is
 * called after the sheet closes on a tapped person.
 */
@Composable
fun EngagersHost(onOpenProfile: (String) -> Unit, content: @Composable () -> Unit) {
    var request by remember { mutableStateOf<Pair<String, EngagementTab>?>(null) }
    CompositionLocalProvider(LocalEngagersLauncher provides { noteId, tab -> request = noteId to tab }) {
        content()
    }
    request?.let { (noteId, tab) ->
        EngagersSheet(
            noteId = noteId,
            tab = tab,
            onOpenProfile = { pubkey ->
                request = null
                onOpenProfile(pubkey)
            },
            onDismiss = { request = null }
        )
    }
}

@Composable
private fun EngagersSheet(
    noteId: String,
    tab: EngagementTab,
    onOpenProfile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val viewModel: EngagersViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(noteId, tab) { viewModel.open(noteId, tab) }
    UmbraBottomSheet(
        onDismissRequest = {
            viewModel.close()
            onDismiss()
        },
        skipPartiallyExpanded = true
    ) {
        EngagersContent(
            state = state,
            onSelectTab = viewModel::selectTab,
            onOpenProfile = { pubkey ->
                viewModel.close()
                onOpenProfile(pubkey)
            }
        )
    }
}

/** Stateless sheet body: the three tabs and the selected list. */
@Composable
internal fun EngagersContent(
    state: EngagersUiState,
    onSelectTab: (EngagementTab) -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val tabs = EngagementTab.entries
    Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
        UmbraTabRow(
            labels = tabs.map { tab -> tabLabel(tab, state.engagers.countFor(tab)) },
            selectedIndex = tabs.indexOf(state.tab),
            onSelect = { onSelectTab(tabs[it]) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
        // A fixed-height list keeps the sheet from jumping as tabs of different lengths swap in.
        Box(modifier = Modifier.fillMaxWidth().height(LIST_HEIGHT)) {
            val count = state.engagers.countFor(state.tab)
            when {
                count == 0 && state.loading -> LoadingSpinner(size = 28.dp, modifier = Modifier.align(Alignment.Center))
                count == 0 -> EmptyState(title = stringResource(emptyTitle(state.tab)))
                else -> EngagerList(state, onOpenProfile)
            }
        }
    }
}

@Composable
private fun EngagerList(state: EngagersUiState, onOpenProfile: (String) -> Unit) {
    val engagers = state.engagers
    LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
        when (state.tab) {
            EngagementTab.REACTIONS -> items(engagers.reactions, key = { "r:${it.pubkey}" }) { reactor ->
                PersonRow(
                    pubkey = reactor.pubkey,
                    profile = state.profiles[reactor.pubkey],
                    onClick = { onOpenProfile(reactor.pubkey) },
                    trailing = { ReactionMark(reactor) }
                )
            }
            EngagementTab.REPOSTS -> items(engagers.reposts, key = { "p:${it.pubkey}" }) { reposter ->
                PersonRow(
                    pubkey = reposter.pubkey,
                    profile = state.profiles[reposter.pubkey],
                    onClick = { onOpenProfile(reposter.pubkey) }
                )
            }
            EngagementTab.ZAPS -> {
                val (verified, unverified) = engagers.zaps.partition { it.verified }
                items(verified, key = { "z:${it.receiptId}" }) { zapper ->
                    ZapperRow(zapper, state, onOpenProfile)
                }
                if (unverified.isNotEmpty()) {
                    item(key = "unverified-header") { UnverifiedHeader() }
                    items(unverified, key = { "z:${it.receiptId}" }) { zapper ->
                        ZapperRow(zapper, state, onOpenProfile)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionMark(reactor: Reactor) {
    Box(modifier = Modifier.padding(end = 12.dp).widthIn(max = 96.dp), contentAlignment = Alignment.Center) {
        when {
            reactor.isLike -> Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = stringResource(R.string.liked_cd),
                tint = UmbraTheme.colors.like,
                modifier = Modifier.size(20.dp)
            )
            reactor.emoji != null -> CustomEmojiText(
                text = reactor.content,
                customEmojis = mapOf(reactor.emoji.shortcode to reactor.emoji.url),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            else -> Text(
                text = reactor.content,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ZapperRow(zapper: Zapper, state: EngagersUiState, onOpenProfile: (String) -> Unit) {
    // An anonymous zap's key is a throwaway, not the payer: no profile, nothing to open.
    PersonRow(
        pubkey = zapper.pubkey,
        profile = if (zapper.anonymous) null else state.profiles[zapper.pubkey],
        onClick = if (zapper.anonymous) null else ({ onOpenProfile(zapper.pubkey) }),
        name = if (zapper.anonymous) stringResource(R.string.engagers_anonymous) else null,
        // An unverified zap is shown, set back, so nothing claims a payment no one can check.
        modifier = if (zapper.verified) Modifier else Modifier.alpha(UNVERIFIED_ALPHA),
        subtitle = zapper.comment,
        trailing = {
            val amount = zapper.amountSats
            if (zapper.verified && amount != null) {
                Row(
                    modifier = Modifier.padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Outlined.Bolt, contentDescription = null, tint = UmbraTheme.colors.zap, modifier = Modifier.size(16.dp))
                    Text(
                        text = stringResource(R.string.engagers_zap_amount, formatSats(amount)),
                        style = MonoStyle,
                        color = UmbraTheme.colors.zap
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.engagers_unverified),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 12.dp)
                )
            }
        }
    )
}

@Composable
private fun UnverifiedHeader() {
    Column(modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            text = stringResource(R.string.engagers_unverified),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.engagers_unverified_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun tabLabel(tab: EngagementTab, count: Int): String {
    val name = stringResource(
        when (tab) {
            EngagementTab.REACTIONS -> R.string.engagers_tab_reactions
            EngagementTab.REPOSTS -> R.string.engagers_tab_reposts
            EngagementTab.ZAPS -> R.string.engagers_tab_zaps
        }
    )
    return if (count > 0) stringResource(R.string.engagers_tab_with_count, name, count) else name
}

private fun emptyTitle(tab: EngagementTab): Int = when (tab) {
    EngagementTab.REACTIONS -> R.string.engagers_empty_reactions
    EngagementTab.REPOSTS -> R.string.engagers_empty_reposts
    EngagementTab.ZAPS -> R.string.engagers_empty_zaps
}

private val LIST_HEIGHT = 420.dp
private const val UNVERIFIED_ALPHA = 0.6f
