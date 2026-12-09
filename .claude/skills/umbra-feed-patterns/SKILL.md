---
name: umbra-feed-patterns
description: Adding/changing a feed (home, thread, profile), FeedFilter/notesFlow, observeFeedNotes, mute/follow filtering.
---

# Feed patterns in Umbra

Umbra's feed abstraction is flatter than a class-hierarchy-based one: no `FeedFilter<T>`/`AdditiveFeedFilter`/`ChangesFlowFilter` class hierarchy, no `ComposeSubscriptionManager`. A feed is a `FeedViewModel` that `combine()`s its inputs into a set of parameters, calls one repository method (`EventRepository.observeFeedNotes(...)`), and shares the result.

## `FeedFilter` — the persisted, user-editable filter config

`domain/feed/FeedFilter.kt`: `id, name, hideNsfw = true, mutedPubkeys, excludedTags, excludedHashtags, excludedContentPrefixes, isActive, scopeToFollows, followSets, createdAtMillis, updatedAtMillis`, plus `requiredHashtags`, which only a hashtag feed source sets and is never saved. `mergeActiveFeedFilters(filters)` combines all active filters: ORs `scopeToFollows`, unions the mute/exclude sets and follow sets, and any filter hiding NSFW keeps it hidden. The merge has fixed timestamps so two merges of the same filters compare equal (every `distinctUntilChanged` downstream relies on it). This is the domain model behind the feed-config UI (`ui/feedconfig/`) — a user-defined filter, not the query-shaping abstraction itself.

## Seeded defaults

