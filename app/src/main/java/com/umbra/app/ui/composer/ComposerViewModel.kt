package com.umbra.app.ui.composer

import com.umbra.app.domain.nip30.CustomEmoji
import com.umbra.app.domain.nip30.detectEmojiQuery
import com.umbra.app.domain.nip30.emojiTagsFor
import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umbra.app.domain.media.VideoCacheDataSourceProvider
import com.umbra.app.domain.nip01.Event
import com.umbra.app.domain.nip01.NostrEventBuilder
import com.umbra.app.domain.nip19.Bech32Encoder
import com.umbra.app.domain.nip37.Draft
import com.umbra.app.domain.nip37.DraftBody
import com.umbra.app.domain.nip37.DraftSync
import com.umbra.app.domain.nip37.newDraftId
import com.umbra.app.domain.nip55.AmberSignerGateway
import com.umbra.app.domain.nip92.ImetaTag
import com.umbra.app.domain.nip92.MediaDimensions
import com.umbra.app.domain.nipb7.DefaultBlossomServer
import com.umbra.app.domain.preferences.UserPreferences
import com.umbra.app.domain.profile.UserProfile
import com.umbra.app.domain.repository.DraftRepository
import com.umbra.app.domain.repository.EventRepository
import com.umbra.app.domain.repository.UserRepository
import com.umbra.app.domain.usecase.BlossomUploadResult
import com.umbra.app.domain.usecase.PublishSignedEventUseCase
import com.umbra.app.domain.usecase.TrackReferencedAuthorUseCase
import com.umbra.app.domain.usecase.UploadBlossomBlobUseCase
import com.umbra.app.domain.util.TrackingTokenSanitizer
import com.umbra.app.R
import com.umbra.app.ui.common.UiMessage
import com.umbra.app.ui.components.extractMentionedProfileRefs
import com.umbra.app.ui.components.extractQuotedEventRefs
import com.umbra.app.util.logging.LogScrubber.scrubThrowableMessageForLogs
import com.umbra.app.util.logging.UmbraLog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val TAG = "UmbraComposerVM"
private const val CONTENT_RESOLVE_DEBOUNCE_MS = 400L
private const val MENTION_QUERY_DEBOUNCE_MS = 250L
private const val MENTION_SUGGESTION_LIMIT = 8
private const val EMOJI_SUGGESTION_LIMIT = 6
private const val DRAFT_SAVE_DEBOUNCE_MS = 500L
private const val DRAFT_EVENT_ID = "composer-draft"

/** Start index (in the raw text) of an in-progress "@query" the caret is currently inside. */
internal data class MentionQuery(val startIndex: Int, val query: String)

/**
 * Scans backward from [caret] in [text] for an in-progress "@query" mention: the "@" must start
 * the text or follow whitespace (so an email-like "user@host" mid-word never triggers this), and
 * the run between "@" and the caret must contain no whitespace. Returns null when the caret isn't
 * inside such a run — including right after an already-inserted `nostr:npub1…/nprofile1…` URI,
 * since those never contain a bare "@" in the raw text (only the composer token pass's
 * rendering shows them as "@name").
 */
internal fun detectMentionQuery(text: String, caret: Int): MentionQuery? {
    if (caret <= 0 || caret > text.length) return null
    var i = caret - 1
    while (i >= 0 && text[i] != '@' && !text[i].isWhitespace()) i--
    if (i < 0 || text[i] != '@') return null
    if (i > 0 && !text[i - 1].isWhitespace()) return null
    val query = text.substring(i + 1, caret)
    if (query.contains('@')) return null
    return MentionQuery(i, query)
}

/**
 * A gallery/keyboard-picked image (or GIF), already metadata-stripped, awaiting the user's
 * [com.umbra.app.ui.components.MediaUploadDialog] confirmation before it actually uploads.
 * [width]/[height]/[blurHash] are best-effort (null if the picked bytes couldn't be decoded) —
 * still uploadable either way, just without those two `imeta` fields on the resulting tag.
 */
