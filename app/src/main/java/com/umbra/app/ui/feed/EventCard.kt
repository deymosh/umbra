package com.umbra.app.ui.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.SpeakerNotesOff
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.umbra.app.domain.nip56.ReportTarget
import com.umbra.app.domain.usecase.noteShareUrl
import com.umbra.app.ui.moderation.LocalModeration
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.media3.datasource.DataSource
import kotlinx.coroutines.launch
import com.umbra.app.R
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.nip25.ReactionEmoji
import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.nip36.ContentWarning
import com.umbra.app.domain.nip36.extractContentWarning
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.ui.components.ActionItem
import com.umbra.app.ui.components.ActionsBottomSheet
import com.umbra.app.ui.components.ConfirmDialog
import com.umbra.app.ui.components.ContentWarningPlaceholder
import com.umbra.app.ui.components.EmojiReactionPickerSheet
import com.umbra.app.ui.engagement.EngagementTab
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.umbra.app.ui.engagement.LocalEngagersLauncher
import com.umbra.app.ui.engagement.LocalOwnEngagement
import com.umbra.app.ui.components.ExternalUrlWarningDialog
import com.umbra.app.ui.components.NoteAuthorLine
import com.umbra.app.ui.components.NostrTextRenderer
import com.umbra.app.ui.components.PROFILE_MENTION_REGEX
import com.umbra.app.ui.components.QuotedNoteCard
import com.umbra.app.ui.components.RepostBanner
import com.umbra.app.ui.components.UnresolvedQuoteReferenceChip
import com.umbra.app.ui.components.encodeQuoteReferenceForClick
import com.umbra.app.ui.components.extractQuotedEventRefs
import com.umbra.app.ui.components.extractQuotedEventRefsFromContent
import com.umbra.app.ui.components.InlineMediaSegment
import com.umbra.app.ui.components.parseInlineMediaSegments
import com.umbra.app.ui.components.ReactionBar
import com.umbra.app.ui.components.ShowMoreLessToggle
import com.umbra.app.ui.components.TimeFormatter
import com.umbra.app.ui.components.media.UserAvatar
import com.umbra.app.ui.components.computeTextRenderMetrics
import com.umbra.app.ui.components.launchExternalUrl
import com.umbra.app.ui.components.launchLightningInvoice
import com.umbra.app.ui.hashtag.LocalHashtagNavigator
import com.umbra.app.ui.components.media.FullscreenImageDialog
import com.umbra.app.ui.components.media.ImageGalleryAttachment
import com.umbra.app.ui.components.media.ImageAttachment
import com.umbra.app.domain.nip68.extractPictureEvent
import com.umbra.app.domain.nip68.PictureEvent
import com.umbra.app.domain.nip71.VideoEvent
import com.umbra.app.domain.nip71.extractVideoEvent
import com.umbra.app.ui.components.media.FullscreenVideoDialogOptIn
import com.umbra.app.ui.components.media.SafeInlineVideoAttachment
import com.umbra.app.ui.readlater.LocalReadLater
import com.umbra.app.ui.bookmarks.LocalBookmarks
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import com.umbra.app.ui.zap.LocalZapLauncher
import com.umbra.app.ui.zap.ZapTarget
import com.umbra.app.ui.components.resolveEventReference
import com.umbra.app.ui.components.resolveProfileReference
import com.umbra.app.ui.components.truncatePublicKey
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import com.umbra.app.ui.common.toImmutableSnapshot
import com.umbra.app.ui.components.ZapCard
import com.umbra.app.domain.nip57.ZapReceiptDisplay
import com.umbra.app.domain.nip57.mapZapReceiptToDisplay
import com.umbra.app.domain.crypto.EventCrypto

/** Maps a kind-9735 event to its zap-card display model — cache-only, offline validation via
 * the real BIP-340 verifier (`EventCrypto` lives under data/crypto but in the domain.crypto
 * package). Shared by EventCard's zap body and its quote embeds. */
internal fun zapReceiptDisplayFor(event: Event): ZapReceiptDisplay? =
    mapZapReceiptToDisplay(event, EventCrypto::verifySignature)


internal fun normalizeNoteContentForDisplay(content: String): String = content.trim()

/**
 * The note menu's action list for [target] — save, pin, follow the author, copy (link, note id,
 * author npub, text, hex id, JSON), mute the author or the thread, report, delete — shared between
 * EventCard's own kebab and long-press (over the note) and the repost banner's kebab (over the
 * NIP-18 repost event itself, whose author is the reposter). [authorName] labels the follow row.
 */