`DefaultFeedFilters` (same file): `FOLLOWING` (follows + followed hashtags, active for signed-in sessions) and `DEFAULT` ("Global", active for read-only ones), each an ordinary editable, deletable filter. `SEEDS` pairs each default with the `VERSION` that introduced it. `FeedRepository.ensureDefaultFiltersSeeded()` seeds an empty table fully; a table that already has filters only gets defaults newer than the version recorded in `UserPreferences.getFeedDefaultsVersion()`, inserted switched off, once. **A new default filter = a new `SEEDS` entry and a `VERSION` bump** — never insert-if-missing on every launch, which would resurrect a default the user deleted (CLAUDE.md's moderation rule), and never a Room migration while the DB stays at version 1.

## Feed source: what fills Home

`domain/feed/FeedSource.kt`: `Filters` (the active filters as saved), `FollowSet(address)`, `Hashtag(tag)`, chosen from Home's top-bar switcher (`ui/feed/FeedSourceSwitcher.kt`, `FeedSourceViewModel`) and persisted encrypted via `FeedRepository.observeFeedSource()/setFeedSource()`. `homeFeedFilter(activeFilters, source)` keeps the merged hiding rules and swaps only the scope. `ObserveHomeFeedFilterUseCase` is the single place that combines the two: `FeedStateMergeCoordinator` (query), `FeedViewModel` (relay REQ via `activateUserSession`) and `NostrSessionManager` (app-level session) all read it — don't merge active filters yourself in a new consumer, or it will disagree with the feed. Picking a saved filter goes through `FeedRepository.selectFilter(id)` (sole active filter, source back to `Filters`).

`EventRepositoryImpl.activateUserSession` clears the per-relay `since` watermarks when the kind of feed changes (`feedScopeKey`: follows / sets / required hashtags / authors-or-not), so a newly chosen feed gets its recent window instead of only what's newer than the old feed reached.

## `notesFlow` — the actual query assembly

The chain lives in `FeedStateMergeCoordinator` (owned by `FeedViewModel`):

```kotlin
private val notesFlow: SharedFlow<FeedNotesResult> = combine(
    displayLimit, userPreferences.getPublicKeyFlow(), homeFeedFilterFlow,
    syncedQueryMutesFlow, combine(feedAuthorsFlow, followedHashtagsFlow, timeline, ::Triple),
) { limit, currentPubkeyRaw, mergedFilter, (syncedMutedPubkeys, syncedMutedHashtags), (feedAuthors, followedHashtags, selectedTimeline) ->
    eventRepository.observeFeedNotes(
        since = 0L, limit = limit,
        authors = if (mergedFilter.isScoped) feedAuthors else emptySet(),
        mutedPubkeys = mergedFilter.mutedPubkeys + syncedMutedPubkeys,
        // ... excludedHashtagsLower, hideNsfw, currentNpub, currentUserPubkey,
        followedHashtagsLower = if (mergedFilter.scopeToFollows) followedHashtags else emptySet(),
        requiredHashtagsLower = mergedFilter.requiredHashtags,
        timeline = selectedTimeline,
    ).map { selectedTimeline to it }
}.flatMapLatest { it }.flowOn(Dispatchers.IO).shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)
```

Two mute sources get unioned, not layered: the NIP-51 kind-10000 mute list (`muteListRepository.getMuteList`) and the local per-`FeedFilter` `mutedPubkeys`. `feedAuthorsFlow` (`ObserveFeedAuthorsUseCase`: follow list plus the user themself, and/or follow-set members) is only consulted when the filter is scoped — an unscoped feed ignores it entirely. Never combine Home's filter and its authors as two separate flows: on a switch the new filter would run with the old filter's authors (Global's empty set means everyone). `FeedStateMergeCoordinator.filterWithAuthorsFlow` pairs each filter with its own authors; the feed query and `FeedViewModel`'s REQ both read it, and `NostrSessionManager` keeps the same pair live for `reconcile()` instead of a one-shot `.first()`. The visibility pass after the query still checks each note against the active filters themselves (`matchesFilter`).

`EventRepository.observeFeedNotes` signature (`domain/repository/EventRepository.kt`):

```kotlin
fun observeFeedNotes(
    since: Long = 0L, limit: Int = 300, authors: Set<String> = emptySet(),
    mutedPubkeys: Set<String> = emptySet(), excludedHashtagsLower: Set<String> = emptySet(),
    includeMentions: Boolean = true, hideNsfw: Boolean = true,
    currentNpub: String? = null, currentUserPubkey: String? = null,
    followedHashtagsLower: Set<String> = emptySet(), requiredHashtagsLower: Set<String> = emptySet(),
    timeline: FeedTimeline? = null,
): Flow<FeedNotesResult>
```

**Adding a new feed-affecting filter (a new exclusion, a new scope) means adding a parameter here and threading it through `notesFlow`'s `combine` inputs** — not writing a new `FeedFilter` subtype or a parallel filtering class. Don't filter inside `EventRepositoryImpl`'s internals beyond what's passed in; it's designed to take these as caller-supplied parameters (see `nostr-nip-implementation`'s step 7 for the same rule from the NIP-implementation side).

## Notes / Conversations: a query parameter, not a view filter

`domain/feed/FeedTimeline.kt` (`NOTES`: top-level posts, pictures, reposts; `CONVERSATIONS`: kind-1 replies) is Home's tab. It reaches `selectHybridFeedNotes` through `observeFeedNotes(timeline = …)` and is applied **before** `limit`, so one tab's events never fill the other's render window — don't split a feed by filtering the screen's list afterwards. `FeedViewModel` keeps the tab in `SavedStateHandle` (survives process death, not a cold launch) and resets paging on a switch; `ComputedFeedSnapshot`/`FeedState` carry the `timeline` their notes were selected for, and `FeedScreen` renders only when it matches the selected tab (one `LazyListState` per tab). Both tabs read the same relay REQ. A reply's "Replying to" author comes from `Event.replyTargetAuthor()` → `NoteView.replyToProfile`, and missing ones are hydrated with the feed's authors.

An empty feed (no note to page back from) pages through `FeedViewModel.loadOlderIntoEmptyFeed` and `domain/feed/BackwardPaging.kt`'s `nextBackwardPage`: contiguous windows from the end of the live REQ's first day, doubling per empty page, `olderNotesExhausted` after the last. The hashtag page uses the same helper from its oldest cached note. A new paged feed should reuse it rather than requiring ≥1 note to page or writing its own step policy; keep the sum of windows under `loadOlderEvents`' 365-day per-page cap per page, or pages leave gaps.

## Hashtag page: an explicit visit, not a feed

`HashtagViewModel` is its own `#t` channel (`NostrChannels.hashtag`), not a `FeedViewModel` instance. An explicit visit must show the tag even when Home excludes it, so the ingest gate (`EventIngestCache.shouldPersistEvent`) asks `hashtagPageTagsRequesting(event)` which open hashtag pages' REQs match the note and lifts only the hashtag exclusions that would match those tags (`Set<String>.notExcluding`, prefix-aware) plus the NSFW drop. The page then re-checks every rule at render through `explicitPageShows` (`domain/feed/HashtagPageVisibility.kt`): mutes (NIP-51 list + filter `mutedPubkeys`) and every other exclusion still hide; `#nsfw` notes stay in the list and the card veils them like everywhere else (below). Don't widen the bypass to other channels: the cache is shared, and Home's query re-applies its own filters only because nothing else asked for those notes.

## Relay page: one relay, read from that relay only

**Sensitive content is veiled by the card, not by the screen.** `domain/feed/SensitiveContent.kt` `sensitiveContentWarning(event, veilNsfw)` is the one rule: the note's NIP-36 `content-warning`, else `NSFW_CONTENT_WARNING` for `#nsfw` while `veilNsfw`. `veilNsfw` is the Home filter's `hideNsfw` (`ModerationViewModel.veilNsfw` → `LocalVeilNsfw`, default true when unprovided); `EventCard`, `QuotedNoteCard`, the profile Media grid and Notification rows read it through `rememberSensitiveContentWarning`. A new note surface uses that helper rather than passing its own veil flag, and doesn't drop `#nsfw` notes the ingest gate already let in: the user chose to see them behind a card.

`ui/relay/RelayFeedViewModel` follows the hashtag page's shape (own channel, own state, `nextBackwardPage` paging from its oldest note, `explicitPageShows(note, tag = null, …)` at render: every exclusion and mute applies; an `#nsfw` note some hashtag page already let into the cache is veiled by the card), with two data-layer pieces of its own. Its channel (`NostrChannels.relayFeed(url)`) goes through `EventRepository.subscribeRelayChannel`, which pins it, and its derived `-page` channels, to that one relay (see `umbra-relay-client`). It reads back with `observeEventsSeenOn(relayUrl, kinds, limit)`, which filters the cache by delivering relay (`EventLruCache` provenance) and also refreshes on `EventIngestCache.relaySightings`, since a note already cached from another relay emits no snapshot when this relay delivers it too. There is no ingest bypass: a note Home's filters drop never reaches the cache, as with any other channel. Favourite relays (NIP-51 kind 10012, `FavoriteRelaysViewModel`, star on the page and on Relay details) show in Home's switcher as shortcuts that open the page; a relay is not a `FeedSource`, because Home's pipeline (FEED_NOTES routing, since watermarks, engagement overlay) is built across all relays.

## Pin lists are not in `notesFlow`

Pinned notes are checked separately and overlaid into `_uiState`/`computedFeedFlow` — they don't participate in the `combine()` that builds `notesFlow`. If you're adding something that should show regardless of mute/follow-scope filtering (like pins), that's the layer to extend, not `notesFlow`'s parameter list.

## `ThreadViewModel` is not a `FeedViewModel` subtype

`ThreadViewModel` (`ui/feed/ThreadViewModel.kt`) is a fully independent `@HiltViewModel` — no reference to `FeedViewModel` anywhere in it, no shared base class. It shares only domain-layer use cases (`PublishSignedEventUseCase`, `DeleteNoteUseCase`, `TrackReferencedAuthorUseCase`) and the same `AmberSignerGateway`/`canSignEvents()` pattern (see [`umbra-signer`](../umbra-signer/SKILL.md)), but has its own state and flows built from scratch. **Don't assume a `FeedViewModel` change propagates to threads, and don't try to extract a shared base class unprompted** — two independent implementations sharing only use-cases is the current, deliberate shape; if a third feed-like screen shows up and the duplication becomes real repetition (not just "these look similar"), that's when extraction is worth considering, not before.

## Wiring a brand-new feed screen

1. Decide the query shape: does it need a new `EventRepository.observeFeedNotes(...)` parameter, or does existing `authors`/`mutedPubkeys`/`desiredTagsLower` already cover it?
2. Subscribe the underlying relay channel — see [`umbra-relay-client`](../umbra-relay-client/SKILL.md) for `NostrChannels`/`subscribeChannel` wiring; there's no `ComposeSubscriptionManager`, it's a direct `init{}` call in the ViewModel.
3. Build the `combine(...) → flatMapLatest → flowOn(IO) → shareIn(WhileSubscribed(5_000), replay = 1)` chain following `FeedViewModel.notesFlow`'s shape (see [`umbra-kotlin-patterns`](../umbra-kotlin-patterns/SKILL.md) for why that specific `shareIn` config is correct for an async-only-collected feed).
4. Apply stable `LazyColumn` keys/`contentType` in the screen (`key = { it.id }, contentType = { it.kind }`, matching `NotesFeedSection.kt`/`ThreadScreen.kt`) — this is already load-bearing perf work, see [`nostr-performance-review`](../nostr-performance-review/SKILL.md).

## Don't

- Don't introduce a `FeedFilter<T>`/`AdditiveFeedFilter` abstraction to match another client's shape — Umbra's flatter, parameter-based shape is deliberate and there's exactly one feed + one thread implementation, not enough variety yet to justify a filter-class hierarchy.
- Don't add a new mute-source without unioning it the same way `syncedMutedPubkeysFlow` and the local filter's `mutedPubkeys` are unioned — a feed that only checks one of two active mute mechanisms is a real (and non-obvious) privacy leak in a client whose whole premise is privacy.
- Don't build a shared `FeedViewModel`/`ThreadViewModel` base class as a drive-by refactor — see above.