data class ComposerPendingUpload(
    val bytes: ByteArray,
    val mimeType: String,
    val previewUri: Uri,
    val width: Int?,
    val height: Int?,
    val blurHash: String?,
    val altText: String = "",
    val selectedServer: String
)

data class ComposerState(
    val currentUserPubkey: String? = null,
    val currentUserProfile: UserProfile? = null,
    val replyToEvent: Event? = null,
    val replyToProfile: UserProfile? = null,
    val isReplyMode: Boolean = false,
    val resolvedQuotedEvents: Map<String, Event> = emptyMap(),
    val quotedAuthorProfiles: Map<String, UserProfile> = emptyMap(),
    val mentionSuggestions: List<UserProfile> = emptyList(),
    // NIP-30: the user's own custom emoji (10030 list + referenced 30030 sets), and those
    // matching the `:query` at the caret.
    val customEmojis: List<CustomEmoji> = emptyList(),
    val emojiSuggestions: List<CustomEmoji> = emptyList(),
    val canSign: Boolean = false,
    val isPublishing: Boolean = false,
    val removedTrackingToken: Boolean = false,
    // Attachment upload flow — see ComposerPendingUpload's doc comment.
    val pendingUpload: ComposerPendingUpload? = null,
    val isUploadingAttachment: Boolean = false,
    val availableUploadServers: List<String> = listOf(DefaultBlossomServer.URL),
    val attachments: List<ImetaTag> = emptyList(),
    // NIP-36: note-level, not per-attachment — set from the upload dialog's sensitive toggle,
    // any attachment marking it sensitive marks the whole note.
    val sensitiveContent: Boolean = false,
    val attachmentError: UiMessage? = null,
    /** The account's other drafts, most recently edited first, for the composer's Drafts sheet. */
    val otherDrafts: List<Draft> = emptyList()
) {
    /** Synthetic in-progress note driving the live EventCard preview — content only, see EventCard. */
    fun draftEvent(content: String): Event = Event(
        id = DRAFT_EVENT_ID,
        pubkey = currentUserPubkey.orEmpty(),
        createdAt = System.currentTimeMillis() / 1000L,
        kind = Event.KIND_TEXT_NOTE,
        tags = emojiTagsFor(content, customEmojis),
        content = content.trim(),
        sig = ""
    )
}