@Composable
internal fun eventActionItems(
    target: Event,
    authorName: String,
    isPinned: Boolean,
    isCurrentUserEvent: Boolean,
    onPin: () -> Unit,
    onMute: () -> Unit,
    onDeleteRequest: () -> Unit,
    getEventJson: () -> String
): List<ActionItem> {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedIdToast = stringResource(R.string.share_copy_event_id_toast)
    val copiedContentToast = stringResource(R.string.share_copy_content_toast)
    val copiedNeventToast = stringResource(R.string.share_copy_nip19_toast)
    val copiedJsonToast = stringResource(R.string.share_copy_event_json_toast)
    val copiedLinkToast = stringResource(R.string.note_menu_copy_link_toast)
    val copiedNpubToast = stringResource(R.string.copy_npub_toast)
    val json = remember(target.id) { getEventJson() }
    val copy = { text: String, toast: String ->
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text))) }
        Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
        Unit
    }

    val readLater = LocalReadLater.current
    val bookmarks = LocalBookmarks.current
    val moderation = LocalModeration.current
    val isRepost = target.kind == Event.KIND_REPOST || target.kind == Event.KIND_GENERIC_REPOST
    return buildList {
        if (bookmarks != null) {
            val bookmarked = bookmarks.isBookmarked(target)
            add(
                ActionItem(
                    icon = if (bookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    label = stringResource(if (bookmarked) R.string.bookmark_remove else R.string.bookmark_add),
                    onClick = { bookmarks.toggle(target) }
                )
            )
            add(
                ActionItem(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    label = stringResource(R.string.bookmark_add_to_list),
                    onClick = { bookmarks.addToList(target) }
                )
            )
        }
        if (readLater != null) {
            val saved = readLater.isSaved(target.id)
            add(
                ActionItem(
                    icon = if (saved) Icons.Default.BookmarkRemove else Icons.Default.BookmarkAdd,
                    label = stringResource(if (saved) R.string.read_later_remove else R.string.read_later_add),
                    onClick = { readLater.toggle(target) }
                )
            )
        }
        add(
            ActionItem(
                icon = Icons.Default.PushPin,
                label = stringResource(if (isPinned) R.string.unpin_note_action else R.string.pin_note_action),
                onClick = onPin
            )
        )
        if (moderation != null && !isCurrentUserEvent) {
            val following = moderation.isFollowing(target.pubkey)
            add(
                ActionItem(
                    icon = if (following) Icons.Default.PersonRemove else Icons.Default.PersonAdd,
                    label = stringResource(if (following) R.string.note_menu_unfollow else R.string.note_menu_follow, authorName),
                    onClick = { moderation.toggleFollow(target.pubkey) }
                )
            )
        }
        add(
            ActionItem(
                icon = Icons.Default.Link,
                label = stringResource(R.string.note_menu_copy_link),
                onClick = { copy(noteShareUrl(target.id), copiedLinkToast) }
            )
        )
        add(
            ActionItem(
                icon = Icons.Default.ContentCopy,
                label = stringResource(R.string.share_copy_nip19),
                onClick = { copy(Bech32Encoder.encodeNevent(target.id), copiedNeventToast) }
            )
        )
        add(
            ActionItem(
                icon = Icons.Default.ContentCopy,
                label = stringResource(R.string.note_menu_copy_npub),
                onClick = { copy(Bech32Encoder.encodeNpub(target.pubkey), copiedNpubToast) }
            )
        )
        if (target.content.isNotBlank() && !isRepost) {
            add(
                ActionItem(
                    icon = Icons.Default.ContentCopy,
                    label = stringResource(R.string.share_copy_content),
                    onClick = { copy(target.content, copiedContentToast) }
                )
            )
        }
        add(
            ActionItem(
                icon = Icons.Default.ContentCopy,
                label = stringResource(R.string.share_copy_id),
                onClick = { copy(target.id, copiedIdToast) }
            )
        )
        if (json.isNotBlank()) {
            add(
                ActionItem(
                    icon = Icons.Default.ContentCopy,
                    label = stringResource(R.string.share_copy_json),
                    onClick = { copy(json, copiedJsonToast) }
                )
            )
        }
        if (!isCurrentUserEvent) {
            add(
                ActionItem(
                    icon = Icons.AutoMirrored.Filled.VolumeOff,
                    label = stringResource(R.string.mute_user_action),
                    onClick = onMute
                )
            )
        }
        if (moderation != null && !isRepost) {
            add(
                ActionItem(
                    icon = Icons.Default.SpeakerNotesOff,
                    label = stringResource(R.string.note_menu_mute_thread),
                    onClick = { moderation.muteThread(target) }
                )
            )
        }
        if (moderation != null && !isCurrentUserEvent) {
            add(
                ActionItem(
                    icon = Icons.Outlined.Flag,
                    label = stringResource(R.string.note_menu_report),
                    destructive = true,
                    onClick = { moderation.report(ReportTarget.Note(eventId = target.id, pubkey = target.pubkey)) }
                )
            )
        }
        if (isCurrentUserEvent) {
            add(
                ActionItem(
                    icon = Icons.Default.Delete,
                    label = stringResource(R.string.delete_note_action),
                    destructive = true,
                    onClick = onDeleteRequest
                )
            )
        }
    }
}

