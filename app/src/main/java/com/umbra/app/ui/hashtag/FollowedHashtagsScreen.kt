package com.umbra.app.ui.hashtag

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.umbra.app.R
import com.umbra.app.ui.components.InlineAddField
import com.umbra.app.ui.components.SettingsGroup
import com.umbra.app.ui.components.UmbraTopAppBar
import com.umbra.app.ui.components.UmbraTopAppBarDefaults

@Composable
fun FollowedHashtagsScreen(
    viewModel: FollowedHashtagsViewModel,
    onNavigateBack: () -> Unit,
    onOpenHashtag: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FollowedHashtagsContent(
        state = state,
        onNavigateBack = onNavigateBack,
        onOpenHashtag = onOpenHashtag,
        onFollow = viewModel::follow,
        onUnfollow = viewModel::unfollow
    )
}

/** The followed hashtags as rows that open each tag, with Unfollow and a field to follow more. */
@Composable
internal fun FollowedHashtagsContent(
    state: FollowedHashtagsState,
    onNavigateBack: () -> Unit,
    onOpenHashtag: (String) -> Unit,
    onFollow: (String) -> Unit,
    onUnfollow: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    Scaffold(
        topBar = {
            UmbraTopAppBar(
                title = { Text(stringResource(R.string.followed_hashtags_title)) },
                navigationIcon = { UmbraTopAppBarDefaults.BackNavigationIcon(onClick = onNavigateBack) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item(key = "intro") {
                Text(
                    stringResource(R.string.followed_hashtags_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
            }
            item(key = "tags") {
                SettingsGroup {
                    if (state.tags.isEmpty() && !state.isLoading) {
                        Text(
                            stringResource(R.string.followed_hashtags_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                        if (state.canEdit) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    state.tags.forEachIndexed { index, followed ->
                        FollowedHashtagRow(
                            followed = followed,
                            canEdit = state.canEdit,
                            onOpen = { onOpenHashtag(followed.tag) },
                            onUnfollow = { onUnfollow(followed.tag) }
                        )
                        if (index < state.tags.lastIndex || state.canEdit) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                    if (state.canEdit) {
                        InlineAddField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = stringResource(R.string.add_hashtag_placeholder),
                            onAdd = { onFollow(input); input = "" },
                            prefix = "#"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowedHashtagRow(
    followed: FollowedHashtag,
    canEdit: Boolean,
    onOpen: () -> Unit,
    onUnfollow: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("#") }
                append(followed.tag)
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp)
        )
        when {
            !followed.listed -> Text(
                stringResource(R.string.followed_hashtags_from_set),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            canEdit -> TextButton(onClick = onUnfollow) { Text(stringResource(R.string.hashtag_unfollow)) }
        }
    }
}