@OptIn(FlowPreview::class)
@HiltViewModel
class ComposerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val eventRepository: EventRepository,
    private val userRepository: UserRepository,
    private val userPreferences: UserPreferences,
    private val amberSignerGateway: AmberSignerGateway,
    private val publishSignedEventUseCase: PublishSignedEventUseCase,
    private val trackReferencedAuthorUseCase: TrackReferencedAuthorUseCase,
    private val uploadBlossomBlobUseCase: UploadBlossomBlobUseCase,
    private val videoCacheDataSourceProvider: VideoCacheDataSourceProvider,
    private val draftRepository: DraftRepository,
    private val draftSync: DraftSync
) : ViewModel() {

    val mediaCacheDataSourceFactory get() = videoCacheDataSourceProvider.getCacheDataSourceFactory()
    val userRepositoryPublic: UserRepository get() = userRepository

    private val initialReplyToId: String? = savedStateHandle.get<String>("replyTo")
    private val quoteEventId: String? = savedStateHandle.get<String>("quote")
    private val draftArgId: String? = savedStateHandle.get<String>("draft")

    val textState = TextFieldState()

    // Every compose is a draft of its own (see DraftRepository). Nothing is stored until the
    // text differs from what the composer opened with, so opening and closing it leaves no draft.
    private val draftOwner: String? = userPreferences.getPublicKey()
        ?.lowercase()
        ?.takeIf { userPreferences.canSignWithAmber() }
    private val currentDraftId = MutableStateFlow(newDraftId())
    private var replyToEventId: String? = initialReplyToId
    private var draftKind: Int = Event.KIND_TEXT_NOTE
    private var baselineText: String = ""
    private var savedBody: DraftBody? = null
    private var draftsClosed = false
    private var replyTargetJob: Job? = null

    private val logger = UmbraLog.tag(TAG)

    private val _state = MutableStateFlow(ComposerState(isReplyMode = initialReplyToId != null))
    val state: StateFlow<ComposerState> = _state.asStateFlow()

    private val _published = MutableSharedFlow<Unit>()
    val published: SharedFlow<Unit> = _published.asSharedFlow()

    init {
        val pubkey = userPreferences.getPublicKey()
        _state.update {
            it.copy(
                canSign = userPreferences.canSignWithAmber(),
                currentUserPubkey = pubkey,
                availableUploadServers = availableServersFor(pubkey)
            )
        }

        if (pubkey != null) {
            viewModelScope.launch {
                userRepository.observeProfile(pubkey).collectLatest { profile ->
                    _state.update { it.copy(currentUserProfile = profile) }
                }
            }
        }

        val owner = draftOwner
        if (owner != null) {
            viewModelScope.launch {
                val resumed = when {
                    draftArgId != null -> draftRepository.getDraft(owner, draftArgId)
                    initialReplyToId != null -> draftRepository.findReplyDraft(owner, initialReplyToId)
                    else -> null
                }
                if (resumed != null) showDraft(resumed) else initialReplyToId?.let(::loadReplyTarget)
                if (resumed == null && quoteEventId != null) prefillQuote(quoteEventId)
                snapshotFlow { textState.text.toString() }
                    .debounce(DRAFT_SAVE_DEBOUNCE_MS)
                    .distinctUntilChanged()
                    .collectLatest { saveDraft() }
            }
            viewModelScope.launch {
                combine(draftRepository.observeDrafts(owner), currentDraftId) { drafts, current ->
                    drafts.filter { it.id != current }
                }.collect { others -> _state.update { it.copy(otherDrafts = others) } }
            }
        } else {
            initialReplyToId?.let(::loadReplyTarget)
            quoteEventId?.let { viewModelScope.launch { prefillQuote(it) } }
        }

        viewModelScope.launch {
            snapshotFlow { textState.text }
                .collectLatest { text ->
                    val sanitization = TrackingTokenSanitizer.sanitizeTextWithResult(text.toString())
                    if (sanitization.removedTrackingTokens) {
                        textState.edit {
                            replace(0, length, sanitization.sanitizedText)
                        }
                        _state.update { it.copy(removedTrackingToken = true) }
                    } else if (!text.contains("http", ignoreCase = true)) {
                        // The edit above re-emits the already-clean text, so clearing on every
                        // token-free emission would hide the notice before it ever rendered. Keep
                        // it while a link is still in the draft; drop it once the link is gone.
                        _state.update { it.copy(removedTrackingToken = false) }
                    }
                }
        }

        viewModelScope.launch {
            snapshotFlow { textState.text }
                .debounce(CONTENT_RESOLVE_DEBOUNCE_MS)
                .distinctUntilChanged()
                .collectLatest { content ->
                    resolvePreviewReferences(content.toString())
                }
        }

        viewModelScope.launch {
            snapshotFlow { textState.text to textState.selection }.debounce(MENTION_QUERY_DEBOUNCE_MS).collectLatest { (text, selection) ->
                val emojiQuery = detectEmojiQuery(text.toString(), selection.end)?.query
                _state.update { current ->
                    val matches = emojiQuery?.let { q ->
                        current.customEmojis.filter { it.shortcode.contains(q, ignoreCase = true) }
                            .sortedByDescending { it.shortcode.startsWith(q, ignoreCase = true) }
                            .take(EMOJI_SUGGESTION_LIMIT)
                    }.orEmpty()
                    if (current.emojiSuggestions == matches) current else current.copy(emojiSuggestions = matches)
                }
                val query = detectMentionQuery(text.toString(), selection.end)?.query
                if (query.isNullOrEmpty()) {
                    _state.update { it.copy(mentionSuggestions = emptyList()) }
                } else {
                    val results = runCatching {
                        userRepository.searchLocalProfiles(query, MENTION_SUGGESTION_LIMIT)
                    }.getOrElse { emptyList() }
                    _state.update { it.copy(mentionSuggestions = results) }
                }
            }
        }
    }

    private suspend fun prefillQuote(quoteId: String) {
        val target = eventRepository.fetchEventById(quoteId) ?: return
        val relayHints = eventRepository.getRelayHints(target.pubkey)
        val nevent = Bech32Encoder.encodeNevent(
            hexEventId = target.id,
            relayUrls = relayHints,
            hexAuthorPubkey = target.pubkey,
            kind = target.kind
        )
        textState.edit {
            replace(0, 0, "\n\nnostr:$nevent")
            selection = TextRange(0)
        }
        baselineText = textState.text.toString()
    }

    private fun loadReplyTarget(eventId: String?) {
        replyTargetJob?.cancel()
        replyToEventId = eventId
        _state.update { it.copy(isReplyMode = eventId != null, replyToEvent = null, replyToProfile = null) }
        if (eventId == null) return
        replyTargetJob = viewModelScope.launch {
            val target = eventRepository.fetchEventById(eventId) ?: return@launch
            // NIP-10 replies are for kind-1 notes only; anything else gets a NIP-22 comment.
            draftKind = if (target.kind == Event.KIND_TEXT_NOTE) Event.KIND_TEXT_NOTE else Event.KIND_COMMENT
            _state.update { it.copy(replyToEvent = target) }
            val profile = userRepository.getProfile(target.pubkey)
            _state.update { it.copy(replyToProfile = profile) }
        }
    }

    /** Puts [draft] in the composer, replacing whatever it showed. */
    private fun showDraft(draft: Draft) {
        currentDraftId.value = draft.id
        savedBody = draft.body
        baselineText = draft.content
        draftKind = draft.kind
        textState.edit {
            replace(0, length, draft.content)
            selection = TextRange(draft.content.length)
        }
        _state.update { it.copy(sensitiveContent = draft.sensitive, attachments = emptyList(), pendingUpload = null) }
        loadReplyTarget(draft.replyToEventId)
    }

    /**
     * The current draft as it should be stored, or null when nothing changed since it last was
     * (or the composer only shows what it opened with). Marks it stored, so a second caller never
     * stores it twice. Blank text after a stored draft comes back blank, which deletes the draft.
     */
    private fun takeChangedDraft(): DraftBody? {
        // While a post is being signed its text is about to be published, not kept: publish()
        // stores it again itself if the signer declines.
        if (draftOwner == null || draftsClosed || _state.value.isPublishing) return null
        val text = textState.text.toString()
        val body = DraftBody(
            content = text,
            kind = draftKind,
            replyToEventId = replyToEventId,
            sensitive = _state.value.sensitiveContent
        )
        if (body == savedBody) return null
        if (savedBody == null && (text == baselineText || text.isBlank())) return null
        savedBody = body.takeIf { text.isNotBlank() }
        // Once cleared, the draft is gone: typing its old text again must store it anew.
        if (text.isBlank()) baselineText = ""
        return body
    }

    private suspend fun saveDraft() {
        val owner = draftOwner ?: return
        val id = currentDraftId.value
        val body = takeChangedDraft() ?: return
        draftRepository.saveDraft(owner, id, body)
    }

    /** Switches to another of the account's drafts, keeping the one on screen. */
    fun openDraft(id: String) {
        val owner = draftOwner ?: return
        viewModelScope.launch {
            saveDraft()
            draftRepository.getDraft(owner, id)?.let(::showDraft)
        }
    }

    /** Keeps the draft on screen and starts an empty new note. */
    fun startNewDraft() {
        viewModelScope.launch {
            saveDraft()
            currentDraftId.value = newDraftId()
            savedBody = null
            baselineText = ""
            draftKind = Event.KIND_TEXT_NOTE
            textState.edit { replace(0, length, "") }
            _state.update { it.copy(sensitiveContent = false, attachments = emptyList(), pendingUpload = null) }
            loadReplyTarget(null)
        }
    }

    /** Deletes one of the account's other drafts from the Drafts sheet. */
    fun deleteDraft(id: String) {
        val owner = draftOwner ?: return
        if (id == currentDraftId.value) return
        viewModelScope.launch { draftRepository.deleteDraft(owner, id) }
    }

    /**
     * The composer went away or to the background: store the text now rather than after the
     * autosave debounce, then let the drafts sync publish it. The sync does both, since a closing
     * composer cancels this ViewModel's own scope.
     */
    fun onLeave() {
        val owner = draftOwner ?: return
        val id = currentDraftId.value
        val body = takeChangedDraft()
        if (body != null) draftSync.saveAndSync(owner, id, body) else draftSync.requestSync()
    }

    /** BUD-03: the user's own server list (priority order) plus the app default as a fallback. */
    private fun availableServersFor(pubkey: String?): List<String> {
        val ownServers = pubkey?.let { userRepository.getServerList(it)?.servers }.orEmpty()
        return (ownServers + DefaultBlossomServer.URL).distinct()
    }

    fun selectMention(profile: UserProfile) {
        val currentText = textState.text.toString()
        val cursorPosition = textState.selection.end
        val match = detectMentionQuery(currentText, cursorPosition) ?: return
        val relayHints = userRepository.getRelayList(profile.pubkey)?.getOutboxRelays().orEmpty()
        val uri = "nostr:" + Bech32Encoder.encodeNprofile(profile.pubkey, relayHints)
        val insertion = "$uri "

        textState.edit {
            replace(match.startIndex, cursorPosition, insertion)
        }

        _state.update {
            it.copy(
                mentionSuggestions = emptyList(),
                quotedAuthorProfiles = it.quotedAuthorProfiles + (profile.pubkey.lowercase() to profile)
            )
        }
    }

    fun setCustomEmojis(list: List<CustomEmoji>) {
        // The catalog arrives from a CompositionLocal (single app-wide collector — see
        // CustomEmojiCatalog), so only update state when it actually changed.
        if (list != _state.value.customEmojis) {
            _state.update { it.copy(customEmojis = list) }
        }
    }

    /**
     * Inserts [emoji] as its `:shortcode:` at the caret (replacing any selection) and leaves the
     * caret after it. The range is read before the edit: replace() already moves the selection
     * past the inserted text, so reading it afterwards double-counts the insertion and lands
     * outside the text.
     */
    fun insertCustomEmoji(emoji: CustomEmoji) {
        val token = ":${emoji.shortcode}:"
        textState.edit {
            val start = minOf(selection.start, selection.end)
            val end = maxOf(selection.start, selection.end)
            replace(start, end, token)
            selection = TextRange(start + token.length)
        }
    }

    fun selectEmoji(emoji: CustomEmoji) {
        val caret = textState.selection.end
        val match = detectEmojiQuery(textState.text.toString(), caret) ?: return
        textState.edit { replace(match.startIndex, caret, ":${emoji.shortcode}: ") }
        _state.update { it.copy(emojiSuggestions = emptyList()) }
    }

    private suspend fun resolvePreviewReferences(content: String) {
        if (content.isBlank()) return
        val draft = _state.value.draftEvent(content)

        val quoteRefs = extractQuotedEventRefs(draft).filterNot { it.id in _state.value.resolvedQuotedEvents }
        val newQuotes = mutableMapOf<String, Event>()
        for (ref in quoteRefs) {
            eventRepository.fetchEventById(ref.id, relayHints = ref.relays)?.let { newQuotes[ref.id] = it }
        }

        val mentionRefs = extractMentionedProfileRefs(draft)
            .filterNot { it.pubkey.lowercase() in _state.value.quotedAuthorProfiles }
        val newProfiles = mutableMapOf<String, UserProfile>()
        for (ref in mentionRefs) {
            trackReferencedAuthorUseCase(ref.pubkey, ref.relays)
            userRepository.getProfile(ref.pubkey)?.let { newProfiles[ref.pubkey.lowercase()] = it }
        }

        if (newQuotes.isNotEmpty() || newProfiles.isNotEmpty()) {
            _state.update {
                it.copy(
                    resolvedQuotedEvents = it.resolvedQuotedEvents + newQuotes,
                    quotedAuthorProfiles = it.quotedAuthorProfiles + newProfiles
                )
            }
        }
    }

    fun getQuotedEvent(id: String): Event? = _state.value.resolvedQuotedEvents[id]
    fun getQuotedEventAuthorProfile(pubkey: String): UserProfile? = _state.value.quotedAuthorProfiles[pubkey.lowercase()]
    fun displayNameForPubkey(pubkey: String): String? =
        _state.value.quotedAuthorProfiles[pubkey.lowercase()]?.getUserDisplayName()

    // ---- Attachments ----

    /** Called by the Screen once a picked (gallery or keyboard-inserted) image finishes stripping. */
    fun onMediaReadyForDialog(bytes: ByteArray, mimeType: String, previewUri: Uri, width: Int?, height: Int?, blurHash: String?) {
        val defaultServer = _state.value.availableUploadServers.firstOrNull() ?: DefaultBlossomServer.URL
        _state.update {
            it.copy(
                pendingUpload = ComposerPendingUpload(
                    bytes = bytes,
                    mimeType = mimeType,
                    previewUri = previewUri,
                    width = width,
                    height = height,
                    blurHash = blurHash,
                    selectedServer = defaultServer
                )
            )
        }
    }

    fun onUploadServerSelected(server: String) {
        _state.update { current -> current.pendingUpload?.let { current.copy(pendingUpload = it.copy(selectedServer = server)) } ?: current }
    }

    fun onAttachmentAltTextChange(altText: String) {
        _state.update { current -> current.pendingUpload?.let { current.copy(pendingUpload = it.copy(altText = altText)) } ?: current }
    }

    fun onSensitiveContentChange(sensitive: Boolean) {
        _state.update { it.copy(sensitiveContent = sensitive) }
        viewModelScope.launch { saveDraft() }
    }

    /** Only called when [MediaMetadataStripper] could not confirm a picked/keyboard-inserted file was cleaned. */
    fun onAttachmentStripFailed() {
        _state.update { it.copy(attachmentError = UiMessage.Res(R.string.error_picture_metadata_strip_failed)) }
    }

    fun clearAttachmentError() = _state.update { it.copy(attachmentError = null) }

    // The upload in flight; cancelling stops it, so a cancelled file never lands in the note.
    private var uploadJob: Job? = null

    fun cancelAttachmentUpload() {
        uploadJob?.cancel()
        uploadJob = null
        _state.update { it.copy(pendingUpload = null, isUploadingAttachment = false) }
    }

    fun confirmAttachmentUpload() {
        val pending = _state.value.pendingUpload ?: return
        // A second tap while uploading would upload (and append) the same file twice.
        if (_state.value.isUploadingAttachment) return
        _state.update { it.copy(isUploadingAttachment = true) }
        uploadJob = viewModelScope.launch {
            when (val result = uploadBlossomBlobUseCase(pending.selectedServer, pending.bytes, pending.mimeType, "Upload note attachment")) {
                is BlossomUploadResult.Success -> {
                    val descriptor = result.descriptor
                    val imeta = ImetaTag(
                        url = descriptor.url,
                        mimeType = descriptor.mimeType ?: pending.mimeType,
                        dimensions = if (pending.width != null && pending.height != null) {
                            MediaDimensions(pending.width, pending.height)
                        } else {
                            null
                        },
                        blurhash = pending.blurHash,
                        alt = pending.altText.trim().takeIf { it.isNotBlank() },
                        sha256 = descriptor.sha256.takeIf { it.isNotBlank() },
                        sizeBytes = descriptor.size.takeIf { it > 0 }
                    )
                    // Cancelled while the upload was finishing: the file stays out of the note.
                    ensureActive()
                    appendAttachmentUrl(imeta)
                    _state.update { it.copy(pendingUpload = null) }
                }
                is BlossomUploadResult.SignCancelled -> {
                    _state.update { it.copy(pendingUpload = null) }
                }
                is BlossomUploadResult.Failed -> {
                    logger.d { "Attachment upload error: ${scrubThrowableMessageForLogs(result.error)}" }
                    _state.update {
                        it.copy(
                            pendingUpload = null,
                            attachmentError = UiMessage.Res(R.string.error_picture_upload_failed)
                        )
                    }
                }
            }
            _state.update { it.copy(isUploadingAttachment = false) }
        }
    }

    private fun appendAttachmentUrl(imeta: ImetaTag) {
        textState.edit {
            val existingText = toString()
            val separator = if (existingText.isBlank() || existingText.endsWith("\n") || existingText.endsWith(" ")) "" else "\n"
            append(separator + imeta.url)
        }
        _state.update { current ->
            current.copy(
                attachments = current.attachments + imeta
            )
        }
    }

    fun publish() {
        val current = _state.value
        val body = textState.text.toString().trim()
        if (body.isBlank() || !current.canSign || current.isPublishing) return
        // A reply whose target hasn't loaded would go out as a top-level note.
        if (current.isReplyMode && current.replyToEvent == null) return
        val draftId = currentDraftId.value

        // An attachment's URL might have been hand-edited or deleted out of the text after
        // upload — only tag imeta/content-warning for what's actually still in the note.
        val liveAttachments = current.attachments.filter { body.contains(it.url) }
        // NIP-36 applies to the whole note, text-only notes included.
        val sensitiveReason = if (current.sensitiveContent) "" else null

        _state.update { it.copy(isPublishing = true) }
        viewModelScope.launch {
            val target = current.replyToEvent
            val eventJson = when {
                target == null -> NostrEventBuilder.textNote(body, imetaTags = liveAttachments, sensitiveReason = sensitiveReason, emojis = current.customEmojis)
                // NIP-10 replies are for kind-1 notes only; anything else (pictures, forum
                // threads, comments) gets a NIP-22 comment.
                target.kind == Event.KIND_TEXT_NOTE ->
                    NostrEventBuilder.reply(body, target, imetaTags = liveAttachments, sensitiveReason = sensitiveReason, emojis = current.customEmojis)
                else -> NostrEventBuilder.commentOn(target, body, imetaTags = liveAttachments, sensitiveReason = sensitiveReason, emojis = current.customEmojis)
            }
            val signed = try {
                amberSignerGateway.signEvent(eventJson, current.currentUserPubkey)
            } catch (e: Exception) {
                logger.d { "Error requesting signed event: ${scrubThrowableMessageForLogs(e)}" }
                null
            }
            if (signed != null) {
                publishSignedEventUseCase(signed)
                draftOwner?.let { owner ->
                    draftsClosed = true
                    draftRepository.deleteDraft(owner, draftId)
                    draftSync.requestSync()
                }
                _published.emit(Unit)
            }
            _state.update { it.copy(isPublishing = false) }
            if (signed == null) {
                saveDraft()
                _state.update { it.copy(attachmentError = UiMessage.Res(R.string.composer_not_signed)) }
            }
        }
    }
}