/**
 * Event card component for displaying Nostr events with full interaction support
 * Renders content with support for images, mentions, hashtags via NostrTextRenderer
 * Supports all NIP-01 event kinds with appropriate styling and interactions
 *
 * Features:
 * - Like button (NIP-25 reactions)
 * - Share button (NIP-18 reposts or share intent)
 * - Reply button (NIP-10 threading)
 * - User profile display (cached)
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun EventCard(
    modifier: Modifier = Modifier,
    event: Event,
    enableEventClick: Boolean = true,
    initiallyExpanded: Boolean = false,
    userProfile: UserProfile? = null,
    replyToProfile: UserProfile? = null,
    userRepository: UserRepository,
    threadDepth: Int = 0,
    replyToLabel: String? = null,
    replyCount: Int = 0,
    reactionCount: Int = 0,
    repostCount: Int = 0,
    zapSats: Long = 0,
    // Non-null when this note arrived via a NIP-18 repost — drives the "reposted by" banner and
    // avatar badge above NoteHeader. event/userProfile above stay the ORIGINAL note/author either
    // way (see NoteView's doc comment); this is purely additive chrome.
    repostedByPubkey: String? = null,
    repostedByProfile: UserProfile? = null,
    repostedAt: Long? = null,
    // The NIP-18 kind-6/16 repost event itself — null when either not reposted or not yet
    // threaded through by the caller. Its overflow menu offers the exact same actions
    // event/isPinned/onPin/onMute/onDelete drive below, applied to this event instead — a repost
    // is a real, ownable Nostr event too, no practical difference from any other.
    repostEvent: Event? = null,
    isRepostPinned: Boolean = false,
    // A "Pinned" line above the note: the author pinned it to their profile (NIP-51 kind 10001).
    showPinnedBanner: Boolean = false,
    isLiked: Boolean = false,
    isReposted: Boolean = false,
    torDataSourceFactory: DataSource.Factory,
    onEventClick: (Event) -> Unit = {},
    onLike: (Event, String, CustomEmoji?) -> Boolean = { _, _, _ -> false },
    reactionEmojis: List<ReactionEmoji> = emptyList(),
    onAddReactionEmoji: (ReactionEmoji) -> Unit = {},
    onRemoveReactionEmoji: (String) -> Unit = {},
    onRepost: (Event) -> Unit = {},
    onQuote: (Event) -> Unit = {},
    onShare: (Event) -> Unit = {},
    onReply: (Event) -> Unit = {},
    onProfileClick: (String) -> Unit = {},
    onEventReferenceClick: (String) -> Unit = {},
    // Null falls back to LocalHashtagNavigator (open the tag feed).
    onHashtagClick: ((String) -> Unit)? = null,
    currentUserPubkey: String? = null,
    onDelete: (Event) -> Unit = {},
    onMute: (String) -> Unit = {},
    isPinned: Boolean = false,
    onPin: (Event) -> Unit = {},
    // Same shape as the deleted ShareEventDialog's param it replaces — cache-only, synchronous.
    // The kebab's "Copy JSON" row only appears when this returns a non-blank string.
    getEventJson: (Event) -> String = { "" },
    // Best-effort, synchronous, cache-only lookups for rendering a quoted note inline instead
    // of a bare "Quote: <id>" chip — mirrors getUrlMetadata's shape. Never trigger a fetch;
    // when either returns null the existing chip fallback is used.
    getQuotedEvent: (String) -> Event? = { null },
    getQuotedEventAuthorProfile: (String) -> UserProfile? = { null },
    // NIP-57: maps a kind-9735 event to its zap-card display model (cache-only, offline
    // validation). Default null disables the zap body rendering entirely, keeping callers
    // that don't thread profiles yet on the old generic path.
    getEventZapReceipt: ((Event) -> ZapReceiptDisplay?)? = null,
    animateAvatars: Boolean = true,
    getUrlMetadata: (String) -> com.umbra.app.ui.common.UrlMetadata? = { null },
    // Caps embedded image height instead of full aspect-ratio sizing — for a note shown as
    // context rather than as its own post (e.g. the "replying to" card above a reply composer).
    compactMedia: Boolean = false,
    // The note a thread was opened on: set on its own surface with the exact publish time, so
    // the conversation's focal point is obvious among its ancestors and replies.
    highlighted: Boolean = false,
    // Veils a note that carries no NIP-36 warning of its own behind the same reveal card, for a
    // reason the screen decides (a hashtag page's #nsfw notes while the feed hides NSFW).
    fallbackContentWarning: ContentWarning? = null
) {
    val context = LocalContext.current
    val onEventClickState = rememberUpdatedState(onEventClick)
    val onLikeState = rememberUpdatedState(onLike)
    val onAddReactionEmojiState = rememberUpdatedState(onAddReactionEmoji)
    val onRemoveReactionEmojiState = rememberUpdatedState(onRemoveReactionEmoji)
    val onRepostState = rememberUpdatedState(onRepost)
    val onQuoteState = rememberUpdatedState(onQuote)
    val onShareState = rememberUpdatedState(onShare)
    val onReplyState = rememberUpdatedState(onReply)
    val onProfileClickState = rememberUpdatedState(onProfileClick)
    val onEventReferenceClickState = rememberUpdatedState(onEventReferenceClick)
    val hashtagNavigator = LocalHashtagNavigator.current
    val onHashtagClickState = rememberUpdatedState(onHashtagClick ?: hashtagNavigator ?: {})
    val onDeleteState = rememberUpdatedState(onDelete)
    val onMuteState = rememberUpdatedState(onMute)
    val onPinState = rememberUpdatedState(onPin)
    val getEventJsonState = rememberUpdatedState(getEventJson)
    val getUrlMetadataState = rememberUpdatedState(getUrlMetadata)

    // Saveable so an expanded note or a revealed content warning stays that way when the row
    // scrolls away and back: a lazy list keeps saveable state for rows out of view, by row key.
    val isExpanded = rememberSaveable(event.id) { mutableStateOf(initiallyExpanded) }
    var isContentRevealed by rememberSaveable(event.id) { mutableStateOf(false) }
    var showActionsSheet by remember(event.id) { mutableStateOf(false) }
    var showRepostActionsSheet by remember(event.id) { mutableStateOf(false) }
    // Holds whichever event (event or repostEvent) a delete was requested for — a single dialog
    // shared by both menus instead of one boolean flag per menu.
    var deleteConfirmationTarget by remember(event.id) { mutableStateOf<Event?>(null) }
    var showReactionPicker by remember(event.id) { mutableStateOf(false) }
    var pendingExternalUrl by remember(event.id) { mutableStateOf<String?>(null) }
    val normalizedContent = remember(event.id, event.content) {
        normalizeNoteContentForDisplay(event.content)
    }
    val textMetrics = remember(event.id, normalizedContent) {
        computeTextRenderMetrics(normalizedContent)
    }
    val displayText = if (isExpanded.value || !textMetrics.shouldShowExpandButton) {
        normalizedContent
    } else {
        textMetrics.collapsedText
    }
    // Computed from the untruncated normalizedContent (not displayText, which is chopped to
    // textMetrics.collapsedText while collapsed) so the fullscreen image viewer can always swipe
    // to every image in the note — including ones past the "Show more" cutoff — not just whatever
    // survived truncation. See NostrTextRenderer's fullImageUrls param.
    // Parsed once per note and shared by the three derived lists below (this used to re-parse the
    // full content once per list, three regex passes per card on every feed bind).
    val fullContentSegments = remember(event.id, normalizedContent) {
        parseInlineMediaSegments(normalizedContent)
    }
    val fullImageUrls = remember(fullContentSegments) {
        fullContentSegments.filterIsInstance<InlineMediaSegment.ImageUrl>().map { it.url }
    }
    // Same rationale as fullImageUrls above: computeTextRenderMetrics already keeps an invoice
    // intact when it straddles the collapse cutoff, but this is a defense-in-depth correctness net
    // for NostrTextRenderer to swap in the full, correctly-parsed invoice string wherever the
    // (possibly still-truncated) displayText's own parse only captured a prefix of it. See
    // NostrTextRenderer's fullLightningInvoices param.
    val fullLightningInvoices = remember(fullContentSegments) {
        fullContentSegments.filterIsInstance<InlineMediaSegment.LightningInvoice>().map { it.invoice }
    }
    // Same rationale as fullLightningInvoices above, for LNURL strings.
    val fullLnurlReferences = remember(fullContentSegments) {
        fullContentSegments.filterIsInstance<InlineMediaSegment.LnurlReference>().map { it.lnurl }
    }

    val isTextNote = remember(event.kind) { event.kind == Event.KIND_TEXT_NOTE }
    val quotedEventFullRefs = remember(isTextNote, event.content, event.tags) {
        if (isTextNote) extractQuotedEventRefs(event) else emptyList()
    }
    val quotedEventRefs = remember(quotedEventFullRefs) { quotedEventFullRefs.map { it.id } }
    // Resolved here (not just inside the embed-rendering block below) so the raw
    // nostr:note1/nevent1/naddr1 reference can be hidden from the main NostrTextRenderer call
    // for anything that's about to render as an inline QuotedNoteCard instead.
    //
    // Deliberately NOT wrapped in remember(quotedEventRefs): a quote can still be hydrating from
    // relays/Room when this card first composes, so getQuotedEvent(id) may flip from null to
    // non-null on a later recomposition without quotedEventRefs itself ever changing — keying
    // only on that would freeze the raw-reference chip fallback forever even after the quoted
    // note arrives. quotedEventRefs is at most a couple of ids, so recomputing this on every
    // recomposition is cheap; the remember below on the resulting value still avoids redundant
    // downstream work when the resolved set is actually unchanged.
    val resolvedQuotes = quotedEventRefs.mapNotNull { id -> getQuotedEvent(id)?.let { id to it } }
    // "q" tag refs (or, more rarely, a content match dropped for some other reason) with no
    // matching nostr:note1/nevent1/naddr1 substring anywhere in event.content — some clients
    // attach the quote purely via the tag and never put the reference in the text at all, so
    // there's no in-text position to render these inline. Rendered as their own block at the end
    // of the post instead (see the append block below) rather than silently dropped.
    val quotesWithoutInlinePosition = remember(isTextNote, event.content, quotedEventFullRefs) {
        if (!isTextNote) return@remember emptyList()
        val inlinePositionedIds = extractQuotedEventRefsFromContent(event).mapTo(HashSet()) { it.id }
        quotedEventFullRefs.filterNot { it.id in inlinePositionedIds }
    }
    // Ids of quotes resolved above — hides their raw nostr:note1/nevent1/naddr1 reference from
    // NostrTextRenderer's plain-text output wherever it renders them inline as a QuotedNoteCard
    // instead (see NostrTextRenderer's hiddenEventIds param).
    val hiddenEventIds = remember(resolvedQuotes) { resolvedQuotes.mapTo(HashSet()) { it.first } }
    val hasProfileMentionsMemo = remember(isTextNote, event.content) {
        isTextNote && hasProfileMentions(event)
    }
    val eventKindLabel = remember(event.kind, event.content, event.tags) {
        getEventKindLabelModel(event, quotedEventRefs.isNotEmpty(), hasProfileMentionsMemo)
    }
    val parentEventId = remember(event.id, event.tags) { event.getParentEventId() }
    val isReply = remember(event.id, event.tags) { event.isReply() }
    val hashtags = remember(event.id, event.tags) { event.getHashtags() }
    val eventTagsSnapshot = remember(event.id, event.tags) { event.tags.toImmutableSnapshot() }
    val contentWarning = remember(event.id, event.tags, fallbackContentWarning) {
        extractContentWarning(event) ?: fallbackContentWarning
    }
    val picture = remember(event.id) { extractPictureEvent(event)?.takeIf { it.images.isNotEmpty() } }
    val video = remember(event.id) { extractVideoEvent(event)?.takeIf { it.variants.isNotEmpty() } }
    val isCurrentUserEvent = remember(event.pubkey, currentUserPubkey) {
        !currentUserPubkey.isNullOrBlank() && event.pubkey.equals(currentUserPubkey, ignoreCase = true)
    }
    val profileClick = remember(event.pubkey) {
        { onProfileClickState.value(event.pubkey) }
    }
    val mentionClick = remember {
        { mention: String ->
            resolveProfileReference(mention)?.let(onProfileClickState.value)
            Unit
        }
    }
    val eventReferenceClick = remember {
        { reference: String ->
            // Forward the original bech32 reference (still carrying any nevent1 relay hints),
            // not the resolved bare id — resolveEventReference here only gates that it's a real,
            // parseable reference before navigating; ThreadViewModel.resolveAnchorFromReference
            // re-resolves it the same way on the other end and can use the hints this time.
            if (resolveEventReference(reference) != null) {
                onEventReferenceClickState.value(reference)
            }
            Unit
        }
    }
    val hashtagClick = remember {
        { tag: String -> onHashtagClickState.value(tag) }
    }
    val urlMetadataLookup = remember {
        { url: String -> getUrlMetadataState.value(url) }
    }
    val replyAction = remember(event.id) { { onReplyState.value(event) } }
    // What the user has already done to this note comes from their own stored events, so a like
    // or repost from an earlier session still shows; the screen's flags cover one still signing.
    val ownEngagement = LocalOwnEngagement.current
    val liked = isLiked || ownEngagement.hasReacted(event.id)
    val reposted = isReposted || ownEngagement.hasReposted(event.id)
    val zapped = ownEngagement.hasZapped(event.id)
    // One tap likes ("+"); NIP-25 has no un-like short of a deletion, so a liked note's tap does
    // nothing. Any other reaction is a long-press away, in the picker. A like still waiting on the
    // signer blocks a second tap from sending a duplicate, for as long as the signer may take.
    var likePending by remember(event.id) { mutableStateOf(false) }
    LaunchedEffect(likePending, liked) {
        if (likePending && !liked) {
            delay(LIKE_PENDING_TIMEOUT_MS)
        }
        likePending = false
    }
    val likedState = rememberUpdatedState(liked)
    val likeAction = remember(event.id) {
        {
            if (!likedState.value && !likePending) {
                likePending = onLikeState.value(event, "+", null)
            }
        }
    }
    val pickReactionAction = remember(event.id) { { showReactionPicker = true } }
    val engagersLauncher = LocalEngagersLauncher.current
    val engagersAction = remember(event.id, engagersLauncher) {
        engagersLauncher?.let { launcher -> { tab: EngagementTab -> launcher(event.id, tab) } }
    }
    val repostAction = remember(event.id) { { onRepostState.value(event) } }
    // Quoting is scoped to kind-1 text notes for now (see ReactionBar's onQuote doc comment) —
    // null hides the chip for any other kind rather than silently no-op'ing on tap.
    val quoteAction = remember(event.id, isTextNote) {
        if (isTextNote) ({ onQuoteState.value(event) }) else null
    }
    val shareAction = remember(event.id) { { onShareState.value(event) } }
    val zapLauncher = LocalZapLauncher.current
    // The recipient's payment details aren't known until the sheet resolves them, so the chip
    // depends only on there being someone around to open that sheet.
    val zapAction = remember(event.id, userProfile, zapLauncher) {
        zapLauncher?.let { launcher ->
            { launcher(ZapTarget(recipientPubkey = event.pubkey, profile = userProfile, event = event)) }
        }
    }

    pendingExternalUrl?.let { url ->
        val isLightningInvoice = url.startsWith("lightning:", ignoreCase = true)
        ExternalUrlWarningDialog(
            url = url,
            onConfirm = {
                if (isLightningInvoice) {
                    launchLightningInvoice(context, url)
                } else {
                    launchExternalUrl(context, url)
                }
                pendingExternalUrl = null
            },
            onDismiss = { pendingExternalUrl = null },
            message = if (isLightningInvoice) stringResource(R.string.event_lightning_pay_warning) else null
        )
    }

    if (showReactionPicker) {
        EmojiReactionPickerSheet(
            reactionEmojis = reactionEmojis,
            onSelect = { content, emoji -> onLikeState.value(event, content, emoji) },
            onAddReactionEmoji = { onAddReactionEmojiState.value(it) },
            onRemoveReactionEmoji = { onRemoveReactionEmojiState.value(it) },
            onDismissRequest = { showReactionPicker = false }
        )
    }

    deleteConfirmationTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.delete_note_title),
            message = stringResource(R.string.delete_note_confirmation_message),
            confirmLabel = stringResource(R.string.delete_note_action),
            onConfirm = {
                onDeleteState.value(target)
                deleteConfirmationTarget = null
            },
            onDismiss = { deleteConfirmationTarget = null },
            isDestructive = true
        )
    }

    if (showActionsSheet) {
        ActionsBottomSheet(
            actions = eventActionItems(
                target = event,
                authorName = userProfile?.getUserDisplayName() ?: event.pubkey.truncatePublicKey(),
                isPinned = isPinned,
                isCurrentUserEvent = isCurrentUserEvent,
                onPin = { onPinState.value(event) },
                onMute = { onMuteState.value(event.pubkey) },
                onDeleteRequest = { deleteConfirmationTarget = event },
                getEventJson = { getEventJsonState.value(event) }
            ),
            onDismissRequest = { showActionsSheet = false }
        )
    }

    if (showRepostActionsSheet && repostedByPubkey != null && repostEvent != null) {
        ActionsBottomSheet(
            actions = eventActionItems(
                target = repostEvent,
                authorName = repostedByProfile?.getUserDisplayName() ?: repostedByPubkey.truncatePublicKey(),
                isPinned = isRepostPinned,
                isCurrentUserEvent = !currentUserPubkey.isNullOrBlank() &&
                    repostEvent.pubkey.equals(currentUserPubkey, ignoreCase = true),
                onPin = { onPinState.value(repostEvent) },
                onMute = { onMuteState.value(repostedByPubkey) },
                onDeleteRequest = { deleteConfirmationTarget = repostEvent },
                getEventJson = { getEventJsonState.value(repostEvent) }
            ),
            onDismissRequest = { showRepostActionsSheet = false }
        )
    }

    val kindLabelText = eventKindLabel?.let { label ->
        if (label.arg == null) stringResource(label.labelRes) else stringResource(label.labelRes, label.arg)
    }
    val depthIndent = (threadDepth.coerceAtMost(4) * 10).dp
    val haptics = LocalHapticFeedback.current
    val moreActionsLabel = stringResource(R.string.event_more_actions)
    val openMenuByLongPress = remember(event.id, haptics) {
        {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showActionsSheet = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (highlighted) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow) else Modifier
            )
            // Long-press anywhere outside the note's own links, media and buttons (they take the
            // gesture first) opens the same menu as the kebab.
            .then(
                if (enableEventClick) {
                    Modifier.combinedClickable(
                        onClickLabel = null,
                        onLongClickLabel = moreActionsLabel,
                        onLongClick = openMenuByLongPress,
                        onClick = { onEventClickState.value(event) }
                    )
                } else {
                    Modifier.combinedClickable(
                        interactionSource = null,
                        indication = null,
                        onLongClickLabel = moreActionsLabel,
                        onLongClick = openMenuByLongPress,
                        onClick = {}
                    )
                }
            ),
    ) {
        // Context lines (reposted by / replying to) sit above the note, aligned with its text
        // column, so the author's avatar stays the anchor of the row.
        if (showPinnedBanner) {
            PinnedBanner(modifier = Modifier.padding(start = NoteGutter + depthIndent, end = 8.dp, top = 10.dp))
        }
        if (repostedByPubkey != null) {
            RepostBanner(
                pubkey = repostedByPubkey,
                userProfile = repostedByProfile,
                onClick = { onProfileClickState.value(repostedByPubkey) },
                repostedAt = repostedAt,
                onMenuClick = { showRepostActionsSheet = true },
                authorPubkey = repostedByPubkey,
                userRepository = userRepository,
                modifier = Modifier.padding(start = NoteGutter + depthIndent, end = 8.dp, top = 8.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp + depthIndent,
                    end = 8.dp,
                    top = if (repostedByPubkey != null || showPinnedBanner) 2.dp else 14.dp,
                    bottom = 6.dp
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = profileClick)
            ) {
                UserAvatar(
                    userProfile = userProfile,
                    pubkey = event.pubkey,
                    size = NoteAvatarSize,
                    shape = CircleShape,
                    animate = animateAvatars,
                    authorPubkey = event.pubkey,
                    userRepository = userRepository
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NoteAuthorLine(
                    userProfile = userProfile,
                    pubkey = event.pubkey,
                    createdAt = event.createdAt,
                    kindLabel = kindLabelText,
                    modifier = Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = profileClick
                    ),
                    trailingContent = {
                        IconButton(
                            onClick = { showActionsSheet = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreHoriz,
                                contentDescription = stringResource(R.string.event_more_actions),
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )

                if (isReply) {
                    val threadLabel = replyToProfile?.getUserDisplayName()
                        ?: replyToLabel
                        ?: parentEventId?.truncatePublicKey(4, 4)
                        ?: stringResource(R.string.event_thread_fallback)
                    Row(
                        modifier = Modifier.padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.event_replying_to, threadLabel),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // NIP-57 zap receipt shown as the card's body (a thread opened on a zap
                // receipt's id, or any EventCard whose event IS the receipt): the receipt's
                // content is empty and its meaning is entirely in tags, so without this the
                // card would render as a bare "Kind 9735" placeholder. Sourced per-composition
                // from the cache-only resolver below — same pattern as resolvedQuotes.
                val zapBody = if (event.kind == Event.KIND_ZAP_RECEIPT) getEventZapReceipt?.invoke(event) else null
                zapBody?.let { zapReceipt ->
                    ZapCard(
                        receipt = zapReceipt,
                        senderProfile = zapReceipt.senderPubkey?.let { senderPubkey ->
                            if (senderPubkey.equals(event.pubkey, ignoreCase = true)) userProfile else null
                        },
                        recipientProfile = zapReceipt.recipientPubkey?.let { getQuotedEventAuthorProfile(it) },
                        createdAt = event.createdAt,
                        userRepository = userRepository,
                        onSenderClick = { pubkey -> onProfileClickState.value(pubkey) },
                        onRecipientClick = { pubkey -> onProfileClickState.value(pubkey) },
                        onTargetEventClick = {
                            zapReceipt.targetEventId?.let { id ->
                                onEventReferenceClickState.value(encodeQuoteReferenceForClick(id, emptyList()))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 6.dp)
                    )
                }

                // NIP-68 picture post: title and images (from imeta) above the description.
                if (picture != null && (contentWarning == null || isContentRevealed)) {
                    PicturePostBody(
                        picture = picture,
                        authorPubkey = event.pubkey,
                        userRepository = userRepository,
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 6.dp)
                    )
                }

                // NIP-71 video post: title and the first video variant above the description.
                if (video != null && (contentWarning == null || isContentRevealed)) {
                    VideoPostBody(
                        video = video,
                        torDataSourceFactory = torDataSourceFactory,
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 6.dp)
                    )
                }

                // Content with images, mentions, hashtags, URLs
                if (event.kind == Event.KIND_ZAP_RECEIPT && zapBody != null) {
                    // Body already rendered as the zap card above — skip the generic path so the
                    // (empty) receipt content never renders as duplicate text below it.
                } else if (contentWarning != null && !isContentRevealed) {
                    ContentWarningPlaceholder(
                        reason = contentWarning.reason,
                        onShowEvent = { isContentRevealed = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp)
                    )
                } else if (normalizedContent.isNotBlank()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(end = 8.dp)) {
                        NostrTextRenderer(
                            text = displayText,
                            tags = eventTagsSnapshot,
                            torDataSourceFactory = torDataSourceFactory,
                            userRepository = userRepository,
                            authorPubkey = event.pubkey,
                            // getProfiles() is cache/Room-only (no network call) — safe to resolve
                            // per-card so nostr:npub1.../nprofile1... mentions render as "@name"
                            // when we already have kind-0 metadata for that pubkey (never triggers
                            // a fetch for ones we don't).
                            resolveMentionProfiles = true,
                            getUrlMetadata = urlMetadataLookup,
                            modifier = Modifier.fillMaxWidth(),
                            mediaContentPadding = PaddingValues(horizontal = 0.dp),
                            onMentionClick = mentionClick,
                            onEventReferenceClick = eventReferenceClick,
                            onHashtagClick = hashtagClick,
                            onUrlClick = { url ->
                                pendingExternalUrl = url
                            },
                            getQuotedEvent = getQuotedEvent,
                            getQuotedEventAuthorProfile = getQuotedEventAuthorProfile,
                            hiddenEventIds = hiddenEventIds,
                            animateMedia = animateAvatars,
                            fullImageUrls = fullImageUrls,
                            fullLightningInvoices = fullLightningInvoices,
                            fullLnurlReferences = fullLnurlReferences,
                            compactMedia = compactMedia
                        )

                        if (textMetrics.shouldShowExpandButton) {
                            ShowMoreLessToggle(
                                isExpanded = isExpanded.value,
                                onToggle = { isExpanded.value = !isExpanded.value }
                            )
                        }
                    }
                }

                // Quotes referenced only via a "q" tag, with no matching nostr:note1/nevent1/naddr1
                // substring anywhere in the content to anchor an inline embed to (see
                // quotesWithoutInlinePosition's doc comment above) — rendered here instead of dropped.
                if (quotesWithoutInlinePosition.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quotesWithoutInlinePosition.forEach { ref ->
                            val quotedEvent = getQuotedEvent(ref.id)
                            val clickReference = encodeQuoteReferenceForClick(ref.id, ref.relays)
                            if (quotedEvent != null) {
                                QuotedNoteCard(
                                    quotedEvent = quotedEvent,
                                    authorProfile = getQuotedEventAuthorProfile(quotedEvent.pubkey),
                                    onClick = { eventReferenceClick(clickReference) },
                                    torDataSourceFactory = torDataSourceFactory,
                                    userRepository = userRepository,
                                    onMentionClick = mentionClick,
                                    onHashtagClick = hashtagClick,
                                    onUrlClick = { url -> pendingExternalUrl = url },
                                    onEventReferenceClick = eventReferenceClick
                                )
                            } else {
                                UnresolvedQuoteReferenceChip(
                                    eventId = ref.id,
                                    relayHints = ref.relays,
                                    onClick = { eventReferenceClick(clickReference) }
                                )
                            }
                        }
                    }
                }

                // Hashtags (from "t" tags) — compact, with "+X more" when there are many.
                if (hashtags.isNotEmpty()) {
                    var expanded by remember(event.id) { mutableStateOf(false) }
                    val maxVisible = 3
                    val display = when {
                        expanded || hashtags.size <= maxVisible -> hashtags
                        else -> hashtags.take(maxVisible - 1)
                    }
                    // FlowRow (not Row) so a tag that doesn't fit wraps to the next line instead of
                    // overflowing past the screen edge.
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        display.forEach { tag ->
                            // No onClick: onHashtagClick has no wired destination yet (see
                            // EventCard's default), so a tap affordance here would promise
                            // navigation that tapping doesn't deliver.
                            HashtagPill(text = "#$tag")
                        }
                        if (!expanded && hashtags.size > display.size) {
                            HashtagPill(
                                text = stringResource(R.string.event_more_count, hashtags.size - display.size),
                                onClick = { expanded = true }
                            )
                        } else if (expanded && hashtags.size > maxVisible) {
                            HashtagPill(
                                text = stringResource(R.string.event_show_less),
                                onClick = { expanded = false }
                            )
                        }
                    }
                }

                if (highlighted) {
                    Text(
                        text = TimeFormatter.formatFullTime(event.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                ReactionBar(
                    replyCount = replyCount,
                    reactionCount = reactionCount,
                    repostCount = repostCount,
                    isLiked = liked,
                    canSign = !currentUserPubkey.isNullOrBlank(),
                    onReply = replyAction,
                    onLike = likeAction,
                    onRepost = repostAction,
                    onQuote = quoteAction,
                    onZap = zapAction,
                    zapSats = zapSats,
                    onShare = shareAction,
                    // Pull the first chip's touch padding back so its icon lines up with the text.
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(x = (-8).dp),
                    isReposted = reposted,
                    isZapped = zapped,
                    onLikeLongPress = pickReactionAction,
                    onReactionsClick = engagersAction?.let { open -> { open(EngagementTab.REACTIONS) } },
                    onRepostsClick = engagersAction?.let { open -> { open(EngagementTab.REPOSTS) } },
                    onZapsClick = engagersAction?.let { open -> { open(EngagementTab.ZAPS) } }
                )
            }
        }

        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

private val NoteAvatarSize = 42.dp

/** How long a sent like may wait on the signer before another tap may send it again. */
private const val LIKE_PENDING_TIMEOUT_MS = 30_000L

/** Start inset of a note's text column: 16dp edge + avatar + 12dp gap. */
private val NoteGutter = 16.dp + NoteAvatarSize + 12.dp

@Composable
private fun HashtagPill(text: String, onClick: (() -> Unit)? = null) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = if (onClick != null) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.primary
        },
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/**
 * Get human-readable label for event kind (NIP-01 and extensions)
 */
internal data class EventKindLabel(
    @StringRes val labelRes: Int,
    val arg: Int? = null
)

internal fun getEventKindLabelModel(event: Event, hasQuoteRefs: Boolean, hasProfileMentions: Boolean): EventKindLabel? {
    return when (event.kind) {
        Event.KIND_METADATA -> EventKindLabel(R.string.event_kind_metadata)
        Event.KIND_TEXT_NOTE -> when {
            hasQuoteRefs -> EventKindLabel(R.string.event_kind_quote)
            hasProfileMentions -> EventKindLabel(R.string.event_kind_mention)
            // A plain kind:1 text note is the overwhelming majority of the feed — labeling it
            // "Note" on every single card is chrome that states the obvious rather than
            // distinguishing content, unlike the quote/mention/repost/article cases below where
            // the label is genuinely informative. Omit it here instead.
            else -> null
        }
        Event.KIND_RELAY_RECOMMENDATION -> EventKindLabel(R.string.event_kind_relay_rec)
        Event.KIND_CONTACT_LIST -> EventKindLabel(R.string.event_kind_contacts)
        Event.KIND_ENCRYPTED_DM -> EventKindLabel(R.string.event_kind_dm_enc)
        Event.KIND_EVENT_DELETION -> EventKindLabel(R.string.event_kind_deletion)
        // NIP-18: kind 16 is the generic repost (any target kind other than a kind-1 note); both
        // are reposts, so both carry the same label rather than falling through to no label.
        Event.KIND_REPOST, Event.KIND_GENERIC_REPOST -> EventKindLabel(R.string.event_kind_repost)
        Event.KIND_REACTION -> EventKindLabel(R.string.event_kind_reaction)
        Event.KIND_COMMENT -> EventKindLabel(R.string.event_kind_comment)
        Event.KIND_PICTURE -> EventKindLabel(R.string.event_kind_picture)
        Event.KIND_VIDEO_EVENT, Event.KIND_SHORT_FORM_PORTRAIT_VIDEO_EVENT -> EventKindLabel(R.string.event_kind_video)
        Event.KIND_BADGE_AWARD -> EventKindLabel(R.string.event_kind_badge)
        Event.KIND_LONG_FORM -> EventKindLabel(R.string.event_kind_article)
        Event.KIND_MUTED_USERS -> EventKindLabel(R.string.event_kind_mutes)
        Event.KIND_PINNED_EVENTS -> EventKindLabel(R.string.event_kind_pins)
        else -> EventKindLabel(R.string.event_kind_unknown, event.kind)
    }
}

private fun hasProfileMentions(event: Event): Boolean = PROFILE_MENTION_REGEX.containsMatchIn(event.content)




/** "Pinned", above a note its author pinned to their profile. */
@Composable
private fun PinnedBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.PushPin,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = stringResource(R.string.note_pinned_banner),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * A NIP-71 video post's title and its first video variant; the description renders as the note
 * text. The player opens full screen the same way an inline video link does.
 */
@Composable
private fun VideoPostBody(
    video: VideoEvent,
    torDataSourceFactory: DataSource.Factory,
    modifier: Modifier = Modifier
) {
    val url = video.variants.first().url
    var fullscreen by remember(url) { mutableStateOf<Triple<Long, Boolean, Boolean>?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        video.title?.takeIf { it.isNotBlank() }?.let { title ->
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        SafeInlineVideoAttachment(
            url = url,
            torDataSourceFactory = torDataSourceFactory,
            onOpenFullscreen = { positionMs, playing, muted -> fullscreen = Triple(positionMs, playing, muted) }
        )
    }
    fullscreen?.let { (positionMs, playing, muted) ->
        FullscreenVideoDialogOptIn(
            videoUrl = url,
            torDataSourceFactory = torDataSourceFactory,
            initialPositionMs = positionMs,
            initialPlayWhenReady = playing,
            initialMuted = muted,
            onDismiss = { fullscreen = null },
            onStateCaptured = { _, _ -> }
        )
    }
}

/** A NIP-68 picture post's title and image gallery; the description renders as the note text. */
@Composable
private fun PicturePostBody(
    picture: PictureEvent,
    authorPubkey: String,
    userRepository: UserRepository,
    modifier: Modifier = Modifier
) {
    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    val urls = remember(picture) { picture.images.map { it.url } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        picture.title?.takeIf { it.isNotBlank() }?.let { title ->
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
        val single = picture.images.singleOrNull()
        if (single != null) {
            // One image: use its imeta size, blurhash and alt so the layout is right before it loads.
            ImageAttachment(
                url = single.url,
                onOpenFullscreen = { viewerIndex = 0 },
                contentDescription = single.alt,
                aspectRatio = single.dimensions?.takeIf { it.width > 0 && it.height > 0 }
                    ?.ratio,
                blurHash = single.blurhash
            )
        } else {
            ImageGalleryAttachment(
                urls = urls,
                onOpenFullscreen = { url -> viewerIndex = urls.indexOf(url).coerceAtLeast(0) },
                authorPubkey = authorPubkey,
                userRepository = userRepository
            )
        }
    }
    viewerIndex?.let { index ->
        FullscreenImageDialog(imageUrls = urls, initialIndex = index, onDismiss = { viewerIndex = null })
    }
}
